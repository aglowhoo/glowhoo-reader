//! EPUB を隠しフォルダへ送る。送り終えるまで、選んだファイルの写しと待ち行列を `uploads/` に取っておき、
//! アプリを閉じても、次に開いたときに届いたところから続ける。

use std::fs::{self, File};
use std::io::{self, Read, Seek, SeekFrom};
use std::path::{Path, PathBuf};
use std::sync::Mutex;
use std::thread::sleep;
use std::time::Duration;

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, State};

use crate::commands::App;
use crate::drive::{Progress, away};
use crate::epub::{self, EpubFile};
use crate::google::{Answer, DriveFile, Failure, Kind, Sent};
use crate::store;

const QUEUE: &str = "queue.json";
const TRIES: u64 = 3;
/// 一度に送る大きさ（256KB の倍数にする決まり）
const PART: usize = 1024 * 1024;

/// 送っている（待っている）本
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Upload {
    id: String,
    name: String,
    /// 送る先のフォルダ
    parent: String,
    size: u64,
    md5: String,
    /// 途中から続けるための送り先。まだ始めていなければ空。画面には渡さない
    session: String,
}

/// 画面に渡す形
#[derive(Serialize)]
pub struct Waiting {
    id: String,
    name: String,
    parent: String,
    size: u64,
}

impl From<&Upload> for Waiting {
    fn from(u: &Upload) -> Self {
        Self { id: u.id.clone(), name: u.name.clone(), parent: u.parent.clone(), size: u.size }
    }
}

pub struct Uploads {
    dir: PathBuf,
    queue: Mutex<Vec<Upload>>,
}

impl Uploads {
    pub fn load(root: &Path) -> Self {
        let dir = root.join("uploads");
        let queue = fs::read(dir.join(QUEUE)).ok().and_then(|b| serde_json::from_slice::<Vec<Upload>>(&b).ok()).unwrap_or_default();
        let uploads = Self { dir, queue: Mutex::new(vec![]) };
        // 待ち行列に入れる前に止まって、残った写しを片づける
        for file in fs::read_dir(&uploads.dir).into_iter().flatten().flatten() {
            if file.path().extension().is_some_and(|e| e == "epub") && queue.iter().all(|u| uploads.file(&u.id) != file.path()) {
                let _ = fs::remove_file(file.path());
            }
        }
        *uploads.queue.lock().unwrap() = queue.into_iter().filter(|u| uploads.file(&u.id).is_file()).collect();
        uploads
    }

    fn file(&self, id: &str) -> PathBuf {
        self.dir.join(format!("{id}.epub"))
    }

    fn get(&self, id: &str) -> Option<Upload> {
        self.queue.lock().unwrap().iter().find(|u| u.id == id).cloned()
    }

    fn change(&self, f: impl FnOnce(&mut Vec<Upload>)) -> io::Result<()> {
        let mut queue = self.queue.lock().unwrap();
        f(&mut queue);
        fs::create_dir_all(&self.dir)?;
        store::replace(&self.dir, QUEUE, &serde_json::to_vec(&*queue)?)
    }

    fn remove(&self, id: &str) {
        let _ = self.change(|q| q.retain(|u| u.id != id));
        let _ = fs::remove_file(self.file(id));
    }

    pub fn clear(&self) {
        let ids: Vec<String> = self.queue.lock().unwrap().iter().map(|u| u.id.clone()).collect();
        ids.iter().for_each(|id| self.remove(id));
    }

    /// 選んだ EPUB の写しを取り、parent のフォルダへ送る列に加える。known は、そのフォルダにある本の md5。
    /// 送らなかったときは、そのわけを返す
    fn add(&self, source: &Path, parent: &str, known: &[String]) -> Result<Waiting, String> {
        let name = source.file_name().unwrap_or_default().to_string_lossy().into_owned();
        let id = uuid::Uuid::new_v4().to_string();
        let file = self.file(&id);
        let result = self.copy(source, &file).map_err(|()| format!("「{name}」は EPUB として読めませんでした")).and_then(|(size, md5)| {
            if known.contains(&md5) || self.queue.lock().unwrap().iter().any(|u| u.parent == parent && u.md5 == md5) {
                return Err(format!("「{name}」はこのフォルダにもうあります"));
            }
            let named = if name.to_lowercase().ends_with(".epub") { name } else { format!("{name}.epub") };
            let upload = Upload { id, name: named, parent: parent.into(), size, md5, session: String::new() };
            let waiting = Waiting::from(&upload);
            self.change(|q| q.push(upload)).map_err(|e| Failure::disk(e).text)?;
            Ok(waiting)
        });
        if result.is_err() {
            let _ = fs::remove_file(&file);
        }
        result
    }

    /// 写しを取り、EPUB として読めるか確かめて、大きさと md5 を返す
    fn copy(&self, source: &Path, file: &Path) -> Result<(u64, String), ()> {
        let copied = fs::create_dir_all(&self.dir).and_then(|()| io::copy(&mut File::open(source)?, &mut File::create(file)?)).map_err(|_| ())?;
        let mut zip = EpubFile::open(file).map_err(|_| ())?;
        epub::parse(&mut |name| zip.read(name)).map_err(|_| ())?;
        Ok((copied, md5_of(file).map_err(|_| ())?))
    }

    /// 1冊送る。通信が切れたら、届いたところから続ける。途中でやめたら None
    fn send(&self, app: &App, id: &str, progress: impl Fn(u64)) -> Answer<Option<DriveFile>> {
        for attempt in 1..TRIES {
            match self.send_once(app, id, &progress) {
                Err(e) if e.is_temporary() => sleep(Duration::from_secs(2 * attempt)),
                result => return result,
            }
        }
        self.send_once(app, id, &progress)
    }

