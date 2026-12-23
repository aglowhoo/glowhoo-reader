//! EPUB の書名・著者・表紙・縦書きかどうかなどを読む。スマホ版の `epub/EpubParser.kt` と同じ決まり。

use std::collections::HashMap;
use std::fmt;
use std::fs::File;
use std::io::{self, Read, Seek};
use std::path::Path;

use percent_encoding::percent_decode_str;
use quick_xml::escape::resolve_predefined_entity;
use quick_xml::events::{BytesStart, Event};
use quick_xml::{Reader, XmlVersion};

use crate::image_size;

#[derive(Debug)]
pub enum EpubError {
    /// ZIP や XML として読めない
    Broken,
    NoContainer,
    NoRootfile,
    NoOpf(String),
    NoText,
    Io(io::Error),
}

impl fmt::Display for EpubError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Broken => write!(f, "EPUBとして開けませんでした"),
            Self::NoContainer => write!(f, "EPUBの構成ファイル（container.xml）が見つかりません"),
            Self::NoRootfile => write!(f, "OPFファイルの場所が分かりません"),
            Self::NoOpf(path) => write!(f, "OPFファイル（{path}）が見つかりません"),
            Self::NoText => write!(f, "本文のファイルがありません"),
            Self::Io(e) => write!(f, "ファイルを開けません（{e}）"),
        }
    }
}

/// 中のファイルの名前から中身を読む関数
pub type ReadEntry<'a> = dyn FnMut(&str) -> Option<Vec<u8>> + 'a;

/// 開いた EPUB。ふつうはパソコンの中のファイル。ドライブの本を、必要な部分だけ受け取って読むときにも使う
pub struct EpubFile<R = File>(zip::ZipArchive<R>);

impl EpubFile {
    pub fn open(path: &Path) -> Result<Self, EpubError> {
        Self::new(File::open(path).map_err(EpubError::Io)?)
    }
}

impl<R: Read + Seek> EpubFile<R> {
    pub fn new(file: R) -> Result<Self, EpubError> {
        zip::ZipArchive::new(file).map(Self).map_err(|e| match e {
            zip::result::ZipError::Io(e) if e.kind() != io::ErrorKind::UnexpectedEof => EpubError::Io(e),
            _ => EpubError::Broken,
        })
    }

    /// 名前は、UTF-8 の印がない ZIP でも UTF-8 として探す（印を付けずに日本語の名前を入れた EPUB があるため）
    pub fn read(&mut self, name: &str) -> Option<Vec<u8>> {
        let mut data = vec![];
        self.0.get_by_raw_name(name.as_bytes()).ok()?.read_to_end(&mut data).ok()?;
        Some(data)
    }

    /// 挿絵の大きさ。ZIP の中のパスごとに。読めない絵は入れない
    pub fn image_sizes(&mut self, package: &Package) -> HashMap<String, (u32, u32)> {
        let images = package.manifest.iter().filter(|i| i.media_type.starts_with("image/") && !i.media_type.contains("svg"));
        images.filter_map(|i| Some((i.path.clone(), image_size::read(&mut self.0.get_by_raw_name(i.path.as_bytes()).ok()?)?))).collect()
    }
}

#[derive(Debug, PartialEq)]
pub struct Item {
    pub id: String,
    /// ZIP の中のパス（%XX は元の文字に戻してある）
    pub path: String,
    pub media_type: String,
    pub properties: Vec<String>,
}

/// OPF から読み取った本の中身。パスはすべて ZIP の中のパス
#[derive(Debug, Default)]
pub struct Package {
    pub title: String,
    /// 著者。イラストレーターなど、ほかの役割の人は入れない
    pub creators: Vec<String>,
    pub publisher: String,
    pub language: String,
    /// spine の page-progression-direction（"rtl" / "ltr" / ""）
    pub page_progression: String,
    pub manifest: Vec<Item>,
    /// 読む順に並べた本文（XHTML）
    pub spine: Vec<String>,
    pub nav: Option<String>,
    pub ncx: Option<String>,
    pub cover: Option<String>,
}

