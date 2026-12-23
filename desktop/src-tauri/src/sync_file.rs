//! ドライブの同期ファイル（`glowhoo-sync.json`）の形。スマホ版の `drive/SyncManager.kt` と同じ。
//! 入れるのは、本棚・段の構成、ドライブの本、消した記録だけ。

use std::collections::BTreeMap;

use serde::{Deserialize, Serialize};

use crate::model::{Book, Bookmark, LibraryState, Location, Mark, Shelf};

pub const NAME: &str = "glowhoo-sync.json";
const VERSION: i32 = 3;

/// 同期ファイルから読んだもの
#[derive(Clone, Debug, PartialEq, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct SyncFile {
    #[serde(default)]
    pub layout_updated_at: i64,
    #[serde(default)]
    pub shelves: Vec<Shelf>,
    #[serde(default)]
    pub books: Vec<Book>,
    #[serde(default)]
    pub tombstones: BTreeMap<String, i64>,
}

pub fn parse(json: &str) -> serde_json::Result<SyncFile> {
    let mut file: SyncFile = serde_json::from_str(json)?;
    for b in &mut file.books {
        b.source = "drive".into();
        b.downloaded = false;
    }
    Ok(file)
}

pub fn to_json(s: &LibraryState) -> serde_json::Result<String> {
    serde_json::to_string(&Out {
        version: VERSION,
        layout_updated_at: s.layout_updated_at,
        shelves: &s.shelves,
        books: s.books.iter().filter(|b| b.is_drive()).map(OutBook::from).collect(),
        tombstones: &s.tombstones,
    })
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct Out<'a> {
    version: i32,
    layout_updated_at: i64,
    shelves: &'a [Shelf],
    books: Vec<OutBook<'a>>,
    tombstones: &'a BTreeMap<String, i64>,
}

/// 出版社・本ごとの見た目・ダウンロード済みかなど、端末ごとのものは送らない
#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
struct OutBook<'a> {
    id: &'a str,
    drive_id: &'a str,
    file_name: &'a str,
    file_size: i64,
    title: &'a str,
    author: &'a str,
    row_id: &'a str,
    #[serde(skip_serializing_if = "Option::is_none")]
    pos: Option<f64>,
    added_at: i64,
    last_read_at: i64,
    progress: f32,
    #[serde(skip_serializing_if = "Option::is_none")]
    location: Option<Location>,
    direction: &'a str,
    detected_vertical: bool,
    bookmarks: &'a [Bookmark],
    marks: &'a [Mark],
}

impl<'a> From<&'a Book> for OutBook<'a> {
    fn from(b: &'a Book) -> Self {
        Self {
            id: &b.id,
            drive_id: &b.drive_id,
            file_name: &b.file_name,
            file_size: b.file_size,
            title: &b.title,
            author: &b.author,
            row_id: &b.row_id,
            pos: b.pos,
            added_at: b.added_at,
            last_read_at: b.last_read_at,
            progress: b.progress,
            location: b.location,
            direction: &b.direction,
            detected_vertical: b.detected_vertical,
            bookmarks: &b.bookmarks,
            marks: &b.marks,
        }
    }
}
