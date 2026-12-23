//! Google ドライブとのつながりと、「ドライブの本」（アプリ専用の隠しフォルダ）の操作。
//! スマホ版の `drive/DriveBox.kt`・`DriveLibrary.kt` と同じ決まり。
//! 何冊かをまとめて受け取るときの順番と、画面に出す進み具合は、画面の側（`drive.svelte.ts`）が持つ。

use std::cell::Cell;
use std::path::Path;
use std::sync::Mutex;
use std::sync::atomic::{AtomicU32, Ordering};

use serde::Serialize;
use tauri::{AppHandle, Emitter, Manager, State};

use crate::commands::{App, View, now, open_in_browser, view_of};
use crate::epub::{self, EpubFile};
use crate::google::{DriveFile, Failure, Google};
use crate::import;
use crate::model::{Book, BookLook, UNSORTED};
use crate::store::{self, DriveLink};
use crate::sync::Sync;
use crate::upload::Uploads;

pub struct Drive {
    pub google: Google,
    link: Mutex<DriveLink>,
    /// ログインを始めた回数。待っているあいだに増えたら、その前のログインはやめる
    sign_ins: AtomicU32,
    pub uploads: Uploads,
    /// 書き出しを始めた・やめた回数。変わったら、前の書き出しは止まる
    pub exports: AtomicU32,
    pub sync: Sync,
}

impl Drive {
    pub fn start(root: &Path) -> Self {
        Self {
            google: Google::default(),
            link: Mutex::new(store::load_drive(root)),
            sign_ins: AtomicU32::new(0),
            uploads: Uploads::load(root),
            exports: AtomicU32::new(0),
            sync: Sync::default(),
        }
    }

    pub fn link(&self) -> DriveLink {
        self.link.lock().unwrap().clone()
    }

    pub fn email(&self) -> String {
        self.link().email
    }

    pub fn set_link(&self, root: &Path, link: DriveLink) -> Result<(), Failure> {
        store::save_drive(root, &link).map_err(Failure::disk)?;
        *self.link.lock().unwrap() = link;
        Ok(())
    }
}

/// 進み具合。id は本かアップロードの id
#[derive(Clone, Serialize)]
pub struct Progress<'a> {
    pub id: &'a str,
    pub done: u64,
}

/// 通信を待つ仕事を、窓とは別のところでする
pub async fn away<T: Send + 'static>(handle: AppHandle, f: impl FnOnce(&AppHandle, &App) -> Result<T, Failure> + Send + 'static) -> Result<T, Failure> {
    tauri::async_runtime::spawn_blocking(move || f(&handle, &handle.state::<App>())).await.map_err(|e| Failure::new(e.to_string()))?
}

// ---------------------------------------------------------------- つながり

#[tauri::command]
pub fn drive_status(app: State<App>) -> DriveLink {
    app.drive.link()
}

/// ブラウザーでログインしてもらい、ドライブとつなぐ。やめたら None
#[tauri::command]
pub async fn drive_connect(handle: AppHandle) -> Result<Option<DriveLink>, Failure> {
    away(handle, |handle, app| {
        let sign_ins = &app.drive.sign_ins;
        let turn = sign_ins.fetch_add(1, Ordering::SeqCst) + 1;
        let email = app.drive.google.sign_in(open_in_browser, || sign_ins.load(Ordering::SeqCst) != turn)?;
        // ブラウザーの後ろに隠れたままにならないように、前に出す
        if let Some(window) = handle.get_webview_window("main") {
            let _ = window.set_focus();
        }
        let Some(email) = email else { return Ok(None) };
        let old = app.drive.link();
        // 切れた許可をつなぎ直すときに、違うアカウントの本棚と混ざらないようにする
        if !old.email.is_empty() && !old.email.eq_ignore_ascii_case(&email) {
            app.drive.google.forget(&email)?;
            return Err(Failure::new("つないでいたアカウントと違います。変えるときは、先に「ドライブとのつながりをやめる」を押してください"));
        }
        let link = DriveLink { email, ..old };
        app.drive.set_link(&app.root, link.clone())?;
        Ok(Some(link))
    })
    .await
}

/// 待っているログインをやめる
#[tauri::command]
pub fn drive_cancel(app: State<App>) {
    app.drive.sign_ins.fetch_add(1, Ordering::SeqCst);
}

