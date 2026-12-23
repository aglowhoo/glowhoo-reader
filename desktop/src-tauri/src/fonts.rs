//! ユーザーが読み込んだフォント。保存場所の `fonts/` に写し、読書画面と設定画面へアドレスで渡す。
//! 決まりはスマホ版の `FontStore.kt` と同じ。

use std::fs;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

use serde::Serialize;

pub const EXTENSIONS: [&str; 3] = ["ttf", "otf", "ttc"];

#[derive(Clone, Debug, PartialEq, Serialize)]
pub struct FontFile {
    name: String,
    /// 同じ名前で読み込み直したときに、前のフォントが使われないように、アドレスに付ける番号
    stamp: u64,
}

fn dir(root: &Path) -> PathBuf {
    root.join("fonts")
}

fn is_font(name: &str) -> bool {
    let ext = Path::new(name).extension().and_then(|e| e.to_str()).unwrap_or_default().to_ascii_lowercase();
    EXTENSIONS.contains(&ext.as_str())
}

/// `fonts/` の中のファイルの場所。外を指す名前と、フォントでないものは None
fn file(root: &Path, name: &str) -> Option<PathBuf> {
    (is_font(name) && !name.contains(['/', '\\', ':'])).then(|| dir(root).join(name))
}

pub fn list(root: &Path) -> Vec<FontFile> {
    let entries = fs::read_dir(dir(root)).into_iter().flatten().flatten();
    let mut fonts: Vec<FontFile> = entries
        .filter_map(|e| {
            let (name, meta) = (e.file_name().into_string().ok()?, e.metadata().ok()?);
            let stamp = meta.modified().ok()?.duration_since(UNIX_EPOCH).ok()?.as_millis() as u64;
            (meta.is_file() && is_font(&name)).then_some(FontFile { name, stamp })
        })
        .collect();
    fonts.sort_by_key(|f| f.name.to_lowercase());
    fonts
}

/// 保存場所に写し、その名前を返す。同じ名前があれば置き換える
pub fn import(root: &Path, from: &Path) -> Result<String, String> {
    let name = from.file_name().and_then(|n| n.to_str()).ok_or("ファイル名が分かりません")?;
    let to = file(root, name).ok_or("TTF・OTFのファイルを選んでください")?;
    let bytes = fs::read(from).map_err(|_| "ファイルを開けません")?;
    fs::create_dir_all(dir(root)).and_then(|_| fs::write(to, bytes)).map_err(|e| format!("読み込めませんでした（{e}）"))?;
    Ok(name.into())
}

pub fn delete(root: &Path, name: &str) {
    if let Some(path) = file(root, name) {
        let _ = fs::remove_file(path);
    }
}

pub fn read(root: &Path, name: &str) -> Option<Vec<u8>> {
    fs::read(file(root, name)?).ok()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn 読み込んだフォントだけを出し入れする() {
        let root = std::env::temp_dir().join(format!("glowhoo-test-{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(&root).unwrap();
        assert!(list(&root).is_empty());
        fs::write(root.join("手書き 風.OTF"), "a").unwrap();
        fs::write(root.join("メモ.txt"), "x").unwrap();

        assert_eq!(import(&root, &root.join("手書き 風.OTF")).unwrap(), "手書き 風.OTF");
        assert!(import(&root, &root.join("メモ.txt")).is_err());
        assert_eq!(list(&root).iter().map(|f| f.name.as_str()).collect::<Vec<_>>(), ["手書き 風.OTF"]);
        assert_eq!(read(&root, "手書き 風.OTF").unwrap(), b"a");

        // 外のファイルは、読めないし消せない
        for name in ["../手書き 風.OTF", "..\\手書き 風.OTF", "C:手書き 風.OTF", "../メモ.txt"] {
            assert!(read(&root, name).is_none());
            delete(&root, name);
        }
        delete(&root, "手書き 風.OTF");
        assert!(list(&root).is_empty() && root.join("手書き 風.OTF").exists() && root.join("メモ.txt").exists());
        fs::remove_dir_all(root).unwrap();
    }
}
