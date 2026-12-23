//! 画面から呼ぶ操作。本棚を変えるたびに保存し、変わったあとの本棚を画面に返す。

use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Manager, State};
use tauri_plugin_dialog::DialogExt;

use crate::drive::Drive;
use crate::epub::{self, EpubFile};
use crate::export;
use crate::fonts::{self, FontFile};
use crate::import;
use crate::library::Library;
use crate::model::{Book, BookLook, Bookmark, Location, Mark, Shelf, ShelfRow, UNSORTED, wood_of};
use crate::reader::OpenBook;
use crate::store;

pub struct App {
    pub root: PathBuf,
    pub reader: OpenBook,
    /// 読めなかったときは、空の本棚で上書きしないように、文だけを持つ
    library: Mutex<Result<Library, String>>,
    /// 起動したときに画面へ出す知らせ
    warning: Option<String>,
    pub drive: Drive,
}

/// 本棚の情報と本を置く場所（%LOCALAPPDATA%\Glowhoo Reader）。
pub fn data_dir(app: &tauri::App) -> tauri::Result<PathBuf> {
    match test_dir() {
        Some(dir) => Ok(dir),
        None => Ok(app.path().local_data_dir()?.join("Glowhoo Reader")),
    }
}

/// 確かめるときに使う、別の保存場所（環境変数 GH_DATA_DIR）。開発用の組み立てだけ
pub fn test_dir() -> Option<PathBuf> {
    if cfg!(debug_assertions) { std::env::var_os("GH_DATA_DIR").map(PathBuf::from) } else { None }
}

pub fn now() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map_or(0, |d| d.as_millis() as i64)
}

impl App {
    pub fn start(root: PathBuf) -> Self {
        let (library, broken) = match store::load(&root, now()) {
            Ok((state, broken)) => (Ok(Library::new(state, now)), broken),
            Err(e) => (Err(format!("本棚の情報を読めませんでした。ほかのソフトが使っていないか確かめて、開き直してください（{e}）")), None),
        };
        let warning = broken.map(|path| format!("本棚の情報が壊れていたので、空の本棚で始めます。元のファイルは復元可能です（{}）", path.display()));
        let drive = Drive::start(&root);
        Self { root, reader: OpenBook::default(), library: Mutex::new(library), warning, drive }
    }

    pub fn read<T>(&self, f: impl FnOnce(&Library) -> T) -> Result<T, String> {
        self.library.lock().unwrap().as_ref().map(f).map_err(Clone::clone)
    }

    /// 本棚を変えて保存する。保存できなかったら、画面と保存した中身が食い違わないように元へ戻す
    pub fn change<T>(&self, f: impl FnOnce(&mut Library) -> T) -> Result<T, String> {
        let mut guard = self.library.lock().unwrap();
        let library = guard.as_mut().map_err(|e| e.clone())?;
        let old = library.state().clone();
        let result = f(library);
        if *library.state() != old
            && let Err(e) = store::save(&self.root, library.state())
        {
            library.apply_sync(old);
            return Err(format!("保存に失敗しました（{e}）"));
        }
        Ok(result)
    }

    /// 本のしおりやハイライトを変えて、変わったあとの一覧を返す
    fn change_list<T>(&self, id: &str, list: fn(&mut Book) -> &mut Vec<T>, f: impl FnOnce(&mut Vec<T>)) -> Result<Vec<T>, String> {
        self.change(|l| {
            l.update_book(id, |b| f(list(b)));
            l.state().books.iter().find(|b| b.id == id).map(|b| std::mem::take(list(&mut b.clone()))).unwrap_or_default()
        })
    }

    pub fn book(&self, id: &str) -> Result<Book, String> {
        self.read(|l| l.state().books.iter().find(|b| b.id == id).cloned())?.ok_or("本が見つかりませんでした".into())
    }

