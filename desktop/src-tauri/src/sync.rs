//! 端末どうしの同期。隠しフォルダの `glowhoo-sync.json` と、手元の本棚を合わせる。
//! スマホ版の `drive/SyncManager.kt` と同じ決まりで、合わせるところは `merge.rs`。
//!
//! 同期するとき：アプリを開いた・戻ってきたとき、本を閉じたとき、変えてから20秒後、アプリを離れた・閉じたとき。
//! 20秒後だけをここで数え、ほかは画面の側（`drive.svelte.ts`）が呼ぶ

use std::collections::HashSet;
use std::sync::Mutex;
use std::sync::atomic::{AtomicU64, Ordering};
use std::thread::sleep;
use std::time::Duration;

use serde::Serialize;
use tauri::{AppHandle, Emitter, Manager};

use crate::commands::{App, now};
use crate::drive::away;
use crate::google::{Failure, Kind};
use crate::model::{Book, LibraryState};
use crate::store::DriveLink;
use crate::sync_file::SyncFile;
use crate::{import, merge, store, sync_file};

/// 変えてから送るまでの秒数。ページをめくるたびに送らないように、変えるのが止まってから数える
const QUIET: u32 = 20;
const BACKUP: &str = "sync-backup";

#[derive(Default)]
pub struct Sync {
    turn: Mutex<()>,
    /// 最後に送ったときの、本棚を変えた回数
    sent: AtomicU64,
}

impl Sync {
    /// 同期の途中でつながりをやめないように、同期と代わりばんこにする
    pub fn alone<T>(&self, f: impl FnOnce() -> T) -> T {
        let _turn = self.turn.lock().unwrap();
        f()
    }
}

/// 画面に出す、同期の様子
#[derive(Clone, Serialize)]
#[serde(rename_all = "camelCase")]
struct Status {
    running: bool,
    last_sync_at: i64,
    failure: Option<Failure>,
}

/// 同期する。edited なら、まだ送っていない変更があるときだけ
#[tauri::command]
pub async fn drive_sync(edited: bool, handle: AppHandle) -> Result<(), Failure> {
    away(handle, move |handle, app| run(handle, app, edited)).await
}

/// 変えるのが止まって20秒たったら送る。アプリが動いているあいだ、見張り続ける
pub fn watch(handle: AppHandle) {
    std::thread::spawn(move || {
        let app = handle.state::<App>();
        let (mut seen, mut quiet) = (0, 0);
        loop {
            sleep(Duration::from_secs(1));
            let edits = edits(&app);
            quiet = if edits == seen { quiet + 1 } else { 0 };
            seen = edits;
            if quiet == QUIET && !app.drive.link().email.is_empty() {
                // うまくいかなくても、次のきっかけでまた試す
                let _ = run(&handle, &app, true);
            }
        }
    });
}

fn edits(app: &App) -> u64 {
    app.read(|l| l.edits()).unwrap_or(0)
}

fn run(handle: &AppHandle, app: &App, edited: bool) -> Result<(), Failure> {
    app.drive.sync.alone(|| {
        if edited && edits(app) == app.drive.sync.sent.load(Ordering::SeqCst) {
            return Ok(());
        }
        let show = |running, failure| {
            let _ = handle.emit("drive-sync", Status { running, last_sync_at: app.drive.link().last_sync_at, failure });
        };
        show(true, None);
        let result = sync(app);
        show(false, result.as_ref().err().cloned());
        result
    })
}

