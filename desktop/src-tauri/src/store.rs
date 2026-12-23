//! 本棚の情報を `library.json` に保存する。形はスマホ版の `library.json` と同じ。

use std::fs::{self, File};
use std::io::{self, Write};
use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};
use serde_json::Value;

use crate::model::{LibraryState, UNSORTED};

const FILE: &str = "library.json";
const SETTINGS: &str = "settings.json";
const DRIVE: &str = "drive.json";

/// Google ドライブとのつながり。ログインの情報そのものは、Windows の資格情報マネージャーにしまう（google.rs）
#[derive(Debug, Default, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct DriveLink {
    /// つないでいるアカウント。空なら、つないでいない
    pub email: String,
    /// 同期ファイルの id。空なら、まだこのパソコンと合わせたことがない
    pub sync_file_id: String,
    /// 最後に同期できた時刻
    pub last_sync_at: i64,
}

#[derive(Serialize)]
struct Saved<'a> {
    version: i32,
    #[serde(flatten)]
    state: &'a LibraryState,
}

pub fn save(dir: &Path, state: &LibraryState) -> io::Result<()> {
    replace(dir, FILE, &to_bytes(state)?)
}

pub fn to_bytes(state: &LibraryState) -> io::Result<Vec<u8>> {
    Ok(serde_json::to_vec(&Saved { version: 1, state })?)
}

/// 書きかけで止まっても前の中身が残るよう、別のファイルに書いてから置き換える
pub fn replace(dir: &Path, name: &str, bytes: &[u8]) -> io::Result<()> {
    fs::create_dir_all(dir)?;
    let tmp = dir.join(format!("{name}.tmp"));
    let mut f = File::create(&tmp)?;
    f.write_all(bytes)?;
    f.sync_all()?;
    drop(f);
    fs::rename(&tmp, dir.join(name))
}

/// 設定。中身の意味は画面（`src/lib/prefs.svelte.ts`）が決める。まだないか読めなければ null（はじめの設定）
pub fn load_settings(dir: &Path) -> Value {
    fs::read(dir.join(SETTINGS)).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default()
}

pub fn save_settings(dir: &Path, settings: &Value) -> io::Result<()> {
    replace(dir, SETTINGS, &serde_json::to_vec_pretty(settings)?)
}

pub fn load_drive(dir: &Path) -> DriveLink {
    fs::read(dir.join(DRIVE)).ok().and_then(|b| serde_json::from_slice(&b).ok()).unwrap_or_default()
}

pub fn save_drive(dir: &Path, link: &DriveLink) -> io::Result<()> {
    replace(dir, DRIVE, &serde_json::to_vec_pretty(link)?)
}