    /// 1冊分のハイライトとメモを書き出した文。目次が読めないときは、章の名前なしで書き出す
    fn export(&self, book: &Book) -> String {
        let chapters = EpubFile::open(&import::epub_file(&self.root, &book.id)).and_then(|mut zip| {
            let package = epub::parse(&mut |name| zip.read(name))?;
            Ok(export::chapters(&package, &mut |name| zip.read(name)))
        });
        export::format(&book.title, &book.author, &book.marks, &chapters.unwrap_or_default())
    }

    /// 今ある段ならその id、なければ「未分類」
    fn row_or_unsorted(&self, row_id: String) -> Result<String, String> {
        let found = self.read(|l| l.state().shelves.iter().flat_map(|s| &s.rows).any(|r| r.id == row_id))?;
        Ok(if found { row_id } else { UNSORTED.into() })
    }
}

/// 画面に渡す本棚
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct View {
    /// 作った順の本棚と、最後に「未分類」
    shelves: Vec<Shelf>,
    /// 段の中の並びの順
    books: Vec<BookView>,
    current_shelf_id: String,
    warning: Option<String>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct BookView {
    id: String,
    title: String,
    author: String,
    publisher: String,
    language: String,
    file_name: String,
    file_size: i64,
    row_id: String,
    is_drive: bool,
    drive_id: String,
    downloaded: bool,
    vertical: bool,
    /// "auto" のほかは、この本だけ手で切り替えた向き
    direction: String,
    /// この本だけの見た目の設定
    look: BookLook,
    has_marks: bool,
    unread: bool,
    progress: f32,
    last_read_at: i64,
    /// 表紙のアドレスに付ける番号。取り出し直すと変わる。表紙がなければ None
    cover: Option<i32>,
}

fn book_view(b: &Book) -> BookView {
    BookView {
        id: b.id.clone(),
        title: b.title.clone(),
        author: b.author.clone(),
        publisher: b.publisher.clone(),
        language: b.language.clone(),
        file_name: b.file_name.clone(),
        file_size: b.file_size,
        row_id: b.row_id.clone(),
        is_drive: b.is_drive(),
        drive_id: b.drive_id.clone(),
        downloaded: b.downloaded,
        vertical: is_vertical(b),
        direction: b.direction.clone(),
        look: b.look.clone(),
        has_marks: !b.marks.is_empty(),
        unread: b.location.is_none(),
        progress: b.progress,
        last_read_at: b.last_read_at,
        cover: b.has_cover.then_some(b.cover_version),
    }
}

fn is_vertical(b: &Book) -> bool {
    match b.direction.as_str() {
        "vertical" => true,
        "horizontal" => false,
        _ => b.detected_vertical,
    }
}

pub fn view_of(l: &Library, warning: Option<String>) -> View {
    let s = l.state();
    let unsorted = Shelf {
        id: UNSORTED.into(),
        name: "未分類".into(),
        rows: vec![ShelfRow { id: UNSORTED.into(), name: "未分類".into() }],
        wood: wood_of(UNSORTED),
    };
    let shelves: Vec<Shelf> = s.shelves.iter().map(|x| Shelf { wood: x.wood_index(), ..x.clone() }).chain([unsorted]).collect();
    let books = shelves.iter().flat_map(|x| &x.rows).flat_map(|r| l.row_books(&r.id)).map(book_view).collect();
    View { books, shelves, current_shelf_id: s.current_shelf_id.clone(), warning }
}

#[tauri::command]
pub fn view(app: State<App>) -> Result<View, String> {
    app.read(|l| view_of(l, app.warning.clone()))
}

#[derive(Deserialize)]
#[serde(tag = "op", rename_all = "camelCase", rename_all_fields = "camelCase")]
pub enum Edit {
    SelectShelf { id: String },
    AddShelf { name: String },
    RenameShelf { id: String, name: String },
    MoveShelf { id: String, delta: isize },
    DeleteShelf { id: String },
    AddRow { shelf_id: String, name: String },
    RenameRow { id: String, name: String },
    MoveRow { id: String, delta: isize },
    DeleteRow { id: String },
    PlaceBook { id: String, row_id: String, before: Option<String> },
    MoveBooks { ids: Vec<String>, row_id: String },
    MarkUnread { ids: Vec<String> },
    DeleteBooks { ids: Vec<String> },
    /// ドライブの本のファイルだけを消す。灰色の本として本棚に残る
    RemoveDownloads { ids: Vec<String> },
    SetLook { id: String, look: BookLook },
    /// 全部の本の「この本だけの設定」を消す
    ClearLooks,
    SetDirection { id: String, direction: String },
}

#[derive(Serialize)]
pub struct Edited {
    view: View,
    /// 加えた本棚・段の id
    added: Option<String>,
}

#[tauri::command]
pub fn edit(edit: Edit, app: State<App>) -> Result<Edited, String> {
    let deleted = if let Edit::DeleteBooks { ids } = &edit { ids.clone() } else { vec![] };
    let mut emptied = vec![];
    let edited = app.change(|l| {
        let mut added = None;
        match edit {
            Edit::SelectShelf { id } => _ = l.set_current_shelf(&id),
            Edit::AddShelf { name } => added = Some(l.add_shelf(&name)),
            Edit::RenameShelf { id, name } => _ = l.rename_shelf(&id, &name),
            Edit::MoveShelf { id, delta } => _ = l.move_shelf(&id, delta),
            Edit::DeleteShelf { id } => _ = l.delete_shelf(&id),
            Edit::AddRow { shelf_id, name } => added = Some(l.add_row(&shelf_id, &name)),
            Edit::RenameRow { id, name } => _ = l.rename_row(&id, &name),
            Edit::MoveRow { id, delta } => _ = l.move_row(&id, delta),
            Edit::DeleteRow { id } => _ = l.delete_row(&id),
            Edit::PlaceBook { id, row_id, before } => _ = l.place_book(&id, &row_id, before.as_deref()),
            Edit::MoveBooks { ids, row_id } => _ = l.move_books(&ids, &row_id),
            Edit::MarkUnread { ids } => _ = l.mark_unread(&ids),
            Edit::DeleteBooks { ids } => _ = l.delete_books(&ids),
            Edit::RemoveDownloads { ids } => {
                emptied = l.state().books.iter().filter(|b| b.is_drive() && b.downloaded && ids.contains(&b.id)).map(|b| b.id.clone()).collect();
                emptied.iter().for_each(|id| _ = l.update_book(id, |b| b.downloaded = false));
            }
            Edit::SetLook { id, look } => _ = l.update_book(&id, |b| b.look = look),
            Edit::ClearLooks => _ = l.clear_looks(),
            Edit::SetDirection { id, direction } => _ = l.update_book(&id, |b| b.direction = direction),
        }
        Edited { view: view_of(l, None), added }
    })?;
    // 本棚から外れたことを保存できてから、ファイルを消す
    deleted.iter().for_each(|id| import::delete_files(&app.root, id));
    emptied.iter().for_each(|id| _ = std::fs::remove_file(import::epub_file(&app.root, id)));
    Ok(edited)
}

/// 取り込む EPUB を選ぶ窓を出す。やめたら空
#[tauri::command]
pub async fn pick_epubs(app: AppHandle, window: tauri::WebviewWindow) -> Vec<PathBuf> {
    let files = app.dialog().file().set_parent(&window).add_filter("EPUB ファイル", &["epub"]).blocking_pick_files();
    files.unwrap_or_default().into_iter().filter_map(|f| f.into_path().ok()).collect()
}

#[derive(Serialize)]
pub struct Imported {
    view: View,
    ok: usize,
    failed: usize,
    /// 最初に取り込めなかった本の理由
    reason: Option<String>,
}

/// EPUB を取り込み、選んだ順に段の左端から並べる
#[tauri::command]
pub async fn import_books(paths: Vec<PathBuf>, row_id: String, app: State<'_, App>) -> Result<Imported, String> {
    let row_id = app.row_or_unsorted(row_id)?;
    let results: Vec<_> = paths.iter().map(|p| import::import(&app.root, p, &row_id, now())).collect();
    let reason = results.iter().find_map(|r| r.as_ref().err().cloned());
    let books: Vec<Book> = results.into_iter().flatten().collect();
    let (ok, ids) = (books.len(), books.iter().map(|b| b.id.clone()).collect::<Vec<_>>());
    let view = app.change(|l| {
        l.add_books(books);
        view_of(l, None)
    });
    if view.is_err() {
        ids.iter().for_each(|id| import::delete_files(&app.root, id));
    }
    Ok(Imported { view: view?, ok, failed: paths.len() - ok, reason })
}

/// 表紙を取り出し直す。表紙が見つからなければ None
#[tauri::command]
pub async fn reload_cover(id: String, app: State<'_, App>) -> Result<Option<View>, String> {
    if !app.read(|l| l.state().books.iter().any(|b| b.id == id))? || !import::reload_cover(&app.root, &id).map_err(|e| e.to_string())? {
        return Ok(None);
    }
    app.change(|l| {
        l.update_book(&id, |b| {
            b.has_cover = true;
            b.cover_version += 1;
        });
        Some(view_of(l, None))
    })
}

/// 読んでいる位置と書き込み。同期で変わることがある
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Reading {
    location: Option<Location>,
    last_read_at: i64,
    bookmarks: Vec<Bookmark>,
    marks: Vec<Mark>,
}

impl From<Book> for Reading {
    fn from(b: Book) -> Self {
        Self { location: b.location, last_read_at: b.last_read_at, bookmarks: b.bookmarks, marks: b.marks }
    }
}

#[tauri::command]
pub fn reading(id: String, app: State<App>) -> Result<Reading, String> {
    app.book(&id).map(Into::into)
}

/// 読書画面を始めるのに要るもの。パスはすべて ZIP の中のパス
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub struct Opened {
    /// 本の中のファイルのアドレスに使う印
    token: String,
    title: String,
    language: String,
    vertical: bool,
    #[serde(flatten)]
    reading: Reading,
    spine: Vec<String>,
    nav: Option<String>,
    ncx: Option<String>,
    image_sizes: HashMap<String, (u32, u32)>,
}

#[tauri::command]
pub async fn open_book(id: String, app: State<'_, App>) -> Result<Opened, String> {
    let book = app.book(&id)?;
    let (token, package, image_sizes) = app.reader.open(&import::epub_file(&app.root, &id))?;
    Ok(Opened {
        token,
        vertical: is_vertical(&book),
        title: book.title.clone(),
        language: book.language.clone(),
        reading: book.into(),
        spine: package.spine,
        nav: package.nav,
        ncx: package.ncx,
        image_sizes,
    })
}

/// 読んでいる位置を覚え、覚えた時刻を返す。ページをめくるたびに呼ぶ
#[tauri::command]
pub fn save_position(id: String, location: Location, progress: f32, app: State<App>) -> Result<i64, String> {
    let at = now();
    app.change(|l| {
        l.update_book(&id, |b| {
            b.location = Some(location);
            b.progress = progress;
            b.last_read_at = at;
        });
        at
    })
}

/// しおりを挟み、その本のしおりを返す
#[tauri::command]
pub fn add_bookmark(id: String, location: Location, snippet: String, app: State<App>) -> Result<Vec<Bookmark>, String> {
    let mark = Bookmark { id: uuid::Uuid::new_v4().to_string(), location, snippet, created_at: now() };
    app.change_list(&id, |b| &mut b.bookmarks, |all| all.push(mark))
}

/// しおりを外し、残ったしおりを返す
#[tauri::command]
pub fn remove_bookmarks(id: String, bookmarks: Vec<String>, app: State<App>) -> Result<Vec<Bookmark>, String> {
    app.change_list(&id, |b| &mut b.bookmarks, |all| all.retain(|m| !bookmarks.contains(&m.id)))
}

/// ハイライトを付ける（id が空のとき）か、種類・色・メモを直し、その本のハイライトを返す
#[tauri::command]
pub fn save_mark(id: String, mark: Mark, app: State<App>) -> Result<Vec<Mark>, String> {
    app.change_list(&id, |b| &mut b.marks, |all| put_mark(all, mark, now()))
}

fn put_mark(all: &mut Vec<Mark>, mark: Mark, now: i64) {
    let note = mark.note.trim().to_string();
    if mark.id.is_empty() {
        all.push(Mark { id: uuid::Uuid::new_v4().to_string(), note, created_at: now, updated_at: now, ..mark });
    } else if let Some(old) = all.iter_mut().find(|m| m.id == mark.id) {
        *old = Mark { style: mark.style, color: mark.color, note, updated_at: now, ..old.clone() };
    }
}

#[tauri::command]
pub fn delete_mark(id: String, mark: String, app: State<App>) -> Result<Vec<Mark>, String> {
    app.change_list(&id, |b| &mut b.marks, |all| all.retain(|m| m.id != mark))
}

#[tauri::command]
pub async fn highlights_text(id: String, app: State<'_, App>) -> Result<String, String> {
    Ok(app.export(&app.book(&id)?))
}

/// ハイライトとメモを、選んだ場所にテキストファイルで保存する。やめたら false
#[tauri::command]
pub async fn save_highlights(id: String, handle: AppHandle, window: tauri::WebviewWindow, app: State<'_, App>) -> Result<bool, String> {
    let book = app.book(&id)?;
    let dialog = handle.dialog().file().set_parent(&window).add_filter("テキスト ファイル", &["txt"]).set_file_name(export::file_name(&book.title));
    let Some(path) = dialog.blocking_save_file().and_then(|f| f.into_path().ok()) else { return Ok(false) };
    let text = app.export(&book).replace('\n', "\r\n") + "\r\n";
    std::fs::write(path, text).map(|_| true).map_err(|e| format!("保存に失敗しました（{e}）"))
}

/// 選んだ文字を、いつものブラウザーで検索する
#[tauri::command]
pub fn web_search(text: String) {
    if let Some(url) = export::search_url(&text) {
        open_in_browser(&url);
    }
}

/// 本の中の外部リンクを開く
#[tauri::command]
pub fn open_link(url: String) {
    if let Some(url) = export::web_link(&url) {
        open_in_browser(&url);
    }
}

pub fn open_in_browser(url: &str) {
    use windows_sys::Win32::UI::{Shell::ShellExecuteW, WindowsAndMessaging::SW_SHOWNORMAL};
    let wide = |s: &str| s.encode_utf16().chain([0]).collect::<Vec<u16>>();
    let (verb, url) = (wide("open"), wide(url));
    // SAFETY: どの文字列も0で終わり、呼び終わるまで生きている
    unsafe { ShellExecuteW(std::ptr::null_mut(), verb.as_ptr(), url.as_ptr(), std::ptr::null(), std::ptr::null(), SW_SHOWNORMAL) };
}

#[tauri::command]
pub fn close_book(id: String, app: State<App>) {
    app.reader.close();
    // 読んでいるあいだに、同期で本棚から外れた本。開いていて消せなかったファイルを消す
    if app.read(|l| l.state().books.iter().all(|b| b.id != id)) == Ok(true) {
        import::delete_files(&app.root, &id);
    }
}

/// 起動したときに読む、設定と、読み込んだフォントと、版
#[derive(Serialize)]
pub struct Prefs {
    settings: serde_json::Value,
    fonts: Vec<FontFile>,
    version: &'static str,
}

#[tauri::command]
pub fn prefs(app: State<App>) -> Prefs {
    Prefs { settings: store::load_settings(&app.root), fonts: fonts::list(&app.root), version: env!("GLOWHOO_VERSION") }
}

#[tauri::command]
pub fn save_settings(settings: serde_json::Value, app: State<App>) -> Result<(), String> {
    store::save_settings(&app.root, &settings).map_err(|e| format!("保存に失敗しました（{e}）"))
}

#[derive(Serialize)]
pub struct AddedFont {
    fonts: Vec<FontFile>,
    name: String,
}

/// フォントのファイルを選ぶ窓を出し、選んだフォントを保存場所に写す。やめたら None
#[tauri::command]
pub async fn add_font(handle: AppHandle, window: tauri::WebviewWindow, app: State<'_, App>) -> Result<Option<AddedFont>, String> {
    let file = handle.dialog().file().set_parent(&window).add_filter("TTF・OTF ファイル", &fonts::EXTENSIONS).blocking_pick_file();
    let Some(path) = file.and_then(|f| f.into_path().ok()) else { return Ok(None) };
    let name = fonts::import(&app.root, &path)?;
    Ok(Some(AddedFont { fonts: fonts::list(&app.root), name }))
}

#[tauri::command]
pub fn delete_font(name: String, app: State<App>) -> Vec<FontFile> {
    fonts::delete(&app.root, &name);
    fonts::list(&app.root)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp() -> PathBuf {
        std::env::temp_dir().join(format!("glowhoo-test-{}", uuid::Uuid::new_v4()))
    }

    #[test]
    fn keeps_shelf_when_it_cannot_be_saved() {
        let root = temp();
        let app = App::start(root.clone());
        app.change(|l| l.add_shelf("一つ目")).unwrap();
        // 保存する場所をファイルにして、書けなくする
        std::fs::remove_dir_all(&root).unwrap();
        std::fs::write(&root, "x").unwrap();
        assert!(app.change(|l| l.add_shelf("二つ目")).is_err());
        assert_eq!(app.read(|l| l.state().shelves.len()), Ok(1));
        std::fs::remove_file(&root).unwrap();
    }

    #[test]
    fn reads_edits_from_the_screen() {
        let e: Edit = serde_json::from_str(r#"{"op":"placeBook","id":"a","rowId":"r","before":null}"#).unwrap();
        assert!(matches!(e, Edit::PlaceBook { row_id, before: None, .. } if row_id == "r"));
        let e: Edit = serde_json::from_str(r#"{"op":"setLook","id":"a","look":{"fontScale":120}}"#).unwrap();
        assert!(matches!(e, Edit::SetLook { look, .. } if look == BookLook { font_scale: Some(120), ..Default::default() }));
        assert!(matches!(serde_json::from_str(r#"{"op":"clearLooks"}"#).unwrap(), Edit::ClearLooks));
    }

    #[test]
    fn puts_and_corrects_marks() {
        let mark = |json: &str| serde_json::from_str::<Mark>(json).unwrap();
        let mut all = vec![];
        let new = r#"{"id":"","start":{"spine":1,"offset":2},"end":{"spine":1,"offset":4},"style":"marker","color":"blue","text":"灯台","note":" 海 "}"#;
        put_mark(&mut all, mark(new), 100);
        assert_eq!((all.len(), all[0].note.as_str(), all[0].created_at, all[0].updated_at), (1, "海", 100, 100));
        // 直すときは、種類・色・メモだけが変わる
        let id = all[0].id.clone();
        let old = all[0].clone();
        put_mark(&mut all, Mark { style: "underline".into(), note: String::new(), text: "別".into(), created_at: 0, ..old.clone() }, 200);
        assert_eq!(all, [Mark { style: "underline".into(), note: String::new(), updated_at: 200, ..old }]);
        assert!(!id.is_empty());
        // もう消えたハイライトは、直しても戻らない
        let gone = Mark { id: "gone".into(), ..all[0].clone() };
        put_mark(&mut all, gone, 300);
        assert_eq!(all.len(), 1);
    }

    #[test]
    fn never_deletes_outside_books() {
        let root = temp();
        std::fs::create_dir_all(root.join("books/a")).unwrap();
        for id in ["", ".", "..", "../books", "a/..", "a\\..", "C:"] {
            import::delete_files(&root, id);
        }
        assert!(root.join("books/a").exists());
        import::delete_files(&root, "a");
        assert!(root.join("books").exists() && !root.join("books/a").exists());
        std::fs::remove_dir_all(&root).unwrap();
    }
}