/// つながりをやめる。まだダウンロードしていないドライブの本は、このパソコンの本棚からだけ外す
#[tauri::command]
pub async fn drive_disconnect(handle: AppHandle) -> Result<(), Failure> {
    away(handle, |_, app| {
        app.drive.exports.fetch_add(1, Ordering::SeqCst);
        app.drive.sync.alone(|| {
            app.drive.google.forget(&app.drive.email())?;
            app.drive.set_link(&app.root, DriveLink::default())?;
            app.drive.uploads.clear();
            app.change(|l| {
                let mut state = l.state().clone();
                state.books.retain(|b| !b.is_drive() || b.downloaded);
                l.apply_sync(state);
            })
            .map_err(Failure::new)
        })
    })
    .await
}

// ---------------------------------------------------------------- 隠しフォルダの整理

/// 隠しフォルダの中身。root はいちばん上の id
#[derive(Serialize)]
pub struct Folder {
    root: String,
    files: Vec<DriveFile>,
}

#[tauri::command]
pub async fn drive_files(handle: AppHandle) -> Result<Folder, Failure> {
    away(handle, |_, app| {
        let email = app.drive.email();
        Ok(Folder { root: app.drive.google.root(&email)?, files: app.drive.google.files(&email)? })
    })
    .await
}

#[tauri::command]
pub async fn drive_create_folder(name: String, parent: String, handle: AppHandle) -> Result<DriveFile, Failure> {
    away(handle, move |_, app| app.drive.google.create_folder(&app.drive.email(), &name, &parent)).await
}

#[tauri::command]
pub async fn drive_rename(id: String, name: String, handle: AppHandle) -> Result<DriveFile, Failure> {
    away(handle, move |_, app| app.drive.google.rename(&app.drive.email(), &id, &name)).await
}

#[tauri::command]
pub async fn drive_move(id: String, from: String, to: String, handle: AppHandle) -> Result<DriveFile, Failure> {
    away(handle, move |_, app| app.drive.google.move_to(&app.drive.email(), &id, &from, &to)).await
}

/// 隠しフォルダから完全に消す。フォルダは中身ごと消える。gone は、いっしょに消えるもの全部の id。
/// 消した本は本棚からも外す（外した記録が残り、同期で、ほかの端末の本棚からも外れる）
#[tauri::command]
pub async fn drive_delete(id: String, gone: Vec<String>, handle: AppHandle) -> Result<(), Failure> {
    away(handle, move |_, app| {
        app.drive.google.delete(&app.drive.email(), &id)?;
        let books = app.change(|l| {
            let books: Vec<String> = l.state().books.iter().filter(|b| b.is_drive() && gone.contains(&b.drive_id)).map(|b| b.id.clone()).collect();
            l.delete_books(&books);
            books
        });
        books.map_err(Failure::new)?.iter().for_each(|id| import::delete_files(&app.root, id));
        Ok(())
    })
    .await
}

// ---------------------------------------------------------------- 本棚へ

#[derive(Serialize)]
pub struct Added {
    view: View,
    ids: Vec<String>,
}

/// 選んだドライブの本を、この順で「未分類」の左端に加える。もう本棚にある本は飛ばす
#[tauri::command]
pub fn drive_add(files: Vec<DriveFile>, app: State<App>) -> Result<Added, String> {
    app.change(|l| {
        let books: Vec<Book> = files.iter().filter(|f| l.state().books.iter().all(|b| b.drive_id != f.id)).filter_map(|f| new_book(f, now())).collect();
        let ids = books.iter().map(|b| b.id.clone()).collect();
        l.add_books(books);
        Added { view: view_of(l, None), ids }
    })
}

/// まだダウンロードしていない、灰色の本。id は、どの端末でも同じ本だと分かるように、ドライブの id から作る
fn new_book(f: &DriveFile, now: i64) -> Option<Book> {
    let id = format!("d-{}", f.id);
    import::is_safe_id(&id).then(|| Book {
        id,
        title: f.name.rsplit_once('.').map_or(f.name.as_str(), |(name, _)| name).into(),
        author: String::new(),
        publisher: String::new(),
        language: String::new(),
        file_name: f.name.clone(),
        file_size: f.size as i64,
        row_id: UNSORTED.into(),
        source: "drive".into(),
        added_at: now,
        last_read_at: 0,
        progress: 0.0,
        location: None,
        direction: "auto".into(),
        detected_vertical: true,
        has_cover: false,
        cover_version: 0,
        bookmarks: vec![],
        marks: vec![],
        look: BookLook::default(),
        drive_id: f.id.clone(),
        downloaded: false,
        pos: None,
    })
}