pub fn parse(read: &mut ReadEntry) -> Result<Package, EpubError> {
    let container = read("META-INF/container.xml").ok_or(EpubError::NoContainer)?;
    let opf_path = find_rootfile(&to_text(&container))?.ok_or(EpubError::NoRootfile)?;
    let opf = read(&opf_path).ok_or_else(|| EpubError::NoOpf(opf_path.clone()))?;
    let package = parse_opf(&to_text(&opf), folder(&opf_path))?;
    if package.spine.is_empty() { Err(EpubError::NoText) } else { Ok(package) }
}

/// 縦書きかどうか：spine に向きが書いてあればそれ、なければ CSS か初めの本文に vertical-rl があれば縦書き
pub fn is_vertical(package: &Package, read: &mut ReadEntry) -> bool {
    match package.page_progression.as_str() {
        "rtl" => return true,
        "ltr" => return false,
        _ => {}
    }
    let css = package.manifest.iter().filter(|i| i.media_type == "text/css").map(|i| &i.path);
    css.chain(package.spine.iter().take(2)).any(|path| {
        let data = read(path).unwrap_or_default();
        let head = &data[..data.len().min(256 * 1024)];
        head.windows(11).any(|w| w == b"vertical-rl")
    })
}

/// 表紙の絵のデータ。登録されているのが SVG なら、中に埋め込んだ絵を読む。絵として使えるものがなければ None
pub fn read_cover(package: &Package, read: &mut ReadEntry) -> Option<Vec<u8>> {
    let path = package.cover.as_deref()?;
    let mut data = read(path)?;
    if looks_like_xml(&data) {
        let href = svg_image_href(&to_text(&data))?;
        data = read(&resolve(folder(path), &href)).filter(|d| !looks_like_xml(d))?;
    }
    (!data.is_empty()).then_some(data)
}

fn find_rootfile(xml: &str) -> Result<Option<String>, EpubError> {
    let mut reader = Reader::from_str(xml);
    loop {
        match reader.read_event().map_err(|_| EpubError::Broken)? {
            Event::Start(e) | Event::Empty(e) if e.local_name().into_inner() == "rootfile" => {
                if let Some(path) = attribute(&e, "full-path").filter(|p| !p.trim().is_empty()) {
                    return Ok(Some(path));
                }
            }
            Event::Eof => return Ok(None),
            _ => {}
        }
    }
}

/// dc:creator の1人。roles は役割（aut：著者、ill：イラストレーター など）。書いていなければ空
struct Creator {
    id: Option<String>,
    name: String,
    roles: Vec<String>,
}

