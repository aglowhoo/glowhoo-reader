//! 本棚・段・本のデータの形。スマホ版の `data/Models.kt` と同じ名前と意味で、JSON の形もそろえる
//! （しおりやマークが、同期ファイルでスマホと行き来するため）。

use std::collections::BTreeMap;

use serde::{Deserialize, Deserializer, Serialize};

/// 「未分類」の本棚と、その中のただ1つの段に使う固定の id
pub const UNSORTED: &str = "unsorted";

/// 本棚の奥の壁の木目の種類の数
pub const WOOD_COUNT: i32 = 10;

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct ShelfRow {
    pub id: String,
    #[serde(default)]
    pub name: String,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Shelf {
    pub id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub rows: Vec<ShelfRow>,
    /// 奥の壁の木目の番号。番号を持っていない古い本棚は -1
    #[serde(default = "no_wood")]
    pub wood: i32,
}

impl Shelf {
    pub fn wood_index(&self) -> i32 {
        if (0..WOOD_COUNT).contains(&self.wood) { self.wood } else { wood_of(&self.id) }
    }
}

/// id から決まる木目の番号。スマホ版（Java の文字列のハッシュ）と同じ番号になる
pub fn wood_of(id: &str) -> i32 {
    id.encode_utf16().fold(0i32, |h, c| h.wrapping_mul(31).wrapping_add(c as i32)).rem_euclid(WOOD_COUNT)
}

/// 本の中の位置。spine は章、offset はその章の本文の何文字目か。
/// -1 は章の先頭、-2 以下は章の中の絵で、-(2 + 章の中で何番目の絵か)
#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
pub struct Location {
    #[serde(default)]
    pub spine: i32,
    #[serde(default = "chapter_head")]
    pub offset: i32,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Bookmark {
    pub id: String,
    #[serde(default = "first_page")]
    pub location: Location,
    #[serde(default)]
    pub snippet: String,
    #[serde(default)]
    pub created_at: i64,
}

/// マーカー・下線とメモ。start〜end は選んだ文字の範囲（end は最後の文字の次）
#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Mark {
    pub id: String,
    pub start: Location,
    pub end: Location,
    /// "marker"（塗り）/ "underline"（下線）
    #[serde(default = "marker")]
    pub style: String,
    /// "yellow" / "pink" / "blue" / "green"
    #[serde(default = "yellow")]
    pub color: String,
    #[serde(default)]
    pub text: String,
    #[serde(default)]
    pub note: String,
    #[serde(default)]
    pub created_at: i64,
    #[serde(default)]
    pub updated_at: i64,
}

/// 本ごとに覚える読書の見た目。None の項目は共通の設定を使う
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase", default)]
pub struct BookLook {
    #[serde(skip_serializing_if = "Option::is_none")]
    pub font_scale: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub line_spacing: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub margin_v: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub margin_h: Option<i32>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub font_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub theme: Option<String>,
}

impl BookLook {
    pub fn is_empty(&self) -> bool {
        *self == Self::default()
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Book {
    pub id: String,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub author: String,
    #[serde(default)]
    pub publisher: String,
    #[serde(default)]
    pub language: String,
    #[serde(default)]
    pub file_name: String,
    #[serde(default)]
    pub file_size: i64,
    /// 置いている段の id。どの段にもなければ UNSORTED
    #[serde(default = "unsorted")]
    pub row_id: String,
    /// "local"（パソコンの中から取り込んだ本）/ "drive"
    #[serde(default = "local")]
    pub source: String,
    #[serde(default)]
    pub added_at: i64,
    #[serde(default)]
    pub last_read_at: i64,
    #[serde(default)]
    pub progress: f32,
    /// None は未読
    #[serde(default)]
    pub location: Option<Location>,
    /// "auto" / "horizontal" / "vertical"
    #[serde(default = "auto")]
    pub direction: String,
    #[serde(default = "yes")]
    pub detected_vertical: bool,
    #[serde(default)]
    pub has_cover: bool,
    #[serde(default)]
    pub cover_version: i32,
    #[serde(default)]
    pub bookmarks: Vec<Bookmark>,
    #[serde(default, deserialize_with = "marks")]
    pub marks: Vec<Mark>,
    #[serde(default, skip_serializing_if = "BookLook::is_empty")]
    pub look: BookLook,
    /// ドライブの本のファイル id（source が "drive" のとき）
    #[serde(default, skip_serializing_if = "String::is_empty")]
    pub drive_id: String,
    /// 本のファイルがこのパソコンにあるか
    #[serde(default = "yes")]
    pub downloaded: bool,
    /// 段の中の並び（小さいほど左）。None はまだ決まっていない本で、`Library` が置く
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub pos: Option<f64>,
}

impl Book {
    pub fn is_drive(&self) -> bool {
        self.source == "drive"
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct LibraryState {
    #[serde(default)]
    pub shelves: Vec<Shelf>,
    #[serde(default)]
    pub books: Vec<Book>,
    #[serde(default = "unsorted")]
    pub current_shelf_id: String,
    /// 本棚・段の構成か、ドライブの本の置き場所・並びを最後に変えた時刻
    #[serde(default)]
    pub layout_updated_at: i64,
    /// 消したしおり・マーク、本棚から外したドライブの本の記録（"b:<id>" / "m:<id>" / "k:<id>" → 消した時刻）
    #[serde(default)]
    pub tombstones: BTreeMap<String, i64>,
}

impl Default for LibraryState {
    fn default() -> Self {
        Self { shelves: vec![], books: vec![], current_shelf_id: unsorted(), layout_updated_at: 0, tombstones: BTreeMap::new() }
    }
}

/// 範囲の欠けたマークは、スマホ版と同じく読み飛ばす
fn marks<'de, D: Deserializer<'de>>(d: D) -> Result<Vec<Mark>, D::Error> {
    Vec::<serde_json::Value>::deserialize(d)?
        .into_iter()
        .filter(|m| m["start"].is_object() && m["end"].is_object())
        .map(|m| serde_json::from_value(m).map_err(serde::de::Error::custom))
        .collect()
}

fn no_wood() -> i32 {
    -1
}
fn chapter_head() -> i32 {
    -1
}
fn first_page() -> Location {
    Location { spine: 0, offset: -1 }
}
fn yes() -> bool {
    true
}
fn unsorted() -> String {
    UNSORTED.into()
}
fn local() -> String {
    "local".into()
}
fn auto() -> String {
    "auto".into()
}
fn marker() -> String {
    "marker".into()
}
fn yellow() -> String {
    "yellow".into()
}
