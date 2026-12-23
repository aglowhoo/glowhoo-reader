//! パソコンの中の EPUB をアプリの保存場所に写し、本棚に置ける本にする。スマホ版の `epub/BookImporter.kt` と同じ。
//!
//! 本のファイルは `books/<本の id>/book.epub`、表紙は `books/<本の id>/cover.img`。

use std::fs::{self, File};
use std::io;
use std::path::{Path, PathBuf};

use crate::epub::{self, EpubError, EpubFile};
use crate::model::{Book, BookLook};

pub fn book_dir(root: &Path, id: &str) -> PathBuf {
    root.join("books").join(id)
}

pub fn epub_file(root: &Path, id: &str) -> PathBuf {
    book_dir(root, id).join("book.epub")
}

pub fn cover_file(root: &Path, id: &str) -> PathBuf {
    book_dir(root, id).join("cover.img")
}

/// 保存場所の外を指さない id か（id はフォルダの名前に使う。同期で届く id もあるため）
pub fn is_safe_id(id: &str) -> bool {
    !id.is_empty() && id.bytes().all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}

/// 本棚から消した本のファイルを消す
pub fn delete_files(root: &Path, id: &str) {
    if is_safe_id(id) {
        let _ = fs::remove_dir_all(book_dir(root, id));
    }
}

/// 表紙を EPUB から取り出し直す。表紙がなければ false
pub fn reload_cover(root: &Path, id: &str) -> Result<bool, EpubError> {
    let mut zip = EpubFile::open(&epub_file(root, id))?;
    let mut read = |name: &str| zip.read(name);
    let package = epub::parse(&mut read)?;
    let Some(data) = epub::read_cover(&package, &mut read) else { return Ok(false) };
    fs::write(cover_file(root, id), data).map_err(EpubError::Io)?;
    Ok(true)
}

/// EPUB を写して本を作る。本棚には、まだ加えない。
/// できなかったときは、写しかけのファイルを消し、画面に出す文を返す
pub fn import(root: &Path, source: &Path, row_id: &str, now: i64) -> Result<Book, String> {
    let id = uuid::Uuid::new_v4().to_string();
    let file_name = source.file_name().unwrap_or_default().to_string_lossy().into_owned();
    copy_and_read(root, source, &id, &file_name, row_id, now).map_err(|e| {
        let _ = fs::remove_dir_all(book_dir(root, &id));
        match e {
            EpubError::Broken => format!("「{file_name}」は{e}"),
            _ => e.to_string(),
        }
    })
}

fn copy_and_read(root: &Path, source: &Path, id: &str, file_name: &str, row_id: &str, now: i64) -> Result<Book, EpubError> {
    // 読み取り専用などの印は写さないように、中身だけを写す
    let mut from = File::open(source).map_err(EpubError::Io)?;
    fs::create_dir_all(book_dir(root, id)).map_err(EpubError::Io)?;
    let dest = epub_file(root, id);
    let file_size = File::create(&dest).and_then(|mut to| io::copy(&mut from, &mut to)).map_err(EpubError::Io)?;

    let mut zip = EpubFile::open(&dest)?;
    let mut read = |name: &str| zip.read(name);
    let package = epub::parse(&mut read)?;
    let cover = epub::read_cover(&package, &mut read);
    if let Some(data) = &cover {
        fs::write(cover_file(root, id), data).map_err(EpubError::Io)?;
    }
    let detected_vertical = epub::is_vertical(&package, &mut read);
    let title = if package.title.is_empty() { file_name.rsplit_once('.').map_or(file_name, |(name, _)| name).into() } else { package.title };
    Ok(Book {
        id: id.into(),
        title,
        author: package.creators.join("、"),
        publisher: package.publisher,
        language: package.language,
        file_name: file_name.into(),
        file_size: file_size as i64,
        row_id: row_id.into(),
        source: "local".into(),
        added_at: now,
        last_read_at: 0,
        progress: 0.0,
        location: None,
        direction: "auto".into(),
        detected_vertical,
        has_cover: cover.is_some(),
        cover_version: 0,
        bookmarks: vec![],
        marks: vec![],
        look: BookLook::default(),
        drive_id: String::new(),
        downloaded: true,
        pos: None,
    })
}