fn parse_opf(xml: &str, base: &str) -> Result<Package, EpubError> {
    let mut p = Package::default();
    let mut creators: Vec<Creator> = vec![];
    // EPUB 3 の役割：<meta refines="#creator01" property="role">aut</meta>（creator の id と役割）
    let mut refined: Vec<(String, String)> = vec![];
    let mut idrefs: Vec<String> = vec![];
    let (mut cover_id, mut toc_id) = (None, None);
    let mut in_metadata = false;

    let mut reader = Reader::from_str(xml);
    reader.config_mut().expand_empty_elements = true;
    loop {
        let e = match reader.read_event().map_err(|_| EpubError::Broken)? {
            Event::Start(e) => e,
            Event::End(e) => {
                in_metadata &= e.local_name().into_inner() != "metadata";
                continue;
            }
            Event::Eof => break,
            _ => continue,
        };
        match e.local_name().into_inner() {
            "metadata" => in_metadata = true,
            "title" if in_metadata && p.title.is_empty() => p.title = element_text(&mut reader)?,
            "publisher" if in_metadata && p.publisher.is_empty() => p.publisher = element_text(&mut reader)?,
            "language" if in_metadata && p.language.is_empty() => p.language = element_text(&mut reader)?,
            "creator" if in_metadata => {
                // EPUB 2 の役割：<dc:creator opf:role="aut">
                let role = e.attributes().flatten().find(|a| a.key.local_name().into_inner() == "role" && a.key.prefix().is_some());
                let roles = role.iter().filter_map(|a| a.normalized_value(XmlVersion::Implicit1_0).ok()).map(|r| role_id(&r)).collect();
                let name = element_text(&mut reader)?;
                if !name.is_empty() {
                    creators.push(Creator { id: attribute(&e, "id"), name, roles });
                }
            }
            "meta" if attribute(&e, "name").as_deref() == Some("cover") => cover_id = attribute(&e, "content"),
            "meta" if attribute(&e, "property").as_deref() == Some("role") => {
                let role = role_id(&element_text(&mut reader)?);
                if let Some(target) = attribute(&e, "refines") {
                    refined.push((target.trim_start_matches('#').into(), role));
                }
            }
            "item" => {
                if let (Some(id), Some(href)) = (attribute(&e, "id"), attribute(&e, "href")) {
                    let item = Item {
                        path: resolve(base, &href),
                        media_type: attribute(&e, "media-type").unwrap_or_default(),
                        properties: attribute(&e, "properties").unwrap_or_default().split_whitespace().map(String::from).collect(),
                        id,
                    };
                    match p.manifest.iter_mut().find(|i| i.id == item.id) {
                        Some(same) => *same = item,
                        None => p.manifest.push(item),
                    }
                }
            }
            "spine" => {
                p.page_progression = attribute(&e, "page-progression-direction").unwrap_or_default();
                toc_id = attribute(&e, "toc");
            }
            "itemref" => idrefs.extend(attribute(&e, "idref")),
            _ => {}
        }
    }

    for (id, role) in refined {
        creators.iter_mut().filter(|c| c.id.as_ref() == Some(&id)).for_each(|c| c.roles.push(role.clone()));
    }
    p.creators = authors(creators);

    let by_id: HashMap<&str, &Item> = p.manifest.iter().map(|i| (i.id.as_str(), i)).collect();
    let find = |f: &dyn Fn(&Item) -> bool| p.manifest.iter().find(|i| f(i)).map(|i| i.path.clone());
    let is_image = |i: &Item| i.media_type.starts_with("image/");
    let has_cover = |s: &str| s.to_ascii_lowercase().contains("cover");
    p.spine = idrefs.iter().filter_map(|id| by_id.get(id.as_str())).filter(|i| is_html(i)).map(|i| i.path.clone()).collect();
    p.nav = find(&|i| i.properties.iter().any(|x| x == "nav"));
    p.ncx = toc_id
        .and_then(|id| by_id.get(id.as_str()).map(|i| i.path.clone()))
        .or_else(|| find(&|i| i.media_type == "application/x-dtbncx+xml"));
    p.cover = find(&|i| i.properties.iter().any(|x| x == "cover-image"))
        .or_else(|| cover_id.and_then(|id| by_id.get(id.as_str()).filter(|i| is_image(i)).map(|i| i.path.clone())))
        .or_else(|| find(&|i| is_image(i) && (has_cover(&i.id) || has_cover(i.path.rsplit('/').next().unwrap_or_default()))));
    Ok(p)
}

fn role_id(s: &str) -> String {
    s.trim().to_lowercase()
}

/// 著者（aut）だけを残す。aut がいなければ役割のない人、それもいなければ最初の1人
fn authors(all: Vec<Creator>) -> Vec<String> {
    let pick = |f: &dyn Fn(&Creator) -> bool| all.iter().filter(|c| f(c)).map(|c| c.name.clone()).collect::<Vec<_>>();
    let aut = pick(&|c| c.roles.iter().any(|r| r == "aut"));
    let no_role = pick(&|c| c.roles.is_empty());
    if !aut.is_empty() {
        aut
    } else if !no_role.is_empty() {
        no_role
    } else {
        all.into_iter().take(1).map(|c| c.name).collect()
    }
}

