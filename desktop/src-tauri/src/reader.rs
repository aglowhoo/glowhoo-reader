//! 読書画面と表紙を、`gh` という独自のアドレス（http://gh.localhost/）で渡す。
//!   /app/…        reader.html と reader.js（スマホ版と同じもの）、アプリとのやりとりの橋 bridge.js
//!   /fonts/asset/… 同梱フォント
//!   /fonts/user/… ユーザーが読み込んだフォント
//!   /book/<印>/…  開いている EPUB の中のファイル（ZIP から直接返す。スマホ版の BookServer と同じ役目）
//!   /cover/<本の id> 本棚の表紙

use std::collections::HashMap;
use std::path::Path;
use std::sync::Mutex;

use tauri::http;

use crate::epub::{self, EpubFile, Package};
use crate::{fonts, import};

const READER_JS: &[u8] = include_bytes!("../../../app/src/main/assets/reader/reader.js");
const READER_HTML: &str = include_str!("../../../app/src/main/assets/reader/reader.html");
const MINCHO: &[u8] = include_bytes!("../../../app/src/main/assets/fonts/ShipporiMincho-Regular.ttf");
const GOTHIC: &[u8] = include_bytes!("../../../app/src/main/assets/fonts/ZenKakuGothicNew-Regular.ttf");
const BRIDGE: &[u8] = include_bytes!("bridge.js");

/// 読書画面が読み込んでよいもの。本の中身がほかのサイトとやりとりしたり、処理を動かしたりしないようにする
const POLICY: &str = "default-src 'none'; script-src http://gh.localhost/app/; style-src http://gh.localhost 'unsafe-inline'; \
    img-src http://gh.localhost data:; font-src http://gh.localhost data:; connect-src http://gh.localhost; base-uri 'none'; form-action 'none'";

/// 開いている本
#[derive(Default)]
pub struct OpenBook(Mutex<Option<(String, EpubFile)>>);

impl OpenBook {
    /// EPUB を開く。返すのは、中のファイルのアドレスに使う印と、本の中身と、挿絵の大きさ
    pub fn open(&self, path: &Path) -> Result<(String, Package, HashMap<String, (u32, u32)>), String> {
        let meta = path.metadata().map_err(|e| e.to_string())?;
        let mut zip = EpubFile::open(path).map_err(|e| e.to_string())?;
        let package = epub::parse(&mut |name| zip.read(name)).map_err(|e| e.to_string())?;
        let sizes = zip.image_sizes(&package);
        // 本を入れ替えたときにアドレスが変わるよう、大きさと更新日時も混ぜる（スマホ版と同じ考え）
        let modified = meta.modified().ok().and_then(|t| t.duration_since(std::time::UNIX_EPOCH).ok()).map_or(0, |d| d.as_secs());
        let token = format!("{:x}", fnv(&format!("{}:{}:{modified}", path.display(), meta.len())));
        *self.0.lock().unwrap() = Some((token.clone(), zip));
        Ok((token, package, sizes))
    }

    pub fn close(&self) {
        *self.0.lock().unwrap() = None;
    }

    fn read(&self, token: &str, entry: &str) -> Option<Vec<u8>> {
        let mut guard = self.0.lock().unwrap();
        let (_, zip) = guard.as_mut().filter(|(t, _)| t == token)?;
        zip.read(entry)
    }
}

fn fnv(s: &str) -> u64 {
    s.bytes().fold(0xcbf29ce484222325, |h, b| (h ^ b as u64).wrapping_mul(0x100000001b3))
}

pub fn serve(root: &Path, open: &OpenBook, request: &http::Request<Vec<u8>>) -> http::Response<Vec<u8>> {
    let path = percent_decode(request.uri().path());
    let body: Option<Vec<u8>> = match path.as_str() {
        "/app/reader.html" => Some(READER_HTML.replacen("<script src=\"reader.js\">", r#"<script src="bridge.js"></script><script src="reader.js">"#, 1).into_bytes()),
        "/app/reader.js" => Some(READER_JS.to_vec()),
        "/app/bridge.js" => Some(BRIDGE.to_vec()),
        "/fonts/asset/ShipporiMincho-Regular.ttf" => Some(MINCHO.to_vec()),
        "/fonts/asset/ZenKakuGothicNew-Regular.ttf" => Some(GOTHIC.to_vec()),
        p if p.starts_with("/fonts/user/") => fonts::read(root, &p["/fonts/user/".len()..]),
        p => match (p.strip_prefix("/cover/"), p.strip_prefix("/book/").and_then(|rest| rest.split_once('/'))) {
            (Some(id), _) if import::is_safe_id(id) => std::fs::read(import::cover_file(root, id)).ok(),
            (_, Some((token, entry))) => open.read(token, entry),
            _ => None,
        },
    };
    let found = body.is_some();
    let mut response = http::Response::new(body.unwrap_or_default());
    if !found {
        *response.status_mut() = http::StatusCode::NOT_FOUND;
    }
    let headers = response.headers_mut();
    headers.insert(http::header::CONTENT_TYPE, http::HeaderValue::from_static(mime_type(&path)));
    headers.insert(http::header::ACCESS_CONTROL_ALLOW_ORIGIN, http::HeaderValue::from_static("*"));
    headers.insert(http::header::CACHE_CONTROL, http::HeaderValue::from_static(if path.starts_with("/app/") { "no-cache" } else { "max-age=3600" }));
    if path == "/app/reader.html" {
        headers.insert(http::header::CONTENT_SECURITY_POLICY, http::HeaderValue::from_static(POLICY));
    }
    response
}

fn mime_type(path: &str) -> &'static str {
    let ext = path.rsplit_once('.').map(|(_, e)| e.to_ascii_lowercase()).unwrap_or_default();
    match ext.as_str() {
        "xhtml" | "xht" => "application/xhtml+xml; charset=utf-8",
        "html" | "htm" => "text/html; charset=utf-8",
        "css" => "text/css; charset=utf-8",
        "js" => "text/javascript; charset=utf-8",
        "jpg" | "jpeg" => "image/jpeg",
        "png" => "image/png",
        "gif" => "image/gif",
        "webp" => "image/webp",
        "svg" => "image/svg+xml",
        "ttf" => "font/ttf",
        "otf" => "font/otf",
        "ttc" => "font/collection",
        "woff" => "font/woff",
        "woff2" => "font/woff2",
        "ncx" | "xml" | "opf" => "application/xml; charset=utf-8",
        _ => "application/octet-stream",
    }
}

/// アドレスの %XX を元の文字に戻す（ZIP の中のファイル名は、日本語などがそのまま入っている）
fn percent_decode(s: &str) -> String {
    let b = s.as_bytes();
    let mut out = Vec::with_capacity(b.len());
    let mut i = 0;
    while i < b.len() {
        if b[i] == b'%' && i + 2 < b.len() {
            if let Ok(v) = u8::from_str_radix(&s[i + 1..i + 3], 16) {
                out.push(v);
                i += 3;
                continue;
            }
        }
        out.push(b[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}