    fn send_once(&self, app: &App, id: &str, progress: &impl Fn(u64)) -> Answer<Option<DriveFile>> {
        let google = &app.drive.google;
        let Some(Upload { name, parent, size, mut session, .. }) = self.get(id) else { return Ok(None) };
        let mut sent = Sent::Until(0);
        if !session.is_empty() {
            match google.upload_status(&session, size) {
                Ok(s) => sent = s,
                // 送り先の期限が切れていたら、最初からやり直す
                Err(e) if matches!(e.kind, Kind::Status(400..=499)) && !e.is_temporary() => session.clear(),
                Err(e) => return Err(e),
            }
        }
        if session.is_empty() {
            session = google.start_upload(&app.drive.email(), &name, &parent, size)?;
            self.change(|q| q.iter_mut().filter(|u| u.id == id).for_each(|u| u.session = session.clone())).map_err(Failure::disk)?;
        }
        let mut file = File::open(self.file(id)).map_err(Failure::disk)?;
        loop {
            let from = match sent {
                Sent::Until(n) => n,
                Sent::Done(f) => {
                    self.remove(id);
                    return Ok(Some(f));
                }
            };
            if self.get(id).is_none() {
                return Ok(None);
            }
            progress(from);
            let mut data = vec![0; PART.min(size.saturating_sub(from) as usize)];
            file.seek(SeekFrom::Start(from)).and_then(|_| file.read_exact(&mut data)).map_err(Failure::disk)?;
            if data.is_empty() {
                return Err(Failure::new("送れませんでした"));
            }
            sent = google.upload_part(&session, data, from, size)?;
        }
    }
}

/// ファイルの中身の md5。ドライブの md5 と同じ書き方
pub fn md5_of(file: &Path) -> io::Result<String> {
    use windows_sys::Win32::Security::Cryptography::{BCRYPT_MD5_ALG_HANDLE, BCryptHash};
    let data = fs::read(file)?;
    let length = u32::try_from(data.len()).map_err(io::Error::other)?;
    let mut out = [0u8; 16];
    // 安全：どれも生きている配列で、長さも渡している
    let status = unsafe { BCryptHash(BCRYPT_MD5_ALG_HANDLE, std::ptr::null(), 0, data.as_ptr(), length, out.as_mut_ptr(), 16) };
    if status != 0 {
        return Err(io::Error::other(format!("md5: {status:#x}")));
    }
    Ok(out.iter().map(|b| format!("{b:02x}")).collect())
}

/// 前に送り終えていない本
#[tauri::command]
pub fn uploads(app: State<App>) -> Vec<Waiting> {
    app.drive.uploads.queue.lock().unwrap().iter().map(Waiting::from).collect()
}

#[derive(Serialize)]
pub struct Queued {
    added: Vec<Waiting>,
    /// 送らなかった本ごとのわけ
    skipped: Vec<String>,
}

#[tauri::command]
pub async fn upload_add(paths: Vec<PathBuf>, parent: String, known: Vec<String>, handle: AppHandle) -> Result<Queued, Failure> {
    away(handle, move |_, app| {
        let mut queued = Queued { added: vec![], skipped: vec![] };
        for path in &paths {
            match app.drive.uploads.add(path, &parent, &known) {
                Ok(waiting) => queued.added.push(waiting),
                Err(why) => queued.skipped.push(why),
            }
        }
        Ok(queued)
    })
    .await
}

#[tauri::command]
pub async fn upload_send(id: String, handle: AppHandle) -> Result<Option<DriveFile>, Failure> {
    away(handle, move |handle, app| {
        let sent = app.drive.uploads.send(app, &id, |done| _ = handle.emit("drive-upload", Progress { id: &id, done }));
        sent.map_err(|e| if e.kind == Kind::Offline { Failure { text: "通信が切れました".into(), ..e } } else { e })
    })
    .await
}

#[tauri::command]
pub fn upload_cancel(id: String, app: State<App>) {
    app.drive.uploads.remove(&id);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn 中身の印はドライブと同じ書き方() {
        let file = std::env::temp_dir().join(format!("gh-md5-{}", uuid::Uuid::new_v4()));
        fs::write(&file, "abc").unwrap();
        assert_eq!(md5_of(&file).unwrap(), "900150983cd24fb0d6963f7d28e17f72");
        fs::remove_file(file).unwrap();
    }

    #[test]
    fn 送る列は開き直しても残り_余った写しは片づける() {
        let root = std::env::temp_dir().join(format!("gh-up-{}", uuid::Uuid::new_v4()));
        let uploads = Uploads::load(&root);
        let upload = |id: &str| Upload { id: id.into(), name: "架空.epub".into(), parent: "p".into(), size: 1, md5: "m".into(), session: "s".into() };
        uploads.change(|q| q.extend([upload("a"), upload("b")])).unwrap();
        for id in ["a", "c"] {
            fs::write(uploads.file(id), "x").unwrap();
        }
        // b は写しがないので送れず、c は列にないので消す
        let again = Uploads::load(&root);
        assert_eq!(*again.queue.lock().unwrap(), [upload("a")]);
        assert!(!again.file("c").exists());
        // EPUB でないものは、写しも残さない
        fs::write(root.join("x.epub"), "x").unwrap();
        assert_eq!(again.add(&root.join("x.epub"), "p", &[]).err().unwrap(), "「x.epub」は EPUB として読めませんでした");
        assert_eq!(fs::read_dir(&again.dir).unwrap().count(), 2);
        again.clear();
        assert!(!again.file("a").exists() && Uploads::load(&root).queue.lock().unwrap().is_empty());
        fs::remove_dir_all(root).unwrap();
    }
}