/// 灰色の本の表紙と題名を、EPUB の必要な部分だけを受け取って取り出す。
/// 通信がうまくいかず、あとで試し直したほうがよいときは false
#[tauri::command]
pub async fn drive_cover(id: String, handle: AppHandle) -> Result<bool, Failure> {
    away(handle, move |_, app| {
        let book = app.book(&id).map_err(Failure::new)?;
        if book.has_cover || book.downloaded || !import::is_safe_id(&id) {
            return Ok(true);
        }
        let (email, failed) = (app.drive.email(), Cell::new(false));
        let info = EpubFile::new(app.drive.google.remote(&email, &book.drive_id, book.file_size as u64, &failed)).and_then(|mut zip| {
            let mut read = |name: &str| zip.read(name);
            let package = epub::parse(&mut read)?;
            let cover = epub::read_cover(&package, &mut read);
            Ok((package, cover))
        });
        let Ok((package, cover)) = info else { return Ok(!failed.get()) };
        // 題名は読めたのに、表紙の途中で通信が切れたとき
        if failed.get() {
            return Ok(false);
        }
        // 受け取っているあいだにダウンロードが済んだか、本棚から外していたら、何もしない
        if !app.book(&id).is_ok_and(|b| !b.downloaded) {
            return Ok(true);
        }
        if let Some(data) = &cover {
            std::fs::create_dir_all(import::book_dir(&app.root, &id)).map_err(Failure::disk)?;
            std::fs::write(import::cover_file(&app.root, &id), data).map_err(Failure::disk)?;
        }
        app.change(|l| {
            l.update_book(&id, |b| {
                if b.downloaded {
                    return;
                }
                if !package.title.trim().is_empty() {
                    b.title = package.title;
                }
                b.author = package.creators.join("、");
                b.publisher = package.publisher;
                b.language = package.language;
                b.detected_vertical &= package.page_progression != "ltr";
                b.has_cover = cover.is_some();
                b.cover_version += 1;
            });
        })
        .map_err(Failure::new)?;
        Ok(true)
    })
    .await
}

/// 灰色の本をダウンロードして、題名・表紙・向きを読み直す
#[tauri::command]
pub async fn drive_download(id: String, handle: AppHandle) -> Result<(), Failure> {
    away(handle, move |handle, app| {
        let result = download(handle, app, &id);
        // 受け取っているあいだに本棚から外した本は、ファイルを残さず、失敗にもしない
        if app.book(&id).is_err() {
            import::delete_files(&app.root, &id);
            return Ok(());
        }
        result
    })
    .await
}

fn download(handle: &AppHandle, app: &App, id: &str) -> Result<(), Failure> {
    let mut book = app.book(id).map_err(Failure::new)?;
    if book.downloaded || !import::is_safe_id(id) {
        return Ok(());
    }
    let file = import::epub_file(&app.root, id);
    let part = file.with_extension("epub.part");
    std::fs::create_dir_all(import::book_dir(&app.root, id)).map_err(Failure::disk)?;
    let mut shown = 0;
    let received = app.drive.google.download(&app.drive.email(), &book.drive_id, &part, |done| {
        if done < shown || done - shown > 128 * 1024 {
            shown = done;
            let _ = handle.emit("drive-download", Progress { id, done });
        }
        true
    });
    let done = received.and_then(|_| std::fs::rename(&part, &file).map_err(Failure::disk)).and_then(|()| {
        // 受け取っているあいだに取り出した表紙を、読み直しで消さないように、今の本から始める
        book = app.book(id).map_err(Failure::new)?;
        import::read_downloaded(&app.root, &mut book).map_err(|e| Failure::new(format!("「{}」は{e}", book.title)))
    });
    if let Err(e) = done {
        let _ = std::fs::remove_file(&part);
        let _ = std::fs::remove_file(&file);
        return Err(e);
    }
    app.change(|l| {
        l.update_book(id, |b| {
            b.title = book.title;
            b.author = book.author;
            b.publisher = book.publisher;
            b.language = book.language;
            b.file_size = book.file_size;
            b.detected_vertical = book.detected_vertical;
            b.has_cover = book.has_cover;
            b.cover_version = b.cover_version.max(book.cover_version);
            b.downloaded = true;
        });
    })
    .map_err(Failure::new)
}