/// ダウンロードした本から、書名・表紙・向きなどを読み直して book に入れる。本に書いていない項目は、今のまま
pub fn read_downloaded(root: &Path, book: &mut Book) -> Result<(), EpubError> {
    let file = epub_file(root, &book.id);
    let mut zip = EpubFile::open(&file)?;
    let mut read = |name: &str| zip.read(name);
    let package = epub::parse(&mut read)?;
    if !book.has_cover
        && let Some(data) = epub::read_cover(&package, &mut read)
    {
        fs::write(cover_file(root, &book.id), data).map_err(EpubError::Io)?;
        book.has_cover = true;
        book.cover_version += 1;
    }
    book.detected_vertical = epub::is_vertical(&package, &mut read);
    book.file_size = fs::metadata(&file).map_err(EpubError::Io)?.len() as i64;
    let creators = package.creators.join("、");
    for (old, new) in [(&mut book.title, package.title), (&mut book.author, creators), (&mut book.publisher, package.publisher), (&mut book.language, package.language)] {
        if !new.trim().is_empty() {
            *old = new;
        }
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    const JPEG: &[u8] = b"\xFF\xD8\xFF\xE0 jpeg";
    const PNG: &[u8] = b"\x89PNG\r\n\x1A\n png";

    /// 架空の本。container.xml と、本文1つは自動で入れる
    fn epub(opf_path: &str, opf: &[u8], files: &[(&str, &[u8])]) -> Vec<u8> {
        let container = format!(r#"<?xml version="1.0"?><container><rootfiles><rootfile full-path="{opf_path}"/></rootfiles></container>"#);
        let mut all: Vec<(&str, &[u8])> = vec![("META-INF/container.xml", container.as_bytes()), (opf_path, opf)];
        all.extend(files);
        zip_of(&all)
    }

    fn zip_of(files: &[(&str, &[u8])]) -> Vec<u8> {
        let mut zip = zip::ZipWriter::new(io::Cursor::new(vec![]));
        for (name, data) in files {
            zip.start_file(*name, zip::write::SimpleFileOptions::default()).unwrap();
            zip.write_all(data).unwrap();
        }
        zip.finish().unwrap().into_inner()
    }

    /// 名前が UTF-8 だという印を消す（日本語の名前に印を付けない道具で作った EPUB のまね）
    fn without_utf8_flag(mut zip: Vec<u8>) -> Vec<u8> {
        for i in 0..zip.len() - 10 {
            match &zip[i..i + 4] {
                b"PK\x03\x04" => zip[i + 7] &= !8,
                b"PK\x01\x02" => zip[i + 9] &= !8,
                _ => {}
            }
        }
        zip
    }

    fn opf(metadata: &str, manifest: &str, spine: &str) -> String {
        format!(
            r##"<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:opf="http://www.idpf.org/2007/opf">{metadata}</metadata>
<manifest><item id="t1" href="text/1.xhtml" media-type="application/xhtml+xml"/>{manifest}</manifest><spine {spine}><itemref idref="t1"/></spine></package>"##
        )
    }

    struct Case {
        file: &'static str,
        data: Vec<u8>,
        /// 書名、著者、出版社、縦書き
        expected: (&'static str, &'static str, &'static str, bool),
        cover: Option<&'static [u8]>,
    }

    fn cases() -> Vec<Case> {
        let page: &[u8] = "<html><body><p>本文</p></body></html>".as_bytes();
        let vertical_css: &[u8] = b"html { writing-mode: vertical-rl; }";
        let utf16 = |s: String| [vec![0xFF, 0xFE], s.replace("utf-8", "utf-16").encode_utf16().flat_map(u16::to_le_bytes).collect()].concat();
        vec![
            Case {
                file: "gh1 役割3.epub",
                data: epub(
                    "OEBPS/p.opf",
                    opf(
                        r##"<dc:title id="t">灯台 &amp; &#x6D77;<![CDATA[ <上>]]></dc:title><dc:title>別の題</dc:title>
                        <dc:creator id="a">青井 空</dc:creator><dc:creator id="b">絵を描く人</dc:creator><dc:creator id="c">赤城 陸</dc:creator>
                        <meta refines="#a" property="role" scheme="marc:relators">aut</meta><meta refines="#b" property="role">ill</meta>
                        <meta refines="#c" property="role"> AUT </meta><dc:publisher>架空社</dc:publisher><dc:language>ja</dc:language>"##,
                        r#"<item id="x" href="img/a.jpg" media-type="image/jpeg" properties="cover-image"/>"#,
                        r#"page-progression-direction="rtl""#,
                    )
                    .as_bytes(),
                    &[("OEBPS/text/1.xhtml", page), ("OEBPS/img/a.jpg", JPEG)],
                ),
                expected: ("灯台 & 海 <上>", "青井 空、赤城 陸", "架空社", true),
                cover: Some(JPEG),
            },
            Case {
                file: "gh2 役割2.epub",
                data: epub(
                    "p.opf",
                    opf(
                        r#"<dc:title>霧の港</dc:title><dc:creator opf:role="ill">絵を描く人</dc:creator><dc:creator opf:role="aut">青井 空</dc:creator><meta name="cover" content="c1"/>"#,
                        r#"<item id="s" href="s.css" media-type="text/css"/><item id="c1" href="a.png" media-type="image/png"/><item id="cover2" href="b.jpg" media-type="image/jpeg"/>"#,
                        "",
                    )
                    .as_bytes(),
                    &[("text/1.xhtml", page), ("s.css", vertical_css), ("a.png", PNG), ("b.jpg", JPEG)],
                ),
                expected: ("霧の港", "青井 空", "", true),
                cover: Some(PNG),
            },
            Case {
                file: "gh3 SVG表紙.epub",
                data: without_utf8_flag(epub(
                    "本/中/p.opf",
                    opf(
                        r#"<dc:title>雪の図書館</dc:title><dc:creator>役割なし</dc:creator><dc:creator opf:role="ill">絵を描く人</dc:creator>"#,
                        r#"<item id="v" href="../%E8%A1%A8%E7%B4%99/c.svg" media-type="image/svg+xml" properties="svg cover-image"/>"#,
                        "",
                    )
                    .as_bytes(),
                    &[
                        ("本/中/text/1.xhtml", page),
                        ("本/表紙/c.svg", br#"<svg xmlns:xlink="http://www.w3.org/1999/xlink"><image xlink:href="./%E7%B5%B5/a%20b.png" /></svg>"#),
                        ("本/表紙/絵/a b.png", PNG),
                    ],
                )),
                expected: ("雪の図書館", "役割なし", "", false),
                cover: Some(PNG),
            },
            Case {
                file: "gh4 題名なし.v2.epub",
                data: epub(
                    "p.opf",
                    &utf16(opf(
                        "<dc:title> </dc:title>",
                        r#"<item id="s" href="s.css" media-type="text/css"/><item id="v" href="cover.svg" media-type="image/svg+xml"/>"#,
                        r#"page-progression-direction="ltr""#,
                    )),
                    &[("text/1.xhtml", page), ("s.css", vertical_css), ("cover.svg", b"<svg><rect/></svg>")],
                ),
                expected: ("gh4 題名なし.v2", "", "", false),
                cover: None,
            },
            Case {
                file: "gh5 絵の人だけ.epub",
                data: epub(
                    "p.opf",
                    opf(
                        r#"<dc:title>画集</dc:title><dc:creator opf:role="ill">一人目</dc:creator><dc:creator opf:role="ill">二人目</dc:creator>"#,
                        r#"<item id="i" href="img/Book_Cover.jpg" media-type="image/jpeg"/>"#,
                        "",
                    )
                    .as_bytes(),
                    &[("text/1.xhtml", br#"<html style="writing-mode: vertical-rl"><body/></html>"#), ("img/Book_Cover.jpg", JPEG)],
                ),
                expected: ("画集", "一人目", "", true),
                cover: Some(JPEG),
            },
        ]
    }

    fn temp() -> PathBuf {
        let d = std::env::temp_dir().join(format!("glowhoo-test-{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(&d).unwrap();
        d
    }

    #[test]
    fn 書名と著者と表紙と縦書きを読む() {
        let root = temp();
        for case in cases() {
            let source = root.join(case.file);
            fs::write(&source, &case.data).unwrap();
            let b = import(&root, &source, "row", 5).unwrap();
            assert_eq!((b.title.as_str(), b.author.as_str(), b.publisher.as_str(), b.detected_vertical), case.expected, "{}", case.file);
            assert_eq!(fs::read(cover_file(&root, &b.id)).ok().as_deref(), case.cover, "{}", case.file);
            assert_eq!((b.has_cover, b.file_name.as_str()), (case.cover.is_some(), case.file));
            assert_eq!(fs::read(epub_file(&root, &b.id)).unwrap(), case.data);
            assert_eq!((b.file_size, b.row_id.as_str(), b.added_at), (case.data.len() as i64, "row", 5));
        }
        fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn 開けないファイルは理由を返して何も残さない() {
        let root = temp();
        let good = opf("", "", "");
        let cases: [(&str, Vec<u8>, &str); 7] = [
            ("ZIPではない.epub", b"hello".to_vec(), "「ZIPではない.epub」はEPUBとして開けませんでした"),
            ("空.epub", vec![], "「空.epub」はEPUBとして開けませんでした"),
            ("途中まで.epub", epub("p.opf", good.as_bytes(), &[])[..200].to_vec(), "「途中まで.epub」はEPUBとして開けませんでした"),
            ("ただのZIP.epub", zip_of(&[("a.txt", b"a")]), "EPUBの構成ファイル（container.xml）が見つかりません"),
            ("OPFなし.epub", zip_of(&[("META-INF/container.xml", br#"<container><rootfile full-path="x.opf"/></container>"#)]), "OPFファイル（x.opf）が見つかりません"),
            ("本文なし.epub", epub("p.opf", b"<package><manifest/><spine/></package>", &[]), "本文のファイルがありません"),
            ("壊れたOPF.epub", epub("p.opf", b"<package><metadata></package>", &[]), "「壊れたOPF.epub」はEPUBとして開けませんでした"),
        ];
        for (name, data, message) in cases {
            fs::write(root.join(name), data).unwrap();
            assert_eq!(import(&root, &root.join(name), "row", 0).unwrap_err(), message);
        }
        assert!(import(&root, &root.join("ない.epub"), "row", 0).unwrap_err().starts_with("ファイルを開けません"));
        assert_eq!(fs::read_dir(root.join("books")).unwrap().count(), 0);
        fs::remove_dir_all(root).unwrap();
    }

    #[test]
    fn 相対パスをたどる() {
        assert_eq!(epub::resolve("OEBPS/text", "../img/a%20b.png#x"), "OEBPS/img/a b.png");
        assert_eq!(epub::resolve("a", "/b/./c"), "b/c");
        assert_eq!(epub::resolve("", "../../%E8%A1%A8%あ.png"), "表%あ.png");
    }
}
