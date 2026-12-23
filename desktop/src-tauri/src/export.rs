//! ハイライトとメモの書き出し。スマホ版の `epub/HighlightExport.kt` と `epub/TocReader.kt` と同じ決まり。

use std::collections::HashMap;

use percent_encoding::{NON_ALPHANUMERIC, percent_decode_str, utf8_percent_encode};
use quick_xml::Reader;
use quick_xml::escape::resolve_predefined_entity;
use quick_xml::events::{BytesStart, Event};

use crate::epub::{Package, ReadEntry, attribute, folder, resolve, to_text};
use crate::model::{Location, Mark};

/// 目次の1項目と、それが本の中のどこにあるか
#[derive(Clone, Debug, PartialEq)]
pub struct TocPoint {
    pub label: String,
    pub location: Location,
}

fn order(l: &Location) -> (i32, i32) {
    (l.spine, l.offset)
}

/// その位置が入っている章：位置より前にある、いちばん近い目次の項目。同じ場所に重なっていれば、目次で後ろにあるほう
fn chapter_index(at: &Location, chapters: &[TocPoint]) -> Option<usize> {
    (0..chapters.len()).filter(|&i| order(&chapters[i].location) <= order(at)).max_by_key(|&i| order(&chapters[i].location))
}

/// 書き出す文。本の中の順に並べ、章が変わるところに【章の名前】を挟む
pub fn format(title: &str, author: &str, marks: &[Mark], chapters: &[TocPoint]) -> String {
    let mut out = format!("『{}』\n", title.trim());
    if !author.trim().is_empty() {
        out += &format!("{}\n", author.trim());
    }
    let mut sorted: Vec<&Mark> = marks.iter().collect();
    sorted.sort_by_key(|m| order(&m.start));
    let mut current = None;
    for m in sorted {
        let chapter = chapter_index(&m.start, chapters);
        if let Some(i) = chapter.filter(|_| chapter != current) {
            out += &format!("\n【{}】\n", chapters[i].label);
            current = chapter;
        }
        out += &format!("\n「{}」\n", m.text.trim());
        if !m.note.trim().is_empty() {
            // メモが何行かあるときは、2行目からも1字下げてそろえる
            out += &format!("\u{3000}メモ：{}\n", m.note.trim().replace('\n', "\n\u{3000}"));
        }
    }
    out.trim_end().into()
}

