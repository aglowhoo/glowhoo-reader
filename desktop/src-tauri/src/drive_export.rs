//! ドライブの本を、フォルダ分けのまま EPUB でパソコンのフォルダへ書き出す。スマホ版の `drive/DriveExport.kt` と同じ決まり。
//! - 選んだフォルダの中に「Glowhoo Reader」を作り、その中に入れる。「Glowhoo Reader」そのものを選んだときは、その中に入れる
//! - 1冊ごとに md5 を確かめる。保存先にあるファイルは上書きしない（同じ名前で中身が違えば「(2)」を付ける）
//! - 同じ中身のファイルがもうあれば飛ばすので、止まっても、同じ保存先を選べば残りだけを書き出す

use std::collections::HashSet;
use std::fs;
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::sync::atomic::{AtomicUsize, Ordering};

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, State};
use tauri_plugin_dialog::DialogExt;

use crate::commands::App;
use crate::drive::away;
use crate::google::{Failure, Kind};
use crate::upload::md5_of;

const FOLDER: &str = "Glowhoo Reader";
const PARALLEL: usize = 4;
/// 保存先の空きを、これより減らさない
const KEEP_FREE: u64 = 500 * 1024 * 1024;
/// ファイル名の長さの上限（バイト）。スマホ版で書き出したときと同じ名前になるようにする
const NAME_BYTES: usize = 235;
const AGAIN: &str = "もう一度、同じ保存先を選ぶと、残りだけを書き出します";

/// 書き出す本。path は、いちばん上からのフォルダの名前
#[derive(Deserialize)]
pub struct Item {
    id: String,
    name: String,
    path: Vec<String>,
    size: u64,
    md5: String,
}

#[derive(Clone, Serialize)]
struct Step {
    done: usize,
    bytes: u64,
}

#[derive(Serialize)]
pub struct End {
    ok: bool,
    message: String,
}

/// 保存先を選ぶ窓を出す。やめたら None
#[tauri::command]
pub async fn pick_folder(app: AppHandle, window: tauri::WebviewWindow) -> Option<PathBuf> {
    app.dialog().file().set_parent(&window).blocking_pick_folder()?.into_path().ok()
}

#[tauri::command]
pub fn export_cancel(app: State<App>) {
    app.drive.exports.fetch_add(1, Ordering::SeqCst);
}

#[tauri::command]
pub async fn export_books(books: Vec<Item>, to: PathBuf, handle: AppHandle) -> Result<End, Failure> {
    away(handle, move |handle, app| {
        let turn = app.drive.exports.fetch_add(1, Ordering::SeqCst) + 1;
        let cancelled = || app.drive.exports.load(Ordering::SeqCst) != turn;
        let target = Target::new(to);
        let (next, failed) = (AtomicUsize::new(0), AtomicUsize::new(0));
        let step = Mutex::new(Step { done: 0, bytes: 0 });
        let stopped = Mutex::new(None::<String>);
        std::thread::scope(|scope| {
            for _ in 0..PARALLEL.min(books.len()) {
                scope.spawn(|| {
                    while let Some(book) = books.get(next.fetch_add(1, Ordering::SeqCst)) {
                        let stop = || cancelled() || stopped.lock().unwrap().is_some();
                        if stop() {
                            return;
                        }
                        match export_one(app, book, &target, &stop) {
                            Ok(true) => {}
                            Ok(false) => return,
                            // この本だけの失敗（ドライブで見つからないなど）は飛ばして続ける
                            Err(e) if matches!(e.kind, Kind::Status(_)) && !e.expired => _ = failed.fetch_add(1, Ordering::SeqCst),
                            Err(e) => {
                                let why = if e.kind == Kind::Offline { "通信が切れました".into() } else { e.text };
                                stopped.lock().unwrap().get_or_insert(why);
                                return;
                            }
                        }
                        let mut step = step.lock().unwrap();
                        step.done += 1;
                        step.bytes += book.size;
                        let _ = handle.emit("drive-export", step.clone());
                    }
                });
            }
        });
        let failed = failed.into_inner();
        let good = books.len() - failed;
        let message = match stopped.into_inner().unwrap() {
            Some(why) => format!("途中で止まりました：{why}。{AGAIN}"),
            None if cancelled() => format!("途中でやめました。{AGAIN}"),
            None if failed > 0 => format!("{good}冊を書き出しました。{failed}冊は書き出せませんでした。{AGAIN}"),
            None => return Ok(End { ok: true, message: format!("{good}冊を書き出しました。どの本も、中身がもとと同じことを確かめました") }),
        };
        Ok(End { ok: false, message })
    })
    .await
}