fn is_html(item: &Item) -> bool {
    match item.media_type.as_str() {
        "application/xhtml+xml" | "text/html" => true,
        "" => item.path.rsplit_once('.').is_some_and(|(_, e)| ["xhtml", "html", "htm"].contains(&e.to_ascii_lowercase().as_str())),
        _ => false,
    }
}

/// 名前空間の付いていない属性の値
pub fn attribute(e: &BytesStart, name: &str) -> Option<String> {
    let a = e.attributes().flatten().find(|a| a.key.into_inner() == name)?;
    a.normalized_value(XmlVersion::Implicit1_0).ok().map(|v| v.into_owned())
}

/// 始まりのタグを読んだところから、その要素の終わりまでの文字
fn element_text(reader: &mut Reader<&[u8]>) -> Result<String, EpubError> {
    let mut out = String::new();
    let mut depth = 0;
    loop {
        match reader.read_event().map_err(|_| EpubError::Broken)? {
            Event::Text(t) => out += &t.xml10_content(),
            Event::CData(t) => out += &t.xml10_content(),
            Event::GeneralRef(r) => match r.resolve_char_ref() {
                Ok(Some(c)) => out.push(c),
                _ => out += resolve_predefined_entity(&r).unwrap_or_default(),
            },
            Event::Start(_) => depth += 1,
            Event::End(_) if depth == 0 => return Ok(out.trim().into()),
            Event::End(_) => depth -= 1,
            Event::Eof => return Err(EpubError::Broken),
            _ => {}
        }
    }
}

/// 中身が XML（SVG・XHTML）か。表紙として登録されているのが絵ではないときを見分ける
fn looks_like_xml(data: &[u8]) -> bool {
    let data = data.strip_prefix(b"\xEF\xBB\xBF").unwrap_or(data);
    data.iter().find(|b| !b.is_ascii_whitespace()) == Some(&b'<')
}

/// SVG の中の最初の image が指している絵。データを直接埋め込んだものは使わない
fn svg_image_href(svg: &str) -> Option<String> {
    let mut reader = Reader::from_str(svg);
    loop {
        match reader.read_event().ok()? {
            Event::Start(e) | Event::Empty(e) if e.local_name().into_inner().eq_ignore_ascii_case("image") => {
                let a = e.attributes().flatten().find(|a| a.key.local_name().into_inner() == "href")?;
                let href = a.normalized_value(XmlVersion::Implicit1_0).ok()?.into_owned();
                return Some(href).filter(|h| !h.is_empty() && !h.starts_with("data:"));
            }
            Event::Eof => return None,
            _ => {}
        }
    }
}

/// EPUB の XML は UTF-8 か UTF-16
pub fn to_text(data: &[u8]) -> String {
    let wide = |read: fn([u8; 2]) -> u16| {
        String::from_utf16_lossy(&data[2..].as_chunks::<2>().0.iter().map(|b| read(*b)).collect::<Vec<_>>())
    };
    match data {
        [0xFF, 0xFE, ..] => wide(u16::from_le_bytes),
        [0xFE, 0xFF, ..] => wide(u16::from_be_bytes),
        _ => String::from_utf8_lossy(data.strip_prefix(b"\xEF\xBB\xBF").unwrap_or(data)).into_owned(),
    }
}

pub fn folder(path: &str) -> &str {
    path.rsplit_once('/').map_or("", |(dir, _)| dir)
}

/// base のフォルダを基準に href をたどる（../ と %XX を元に戻す）
pub fn resolve(base: &str, href: &str) -> String {
    let href = percent_decode_str(href.split('#').next().unwrap_or_default()).decode_utf8_lossy();
    let mut parts: Vec<&str> = vec![];
    if !href.starts_with('/') {
        parts.extend(base.split('/').filter(|s| !s.is_empty()));
    }
    for segment in href.split('/') {
        match segment {
            "" | "." => {}
            ".." => {
                parts.pop();
            }
            s => parts.push(s),
        }
    }
    parts.join("/")
}