fn sync(app: &App) -> Result<(), Failure> {
    let link = app.drive.link();
    let (email, google) = (link.email.as_str(), &app.drive.google);
    if email.is_empty() {
        return Err(Failure::new("Google ドライブとつながっていません"));
    }
    let first_time = link.sync_file_id.is_empty();
    let read = |id: &str| match google.read_text(email, id) {
        Ok(text) => Ok(Some(text)),
        Err(e) if e.kind == Kind::Status(404) => Ok(None),
        // 通信が切れたときなどは、上書きしないように、ここで止める
        Err(e) => Err(e),
    };
    let mut id = link.sync_file_id.clone();
    let mut text = if first_time { None } else { read(&id)? };
    if text.is_none() {
        id = google.find_file(email, sync_file::NAME)?.unwrap_or_default();
        text = if id.is_empty() { None } else { read(&id)? };
    }
    let text = text.filter(|t| !t.trim().is_empty());
    // 読み取れない中身を、手元の本棚で上書きしない
    let remote = text.as_deref().map(sync_file::parse).transpose().map_err(|_| Failure::new("同期ファイルを読み取れなかったので、同期を止めました"))?;

    if let (true, Some(text)) = (first_time, &text) {
        back_up(app, text)?;
    }

    // 隠しフォルダの中は、つながり先のファイルを決めるのに要るときだけ見る
    let local = app.read(|l| l.state().clone()).map_err(Failure::new)?;
    let look = remote.as_ref().is_some_and(|r| r.books.iter().any(|b| differs(&local, b) || first_time && removed(&local, b)));
    let hidden: HashSet<String> = if look { google.files(email)?.into_iter().map(|f| f.id).collect() } else { HashSet::new() };

    let (out, edits, gone) = app
        .change(|l| {
            let before: Vec<String> = l.state().books.iter().filter(|b| b.is_drive()).map(|b| b.id.clone()).collect();
            if let Some(remote) = &remote {
                let mut local = l.state().clone();
                if first_time {
                    forget_removed(&mut local, remote, &hidden);
                }
                l.apply_sync(merge::merge(&local, remote, first_time, &hidden, now()));
            }
            let kept: HashSet<&str> = l.state().books.iter().map(|b| b.id.as_str()).collect();
            let gone: Vec<String> = before.into_iter().filter(|id| !kept.contains(id.as_str())).collect();
            (sync_file::to_json(l.state()), l.edits(), gone)
        })
        .map_err(Failure::new)?;
    // ほかの端末で本棚から外された本は、このパソコンのファイルも消す
    gone.iter().for_each(|id| import::delete_files(&app.root, id));

    let out = out.map_err(|e| Failure::new(e.to_string()))?;
    if id.is_empty() {
        id = google.create_file(email, sync_file::NAME, &out)?;
    } else if remote.is_none() || remote != sync_file::parse(&out).ok() {
        // 何も変わっていなければ送らない（同じころにほかの端末が送ったものを、上書きしないように）
        google.update_file(email, &id, &out)?;
    }
    app.drive.sync.sent.store(edits, Ordering::SeqCst);
    app.drive.set_link(&app.root, DriveLink { sync_file_id: id, last_sync_at: now(), ..link })
}

/// 同じ本なのに、つながり先のファイルが違うか
fn differs(local: &LibraryState, theirs: &Book) -> bool {
    local.books.iter().any(|b| b.id == theirs.id && b.is_drive() && b.drive_id != theirs.drive_id)
}

fn removed(local: &LibraryState, theirs: &Book) -> bool {
    local.tombstones.contains_key(&format!("k:{}", theirs.id))
}

/// 合わせたことのないパソコンで、先に本棚から外してあった本の記録は、ほかの端末に効かせない。
/// ドライブから消してしまった本だけは、開けないので、ほかの端末からも外す
fn forget_removed(local: &mut LibraryState, remote: &SyncFile, hidden: &HashSet<String>) {
    for b in remote.books.iter().filter(|b| hidden.contains(&b.drive_id)) {
        local.tombstones.remove(&format!("k:{}", b.id));
    }
}

/// 初めて合わせる前に、ドライブの同期ファイルと手元の本棚の写しを残す
fn back_up(app: &App, text: &str) -> Result<(), Failure> {
    let (dir, at) = (app.root.join(BACKUP), now());
    store::replace(&dir, &format!("glowhoo-sync.{at}.json"), text.as_bytes()).map_err(Failure::disk)?;
    let library = app.read(|l| store::to_bytes(l.state())).map_err(Failure::new)?;
    library.and_then(|bytes| store::replace(&dir, &format!("library.{at}.json"), &bytes)).map_err(Failure::disk)
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn 合わせる前に外した本はドライブに残っていればほかの端末から外さない() {
        let mut local: LibraryState = serde_json::from_value(json!({ "tombstones": { "k:ある": 90, "k:消した": 90, "k:知らない": 90, "m:印": 90 } })).unwrap();
        let remote = sync_file::parse(r#"{ "books": [{ "id": "ある", "driveId": "f1", "pos": 0 }, { "id": "消した", "driveId": "f2", "pos": 1 }] }"#).unwrap();
        let hidden = HashSet::from(["f1".to_string()]);
        forget_removed(&mut local, &remote, &hidden);
        assert_eq!(local.tombstones.keys().collect::<Vec<_>>(), ["k:消した", "k:知らない", "m:印"]);
        let merged = merge::merge(&local, &remote, true, &hidden, 100);
        assert_eq!(merged.books.iter().map(|b| b.id.as_str()).collect::<Vec<_>>(), ["ある"]);
    }
}