/// 1冊書き出す。途中でやめたら false
fn export_one(app: &App, book: &Item, target: &Target, stop: &impl Fn() -> bool) -> Result<bool, Failure> {
    let Some(file) = target.claim(book).map_err(Failure::disk)? else { return Ok(true) };
    let part = part_of(&file);
    let write = || {
        for last in [false, true] {
            if free_space(&target.top).is_some_and(|free| free < KEEP_FREE + book.size) {
                return Err(Failure { kind: Kind::Disk, ..Failure::new("保存先の空き容量が残り少なくなりました") });
            }
            if !app.drive.google.download(&app.drive.email(), &book.id, &part, |_| !stop())? {
                return Ok(false);
            }
            if md5_of(&part).map_err(Failure::disk)? == book.md5 {
                break;
            }
            if last {
                return Err(Failure { kind: Kind::Offline, ..Failure::new("") });
            }
        }
        // 途中で止まったファイルが本に見えないように、書き終えてから本当の名前にする
        fs::rename(&part, &file).map_err(Failure::disk).map(|()| true)
    };
    let result = write();
    if !matches!(result, Ok(true)) {
        let _ = fs::remove_file(&part);
    }
    result
}

struct Target {
    top: PathBuf,
    /// この書き出しで使った名前。Windows では、大文字と小文字だけが違う名前は同じファイルになる
    taken: Mutex<HashSet<String>>,
}

impl Target {
    fn new(to: PathBuf) -> Self {
        let itself = to.file_name().is_some_and(|n| n.eq_ignore_ascii_case(FOLDER));
        Self { top: if itself { to } else { child(&to, FOLDER) }, taken: Mutex::default() }
    }

    /// 書き出す先を決める。同じ中身のファイルがもうあれば None
    fn claim(&self, book: &Item) -> std::io::Result<Option<PathBuf>> {
        let dir = book.path.iter().fold(self.top.clone(), |dir, name| child(&dir, &clean_name(name)));
        fs::create_dir_all(&dir)?;
        let name = clean_name(&book.name);
        let (base, ext) = name.rfind('.').map_or((name.as_str(), ""), |i| name.split_at(i));
        for i in 1.. {
            let file = dir.join(if i == 1 { name.clone() } else { format!("{base} ({i}){ext}") });
            if !self.taken.lock().unwrap().insert(file.to_string_lossy().to_lowercase()) {
                continue;
            }
            // 前に途中で止まったときの、書きかけのファイル
            let _ = fs::remove_file(part_of(&file));
            match fs::metadata(&file) {
                Err(_) => return Ok(Some(file)),
                Ok(m) if m.is_file() && m.len() == book.size && md5_of(&file)? == book.md5 => return Ok(None),
                Ok(_) => {}
            }
        }
        unreachable!()
    }
}

fn part_of(file: &Path) -> PathBuf {
    let mut name = file.as_os_str().to_owned();
    name.push(".part");
    name.into()
}

/// dir の中のフォルダの場所。同じ名前のファイルがあれば、別の名前にする
fn child(dir: &Path, name: &str) -> PathBuf {
    let mut path = dir.join(name);
    for i in 2.. {
        if !path.is_file() {
            break;
        }
        path = dir.join(format!("{name} ({i})"));
    }
    path
}