/// 保存するときの、はじめのファイル名。Windows で使えない文字は _ にする
pub fn file_name(title: &str) -> String {
    let name: String = title.chars().map(|c| if c.is_control() || r#"<>:"/\|?*"#.contains(c) { '_' } else { c }).take(100).collect();
    let name = name.trim().trim_end_matches('.');
    format!("{}.txt", if name.is_empty() { "ハイライト" } else { name })
}

/// Google で検索するアドレス。長い文を選んでいても開けるように、初めの150字だけにする
pub fn search_url(text: &str) -> Option<String> {
    let words: String = text.split_whitespace().collect::<Vec<_>>().join(" ").chars().take(150).collect();
    (!words.is_empty()).then(|| format!("https://www.google.com/search?q={}", utf8_percent_encode(&words, NON_ALPHANUMERIC)))
}

/// 本の中のリンクのうち、開いてよいもの。Web ページとメールだけにして、ファイルやアプリを開くものは断る
pub fn web_link(url: &str) -> Option<String> {
    let url = tauri::Url::parse(url).ok()?;
    matches!(url.scheme(), "http" | "https" | "mailto").then(|| url.as_str().replace('"', "%22").replace(' ', "%20"))
}

// ---------------------------------------------------------------- 目次の位置

struct Entry {
    label: String,
    path: String,
    fragment: Option<String>,
}

/// 目次の各項目が、本の中のどこにあるか。目次が読めなければ空
pub fn chapters(package: &Package, read: &mut ReadEntry) -> Vec<TocPoint> {
    let mut load = |path: &Option<String>, parse: fn(&str, &str) -> Option<Vec<Entry>>| {
        let path = path.as_deref()?;
        parse(&to_text(&read(path)?), folder(path)).filter(|e| !e.is_empty())
    };
    let entries = load(&package.nav, parse_nav).or_else(|| load(&package.ncx, parse_ncx)).unwrap_or_default();
    let mut offsets: HashMap<String, HashMap<String, i32>> = HashMap::new();
    let points = entries.into_iter().filter_map(|e| {
        let spine = package.spine.iter().position(|p| *p == e.path)? as i32;
        let offset = e.fragment.map_or(0, |f| {
            let ids = offsets.entry(e.path.clone()).or_insert_with(|| read(&e.path).and_then(|d| id_offsets(&to_text(&d))).unwrap_or_default());
            ids.get(&f).copied().unwrap_or(0)
        });
        Some(TocPoint { label: e.label, location: Location { spine, offset } })
    });
    points.collect()
}

fn entry(label: &str, href: Option<String>, base: &str) -> Option<Entry> {
    let label = label.split_whitespace().collect::<Vec<_>>().join(" ");
    let href = href.filter(|h| !h.trim().is_empty() && !label.is_empty())?;
    let fragment = href.split_once('#').map(|(_, f)| percent_decode_str(f).decode_utf8_lossy().into_owned()).filter(|f| !f.is_empty());
    Some(Entry { label, path: resolve(base, &href), fragment })
}

fn reader(xml: &str) -> Reader<&[u8]> {
    let mut reader = Reader::from_str(xml);
    reader.config_mut().expand_empty_elements = true;
    reader
}

/// 文字と文字の参照なら、その文字。&nbsp; などの XML で決めていない参照も、1文字として数える
fn text_of(e: &Event) -> Option<String> {
    match e {
        Event::Text(t) => Some(t.xml10_content().into_owned()),
        Event::GeneralRef(r) => Some(match r.resolve_char_ref() {
            Ok(Some(c)) => c.into(),
            _ => resolve_predefined_entity(r).unwrap_or("\u{a0}").into(),
        }),
        _ => None,
    }
}

/// EPUB 3 の目次。epub:type="toc" の nav があればそれ、なければ最初の nav の中のリンクを順に
fn parse_nav(xml: &str, base: &str) -> Option<Vec<Entry>> {
    let is_toc = |e: &BytesStart| {
        let kind = e.attributes().flatten().find(|a| a.key.prefix().is_some() && a.key.local_name().into_inner() == "type");
        kind.is_some_and(|a| a.value.split_whitespace().any(|v| v == "toc"))
    };
    let mut navs: Vec<(bool, Vec<Entry>)> = vec![];
    let (mut depth, mut ruby) = (0, 0);
    let mut link: Option<(Option<String>, String)> = None;
    let mut reader = reader(xml);
    loop {
        let event = reader.read_event().ok()?;
        match &event {
            Event::Start(e) => match e.local_name().into_inner() {
                "nav" => {
                    if depth == 0 {
                        navs.push((is_toc(e), vec![]));
                    }
                    depth += 1;
                }
                "a" if depth > 0 => link = Some((attribute(e, "href"), String::new())),
                "rt" | "rp" => ruby += 1,
                _ => {}
            },
            Event::End(e) => match e.local_name().into_inner() {
                "nav" => depth -= 1,
                "a" => {
                    if let (Some((href, label)), Some((_, list))) = (link.take(), navs.last_mut()) {
                        list.extend(entry(&label, href, base));
                    }
                }
                "rt" | "rp" => ruby -= 1,
                _ => {}
            },
            Event::Eof => break,
            e => {
                if let (Some((_, label)), Some(t), 0) = (&mut link, text_of(e), ruby) {
                    *label += &t;
                }
            }
        }
    }
    let at = navs.iter().position(|(toc, _)| *toc).unwrap_or(0);
    navs.into_iter().nth(at).map(|(_, list)| list)
}

/// EPUB 2 の目次（NCX）。navPoint の順に、navLabel の文字と content の行き先
fn parse_ncx(xml: &str, base: &str) -> Option<Vec<Entry>> {
    let mut out = vec![];
    let (mut in_label, mut label) = (false, String::new());
    let mut reader = reader(xml);
    loop {
        let event = reader.read_event().ok()?;
        match &event {
            Event::Start(e) => match e.local_name().into_inner() {
                "navPoint" => label.clear(),
                "navLabel" => in_label = true,
                "content" => out.extend(entry(&label, attribute(e, "src"), base)),
                _ => {}
            },
            Event::End(e) if e.local_name().into_inner() == "navLabel" => in_label = false,
            Event::Eof => return Some(out),
            e if in_label => label += &text_of(e).unwrap_or_default(),
            _ => {}
        }
    }
}

/// 読書画面が中身ごと取り除く要素（reader.js の UNSAFE_TAGS）
const REMOVED: [&str; 9] = ["script", "iframe", "frame", "frameset", "object", "embed", "applet", "base", "meta"];
/// すぐ下の文字を数えない要素（reader.js の collectText）
const NO_TEXT: [&str; 4] = ["rt", "rp", "style", "title"];

/// 本文のファイルの中で、id の付いた要素が何文字目から始まるか。
/// 数え方は読書画面（reader.js の collectText）と同じ：空白だけのかたまりは数えない。文字の数は UTF-16 で数える
fn id_offsets(xml: &str) -> Option<HashMap<String, i32>> {
    let mut out = HashMap::new();
    let mut open: Vec<String> = vec![];
    let (mut in_body, mut removed, mut offset) = (false, 0, 0);
    let mut text = String::new();
    let mut reader = reader(xml);
    loop {
        let event = reader.read_event().ok()?;
        if let Some(t) = text_of(&event) {
            text += &t;
            continue;
        }
        // 文字のかたまりは、タグやコメントで区切られる
        let counted = in_body && removed == 0 && !open.last().is_some_and(|t| NO_TEXT.contains(&t.as_str()));
        if counted && !text.trim().is_empty() {
            offset += text.encode_utf16().count() as i32;
        }
        text.clear();
        match &event {
            Event::Start(e) => {
                let name = e.local_name().into_inner();
                in_body |= name == "body";
                removed += REMOVED.contains(&name) as i32;
                if let Some(id) = attribute(e, "id").filter(|_| in_body && removed == 0) {
                    out.entry(id).or_insert(offset);
                }
                open.push(name.into());
            }
            Event::End(e) => {
                let name = e.local_name().into_inner();
                in_body &= name != "body";
                removed -= REMOVED.contains(&name) as i32;
                open.pop();
            }
            Event::Eof => return Some(out),
            _ => {}
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn mark(spine: i32, offset: i32, text: &str, note: &str) -> Mark {
        serde_json::from_value(serde_json::json!({
            "id": format!("{spine}-{offset}"), "start": { "spine": spine, "offset": offset }, "end": { "spine": spine, "offset": offset + 5 }, "text": text, "note": note
        }))
        .unwrap()
    }

    fn point(label: &str, spine: i32, offset: i32) -> TocPoint {
        TocPoint { label: label.into(), location: Location { spine, offset } }
    }

    /// スマホ版の HighlightExportTest と同じ例
    #[test]
    fn writes_like_the_phone() {
        let chapters = [point("第一章 灯台", 1, 0), point("第二章 霧の港町", 2, 0)];
        let marks = [mark(2, 10, "地図にない道ばかりを選んだ。", ""), mark(1, 40, "灯りは一度も消えなかった。", ""), mark(1, 5, "波の音は、夜になると少しだけ近くなる。", "冒頭の場面と対になっている")];
        assert_eq!(
            format("白砂のアトラス", "著者名", &marks, &chapters),
            "『白砂のアトラス』\n著者名\n\n【第一章 灯台】\n\n「波の音は、夜になると少しだけ近くなる。」\n　メモ：冒頭の場面と対になっている\n\n「灯りは一度も消えなかった。」\n\n【第二章 霧の港町】\n\n「地図にない道ばかりを選んだ。」"
        );
        // 最初の章より前には見出しを付けない
        assert_eq!(
            format("白砂のアトラス", "", &[mark(0, 3, "まえがきの一文。", ""), mark(1, 0, "本文の一文。", "")], &chapters),
            "『白砂のアトラス』\n\n「まえがきの一文。」\n\n【第一章 灯台】\n\n「本文の一文。」"
        );
        assert_eq!(format("白砂のアトラス", "著者名", &[mark(1, 0, "一文。", "一行目\n二行目")], &[]), "『白砂のアトラス』\n著者名\n\n「一文。」\n　メモ：一行目\n　二行目");
        let nested = [point("第一部", 1, 0), point("第一章", 1, 0), point("1", 1, 120)];
        let at = |spine, offset| chapter_index(&Location { spine, offset }, &nested);
        assert_eq!((at(1, 50), at(1, 120), at(3, 0), at(0, 999)), (Some(1), Some(2), Some(2), None));
    }

    #[test]
    fn finds_where_chapters_start() {
        let nav = r##"<html xmlns:epub="x"><body><nav epub:type="landmarks"><a href="a.xhtml">表紙</a></nav>
            <nav epub:type="toc"><ol><li><a href="a.xhtml"><ruby>灯<rt>ひ</rt></ruby>の章</a></li><li><a href="a.xhtml#%E4%BA%8C">第&#x4E8C;節</a></li><li><a href="none.xhtml">ない</a></li></ol></nav></body></html>"##;
        // 数えるのは「灯が」2、「見えた。」4、&nbsp; を含む「A B」3、絵文字 2。ルビの読み・空白だけ・script は数えない
        let text = "<html><head><title>題</title></head><body>\n<p><ruby>灯<rt>ひ</rt></ruby>が</p>\r\n<p>見え<!-- 注 -->た。</p><script>x</script><p>A&nbsp;B😀</p><h2 id=\"二\">二</h2></body></html>";
        let ncx = r#"<ncx><navMap><navPoint><navLabel><text>一</text></navLabel><content src="a.xhtml"/><navPoint><navLabel><text>二</text></navLabel><content src="a.xhtml#二"/></navPoint></navPoint></navMap></ncx>"#;
        let files = HashMap::from([("t/nav.xhtml", nav), ("t/a.xhtml", text), ("t/toc.ncx", ncx)]);
        let mut read = |name: &str| files.get(name).map(|s| s.as_bytes().to_vec());
        let mut package = Package { spine: vec!["t/cover.xhtml".into(), "t/a.xhtml".into()], nav: Some("t/nav.xhtml".into()), ncx: Some("t/toc.ncx".into()), ..Default::default() };
        assert_eq!(chapters(&package, &mut read), [point("灯の章", 1, 0), point("第二節", 1, 11)]);
        package.nav = None;
        assert_eq!(chapters(&package, &mut read), [point("一", 1, 0), point("二", 1, 11)]);
    }

    #[test]
    fn makes_names_and_addresses_safe() {
        assert_eq!(file_name("灯台: 上/下?."), "灯台_ 上_下_.txt");
        assert_eq!(file_name(" .. "), "ハイライト.txt");
        assert_eq!(search_url("灯 台\n&q=x").unwrap(), "https://www.google.com/search?q=%E7%81%AF%20%E5%8F%B0%20%26q%3Dx");
        assert_eq!(search_url(" \n"), None);
        assert_eq!(web_link("https://example.com/灯 台?a=1#b").unwrap(), "https://example.com/%E7%81%AF%20%E5%8F%B0?a=1#b");
        assert_eq!(web_link("HTTP://Example.com").unwrap(), "http://example.com/");
        assert_eq!(web_link("mailto:a@example.com?subject=\"x y\"").unwrap(), "mailto:a@example.com?subject=%22x%20y%22");
        for url in ["file:///C:/Windows/notepad.exe", "C:\\Windows\\notepad.exe", "\\\\server\\x", "ms-settings:", "javascript:alert(1)", "data:text/html,x", "notepad.exe", ""] {
            assert_eq!(web_link(url), None, "{url}");
        }
    }
}