/// 読む。まだなければ空の本棚。
/// 中身が壊れていたら、上書きしないように `library.broken.<時刻>.json` に名前を変えて残し、その場所も返す。
/// ファイルを読めなかったときは、空の本棚で上書きしないようにエラーにする
pub fn load(dir: &Path, now: i64) -> io::Result<(LibraryState, Option<PathBuf>)> {
    let path = dir.join(FILE);
    let bytes = match fs::read(&path) {
        Ok(b) => b,
        Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok((LibraryState::default(), None)),
        Err(e) => return Err(e),
    };
    match serde_json::from_slice::<LibraryState>(&bytes) {
        Ok(mut s) => {
            if s.shelves.iter().all(|x| x.id != s.current_shelf_id) {
                s.current_shelf_id = UNSORTED.into();
            }
            Ok((s, None))
        }
        Err(_) => {
            let broken = dir.join(format!("library.broken.{now}.json"));
            fs::rename(&path, &broken)?;
            Ok((LibraryState::default(), Some(broken)))
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::sync_file;
    use serde_json::json;

    /// スマホ版が書く形（org.json は、小数点のいらない小数を整数で書く）。中身は架空
    fn phone_json() -> Value {
        serde_json::from_str(
            r#"{
            "version": 1, "currentShelfId": "s1", "layoutUpdatedAt": 1797957000123,
            "tombstones": { "b:x": 1797957000001, "k:drive-y": 5 },
            "shelves": [{ "id": "s1", "name": "棚", "wood": 3, "rows": [{ "id": "r1", "name": "段" }] }],
            "books": [
                {
                    "id": "drive-a", "title": "架空の本", "author": "著者", "publisher": "社", "language": "ja", "fileName": "a.epub",
                    "fileSize": 12345, "rowId": "r1", "source": "drive", "addedAt": 10, "lastReadAt": 20, "progress": 0.3330000042915344,
                    "location": { "spine": 10, "offset": -3 }, "direction": "vertical", "detectedVertical": true, "hasCover": true,
                    "coverVersion": 2, "driveId": "f-a", "downloaded": false, "pos": -4,
                    "look": { "fontScale": 120, "theme": "night" },
                    "bookmarks": [{ "id": "x1", "location": { "spine": 1, "offset": 513 }, "snippet": "「あ」", "createdAt": 30 }],
                    "marks": [{ "id": "m1", "start": { "spine": 1, "offset": 2 }, "end": { "spine": 1, "offset": 9 }, "style": "underline",
                        "color": "pink", "text": "本文", "note": "一行目\n二行目", "createdAt": 40, "updatedAt": 50 }]
                },
                {
                    "id": "local-b", "title": "", "author": "", "publisher": "", "language": "", "fileName": "", "fileSize": 0,
                    "rowId": "unsorted", "source": "local", "addedAt": 0, "lastReadAt": 0, "progress": 0, "location": null,
                    "direction": "auto", "detectedVertical": false, "hasCover": false, "coverVersion": 0, "downloaded": true,
                    "pos": 0.1234567890123456, "bookmarks": [], "marks": []
                }
            ]
        }"#,
        )
        .unwrap()
    }

    /// 数の書き方（4 と 4.0、桁の少ない小数）の違いをならす
    fn same(a: &Value, b: &Value) -> bool {
        match (a, b) {
            (Value::Number(x), Value::Number(y)) => x == y || x.as_f64().unwrap() as f32 == y.as_f64().unwrap() as f32,
            (Value::Array(x), Value::Array(y)) => x.len() == y.len() && x.iter().zip(y).all(|(p, q)| same(p, q)),
            (Value::Object(x), Value::Object(y)) => x.len() == y.len() && x.iter().all(|(k, p)| y.get(k).is_some_and(|q| same(p, q))),
            _ => a == b,
        }
    }

    fn dir() -> PathBuf {
        let d = std::env::temp_dir().join(format!("glowhoo-test-{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(&d).unwrap();
        d
    }

    #[test]
    fn スマホ版の形を読んで同じ形で書く() {
        let d = dir();
        fs::write(d.join(FILE), phone_json().to_string()).unwrap();
        let (state, broken) = load(&d, 0).unwrap();
        assert!(broken.is_none());
        assert_eq!(state.books[1].pos, Some(0.1234567890123456));
        save(&d, &state).unwrap();
        let written: Value = serde_json::from_slice(&fs::read(d.join(FILE)).unwrap()).unwrap();
        assert!(same(&phone_json(), &written), "{written:#}");
        assert_eq!(load(&d, 0).unwrap().0, state);
        assert_eq!(fs::read_dir(&d).unwrap().count(), 1); // 書きかけのファイルが残らない
        fs::remove_dir_all(d).unwrap();
    }

    #[test]
    fn 同期ファイルにはドライブの本だけを決まった項目で書く() {
        let state: LibraryState = serde_json::from_value(phone_json()).unwrap();
        let out: Value = serde_json::from_str(&sync_file::to_json(&state).unwrap()).unwrap();
        let mut expected = phone_json();
        expected["version"] = json!(3);
        expected.as_object_mut().unwrap().remove("currentShelfId");
        expected["books"].as_array_mut().unwrap().truncate(1);
        for k in ["publisher", "language", "source", "hasCover", "coverVersion", "downloaded", "look"] {
            expected["books"][0].as_object_mut().unwrap().remove(k);
        }
        assert!(same(&expected, &out), "{out:#}");
    }

    #[test]
    fn 欠けた項目は決まった値になり範囲のないマークは読み飛ばす() {
        let s: LibraryState =
            serde_json::from_str(r#"{"books":[{"id":"a","marks":[{"id":"m","start":{"spine":1}},{"id":"n","start":{},"end":{}}]}]}"#).unwrap();
        let b = &s.books[0];
        assert_eq!((b.row_id.as_str(), b.source.as_str(), b.direction.as_str()), (UNSORTED, "local", "auto"));
        assert!(b.detected_vertical && b.downloaded && b.pos.is_none() && b.location.is_none());
        assert_eq!(b.marks.iter().map(|m| m.id.as_str()).collect::<Vec<_>>(), ["n"]);
        assert_eq!((b.marks[0].style.as_str(), b.marks[0].start.offset), ("marker", -1));
    }

    #[test]
    fn 設定はないか壊れていればはじめの設定に戻る() {
        let d = dir();
        assert_eq!(load_settings(&d), Value::Null);
        save_settings(&d, &json!({ "theme": "eink" })).unwrap();
        assert_eq!(load_settings(&d), json!({ "theme": "eink" }));
        fs::write(d.join(SETTINGS), "{").unwrap();
        assert_eq!(load_settings(&d), Value::Null);
        fs::remove_dir_all(d).unwrap();
    }

    #[test]
    fn 壊れたファイルは残して空の本棚で始める() {
        let d = dir();
        assert_eq!(load(&d, 0).unwrap(), (LibraryState::default(), None));
        fs::write(d.join(FILE), "{\"books\": [").unwrap();
        let (state, broken) = load(&d, 77).unwrap();
        assert_eq!(state, LibraryState::default());
        assert_eq!(fs::read_to_string(broken.unwrap()).unwrap(), "{\"books\": [");
        assert!(!d.join(FILE).exists());
        fs::remove_dir_all(d).unwrap();
    }
}