/// ファイル名に使えない文字を「_」にし、長すぎる名前は拡張子を残して縮める
fn clean_name(name: &str) -> String {
    let safe: String = name.chars().map(|c| if c.is_control() || r#"\/:*?"<>|"#.contains(c) { '_' } else { c }).collect();
    // Windows は、終わりの点と空白を落とす
    let safe = safe.trim().trim_end_matches(['.', ' ']);
    let (base, ext) = safe.rsplit_once('.').filter(|(_, e)| !e.is_empty() && e.len() <= 8).unwrap_or((safe, ""));
    if safe.is_empty() {
        return "_".into();
    }
    let ext = if ext.is_empty() { String::new() } else { format!(".{ext}") };
    let mut end = base.len().min(NAME_BYTES - ext.len());
    while !base.is_char_boundary(end) {
        end -= 1;
    }
    let base = base[..end].trim_end();
    // CON や NUL などは、機器の名前として扱われて作れない
    let first = base.split('.').next().unwrap_or_default().trim_end().to_uppercase();
    let port = first.strip_prefix("COM").or(first.strip_prefix("LPT")).is_some_and(|n| n.len() == 1 && n != "0" && n.parse::<u8>().is_ok());
    let reserved = port || ["CON", "PRN", "AUX", "NUL"].contains(&first.as_str());
    format!("{}{base}{ext}", if reserved { "_" } else { "" })
}

/// path のあるドライブの空き。分からなければ None
fn free_space(path: &Path) -> Option<u64> {
    use std::os::windows::ffi::OsStrExt;
    use windows_sys::Win32::Storage::FileSystem::GetDiskFreeSpaceExW;
    let wide: Vec<u16> = path.as_os_str().encode_wide().chain([0]).collect();
    let mut free = 0;
    // 安全：終わりに 0 を付けた文字列と、生きている変数を渡している
    let ok = unsafe { GetDiskFreeSpaceExW(wide.as_ptr(), &mut free, std::ptr::null_mut(), std::ptr::null_mut()) };
    (ok != 0).then_some(free)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn 使えない名前を直す() {
        for (name, expected) in [
            ("霧の港：上.epub", "霧の港：上.epub"),
            ("a/b\\c:d?.epub", "a_b_c_d_.epub"),
            (" 空白と点. . ", "空白と点"),
            ("..", "_"),
            ("con.epub", "_con.epub"),
            ("COM1", "_COM1"),
            ("COMET.epub", "COMET.epub"),
        ] {
            assert_eq!(clean_name(name), expected);
        }
        let long = clean_name(&format!("{}.epub", "海".repeat(100)));
        assert!(long.len() <= NAME_BYTES && long.ends_with("海.epub"));
    }

    #[test]
    fn 上書きせず_同じ本は飛ばす() {
        let to = std::env::temp_dir().join(format!("gh-export-{}", uuid::Uuid::new_v4()));
        let dir = to.join(FOLDER).join("小説");
        fs::create_dir_all(&dir).unwrap();
        fs::write(dir.join("a.epub"), "abc").unwrap();
        fs::write(dir.join("b.epub.part"), "途中").unwrap();
        let item = |name: &str, md5: &str| Item { id: String::new(), name: name.into(), path: vec!["小説".into()], size: 3, md5: md5.into() };
        let same = "900150983cd24fb0d6963f7d28e17f72";
        let target = Target::new(to.clone());
        assert_eq!(target.claim(&item("a.epub", same)).unwrap(), None);
        // 名前は同じで中身が違う本と、大文字だけが違う本
        assert_eq!(target.claim(&item("a.epub", "x")).unwrap(), Some(dir.join("a (2).epub")));
        assert_eq!(target.claim(&item("A.epub", "x")).unwrap(), Some(dir.join("A (3).epub")));
        assert_eq!(target.claim(&item("b.epub", "x")).unwrap(), Some(dir.join("b.epub")));
        assert!(!dir.join("b.epub.part").exists());
        assert_eq!(Target::new(to.join("glowhoo reader")).top, to.join("glowhoo reader"));
        assert!(free_space(&to).is_some());
        fs::remove_dir_all(to).unwrap();
    }
}
