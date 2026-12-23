//! Google でのログインと、ドライブの中のアプリ専用の隠しフォルダ（appDataFolder）の読み書き。
//! ログインは、ブラウザーで開いて 127.0.0.1 で受け取る形（PKCE）。通信を待つので、窓とは別のところで呼ぶ。

use std::cell::Cell;
use std::fs::File;
use std::io::{self, ErrorKind, Read, Seek, SeekFrom, Write};
use std::net::{TcpListener, TcpStream};
use std::path::Path;
use std::sync::{LazyLock, Mutex};
use std::thread::sleep;
use std::time::{Duration, Instant};

use base64::Engine;
use base64::prelude::BASE64_URL_SAFE_NO_PAD;
use keyring::Entry;
use reqwest::Method;
use reqwest::blocking::{Client, RequestBuilder, Response};
use serde::de::DeserializeOwned;
use serde::{Deserialize, Serialize};
use serde_json::json;
use sha2::{Digest, Sha256};
use tauri::Url;
use uuid::Uuid;

/// Google Cloud に登録した、デスクトップ用のクライアント。組み立てるときに build.rs が取り込む。ファイルなしで作った版では空
const CLIENT: &str = include_str!(concat!(env!("OUT_DIR"), "/google-client.json"));
const SCOPE: &str = "https://www.googleapis.com/auth/drive.appdata";
const FIELDS: &str = "id,name,mimeType,size,modifiedTime,parents,md5Checksum";
const EPUB: &str = "application/epub+zip";
const FOLDER: &str = "application/vnd.google-apps.folder";
/// ログインの情報を、Windows の資格情報マネージャーにしまうときの名前
const KEEPER: &str = if cfg!(debug_assertions) { "Glowhoo Reader（開発中）" } else { "Glowhoo Reader" };
const SIGN_IN_LIMIT: Duration = Duration::from_secs(5 * 60);

/// どこでつまずいたか
#[derive(Debug, Clone, Copy, PartialEq)]
pub enum Kind {
    /// ドライブの返事（状態の番号）
    Status(u16),
    /// 通信が切れた
    Offline,
    /// パソコンの側のファイル
    Disk,
    Other,
}

/// うまくいかなかったわけ。text はそのまま画面に出す
#[derive(Debug, Clone, PartialEq, Serialize)]
pub struct Failure {
    /// ログインし直す必要がある
    pub expired: bool,
    pub text: String,
    #[serde(skip)]
    pub kind: Kind,
}

pub type Answer<T> = Result<T, Failure>;

impl Failure {
    pub fn new(text: impl Into<String>) -> Self {
        Self { expired: false, text: text.into(), kind: Kind::Other }
    }

    fn expired() -> Self {
        Self { expired: true, text: "Google ドライブの許可が切れました。もう一度つないでください".into(), kind: Kind::Status(401) }
    }

    /// パソコンの側で、ファイルを書けなかった・読めなかったとき
    pub fn disk(e: io::Error) -> Self {
        let text = match e.kind() {
            ErrorKind::StorageFull => "パソコンの空き容量が足りません".into(),
            _ => format!("保存に失敗しました（{e}）"),
        };
        Self { kind: Kind::Disk, ..Self::new(text) }
    }

    /// 少し待ってやり直せば通りそうか（通信の切れ・ドライブの混み合い）
    pub fn is_temporary(&self) -> bool {
        matches!(self.kind, Kind::Offline | Kind::Status(429 | 500..=599))
    }

    fn sign_in(why: impl std::fmt::Display) -> Self {
        Self::new(format!("Google ドライブとつなげませんでした（{why}）"))
    }

    /// 返事が失敗だったとき。文はスマホ版の DriveApi と同じ
    fn status(code: u16, body: &str) -> Self {
        let failure = match code {
            401 => Self::expired(),
            403 if body.contains("accessNotConfigured") => Self::new("Google Cloud で Drive API が有効になっていません"),
            403 if body.contains("ateLimitExceeded") => return Self { kind: Kind::Status(429), ..Self::new("Google ドライブが混み合っています") },
            403 if body.contains("storageQuotaExceeded") => Self::new("ドライブの空き容量が足りません"),
            403 if body.to_lowercase().contains("insufficient") => Self::expired(),
            403 => Self::new("Google ドライブに断られました（403）"),
            404 => Self::new("ドライブのファイルが見つかりません"),
            _ => Self::new(format!("Google ドライブとのやり取りに失敗しました（{code}）")),
        };
        Self { kind: Kind::Status(code), ..failure }
    }
}

#[derive(Deserialize)]
struct ClientFile {
    installed: Installed,
}

#[derive(Default, Deserialize)]
struct Installed {
    client_id: String,
    client_secret: String,
    auth_uri: String,
    token_uri: String,
}

#[derive(Deserialize)]
struct Tokens {
    access_token: String,
    expires_in: u64,
    refresh_token: Option<String>,
    #[serde(default)]
    scope: String,
}

/// 1時間ほどだけ使える鍵
struct Access {
    email: String,
    token: String,
    until: Instant,
}

impl Access {
    /// 期限の少し前に取り直す
    fn new(email: &str, tokens: &Tokens) -> Self {
        let until = Instant::now() + Duration::from_secs(tokens.expires_in.saturating_sub(120));
        Self { email: email.into(), token: tokens.access_token.clone(), until }
    }
}

/// 隠しフォルダの中の本かフォルダ
#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DriveFile {
    pub id: String,
    pub name: String,
    pub is_folder: bool,
    pub size: u64,
    pub modified_time: String,
    pub parent: String,
    pub md5: String,
}

/// Google から届く形
#[derive(Default, Deserialize)]
#[serde(rename_all = "camelCase", default)]
struct RawFile {
    id: String,
    name: String,
    mime_type: String,
    size: String,
    modified_time: String,
    parents: Vec<String>,
    md5_checksum: String,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
struct FileList {
    #[serde(default)]
    files: Vec<RawFile>,
    next_page_token: Option<String>,
}

/// アップロードの送り先からの返事
pub enum Sent {
    /// ここまで届いている（バイト数）
    Until(u64),
    Done(DriveFile),
}

impl RawFile {
    /// 本かフォルダなら受け取る（同期ファイルなどは除く）
    fn book_or_folder(self) -> Option<DriveFile> {
        let is_epub = self.mime_type == EPUB || self.name.to_lowercase().ends_with(".epub");
        (is_epub || self.mime_type == FOLDER).then(|| self.into())
    }
}

impl From<RawFile> for DriveFile {
    fn from(f: RawFile) -> Self {
        Self {
            is_folder: f.mime_type == FOLDER,
            size: f.size.parse().unwrap_or(0),
            parent: f.parents.into_iter().next().unwrap_or_default(),
            id: f.id,
            name: f.name,
            modified_time: f.modified_time,
            md5: f.md5_checksum,
        }
    }
}

/// 開発用の組み立てで使う、手元の偽の Google（環境変数 GH_GOOGLE）
fn fake() -> Option<String> {
    if cfg!(debug_assertions) { std::env::var("GH_GOOGLE").ok() } else { None }
}

pub struct Google {
    http: LazyLock<Client>,
    access: Mutex<Option<Access>>,
}

impl Default for Google {
    fn default() -> Self {
        let http = || Client::builder().connect_timeout(Duration::from_secs(15)).timeout(Duration::from_secs(120)).build().expect("http client");
        Self { http: LazyLock::new(http), access: Mutex::new(None) }
    }
}

impl Google {
    fn client() -> Answer<Installed> {
        if let Some(fake) = fake() {
            return Ok(Installed { client_id: "fake".into(), client_secret: "fake".into(), auth_uri: format!("{fake}/auth"), token_uri: format!("{fake}/token") });
        }
        // 試しに変えたデータが、普段使っている端末に届かないようにする
        if cfg!(debug_assertions) {
            return Err(Failure::sign_in("開発用の版では、本物の Google につなぎません"));
        }
        serde_json::from_str::<ClientFile>(CLIENT).map(|f| f.installed).map_err(|_| Failure::sign_in("クライアントのファイルなしで作った版です"))
    }

    fn url(path: &str) -> String {
        format!("{}{path}", fake().unwrap_or_else(|| "https://www.googleapis.com".into()))
    }

    /// ブラウザーでログインしてもらい、メールアドレスを返す。途中でやめたら None
    pub fn sign_in(&self, open: impl FnOnce(&str), cancelled: impl Fn() -> bool) -> Answer<Option<String>> {
        let client = Self::client()?;
        let listener = TcpListener::bind("127.0.0.1:0").and_then(|l| l.set_nonblocking(true).map(|()| l)).map_err(Failure::sign_in)?;
        let redirect = format!("http://127.0.0.1:{}", listener.local_addr().map_err(Failure::sign_in)?.port());
        let state = Uuid::new_v4().simple().to_string();
        let verifier = format!("{}{}", Uuid::new_v4().simple(), Uuid::new_v4().simple());
        let query = [
            ("client_id", client.client_id.as_str()),
            ("redirect_uri", &redirect),
            ("response_type", "code"),
            ("scope", SCOPE),
            ("state", &state),
            ("code_challenge", &challenge(&verifier)),
            ("code_challenge_method", "S256"),
            ("prompt", "select_account"),
        ];
        let url = Url::parse_with_params(&client.auth_uri, query).map_err(Failure::sign_in)?;
        match fake() {
            // 偽の Google なら、ブラウザーを開かずに済ませる
            Some(_) => {
                let http = self.http.clone();
                std::thread::spawn(move || http.get(url).send());
            }
            None => open(url.as_str()),
        }

        let deadline = Instant::now() + SIGN_IN_LIMIT;
        while Instant::now() < deadline && !cancelled() {
            let mut browser = match listener.accept() {
                Ok((browser, _)) => browser,
                Err(e) if e.kind() == ErrorKind::WouldBlock => {
                    sleep(Duration::from_millis(100));
                    continue;
                }
                Err(e) => return Err(Failure::sign_in(e)),
            };
            // アイコンの取得や、ほかのページからの呼び出しには答えない
            let Some(reply) = request_path(&mut browser).and_then(|path| reply_of(&path, &state)) else {
                let _ = answer(&mut browser, "404 Not Found", "");
                continue;
            };
            let Some(code) = reply else {
                let _ = answer(&mut browser, "200 OK", "Google ドライブとはつなぎませんでした。このタブは閉じてかまいません。");
                return Ok(None);
            };
            let result = self.exchange(&client, &code, &verifier, &redirect);
            let text = match result {
                Ok(_) => "Google ドライブとつなぎました。このタブを閉じて、Glowhoo Reader に戻ってください。",
                Err(_) => "Google ドライブとつなげませんでした。Glowhoo Reader に戻って、もう一度お試しください。",
            };
            let _ = answer(&mut browser, "200 OK", text);
            return result.map(Some);
        }
        Ok(None)
    }

    /// 受け取った印を鍵に替え、次に開いたときもつながるようにしまう
    fn exchange(&self, client: &Installed, code: &str, verifier: &str, redirect: &str) -> Answer<String> {
        let fields = [("grant_type", "authorization_code"), ("code", code), ("code_verifier", verifier), ("redirect_uri", redirect)];
        let tokens = self.tokens(client, &fields)?;
        if !tokens.scope.split(' ').any(|s| s == SCOPE) {
            return Err(Failure::sign_in("ドライブを使う許可にチェックが入っていません"));
        }
        #[derive(Deserialize)]
        #[serde(rename_all = "camelCase")]
        struct User {
            email_address: String,
        }
        #[derive(Deserialize)]
        struct About {
            user: User,
        }
        let about = self.http.get(Self::url("/drive/v3/about")).query(&[("fields", "user(emailAddress)")]).bearer_auth(&tokens.access_token);
        let email = json_of::<About>(&body_of(send(about)?)?)?.user.email_address;
        let refresh = tokens.refresh_token.as_deref().ok_or_else(|| Failure::sign_in("ログインを続ける鍵がもらえませんでした"))?;
        Entry::new(KEEPER, &email).and_then(|e| e.set_password(refresh)).map_err(Failure::sign_in)?;
        *self.access.lock().unwrap() = Some(Access::new(&email, &tokens));
        Ok(email)
    }

    fn tokens(&self, client: &Installed, fields: &[(&str, &str)]) -> Answer<Tokens> {
        let own = [("client_id", client.client_id.as_str()), ("client_secret", client.client_secret.as_str())];
        let form: Vec<_> = own.iter().chain(fields).collect();
        let response = self.http.post(&client.token_uri).form(&form).send().map_err(|_| offline())?;
        let status = response.status();
        let body = response.bytes().map_err(|_| offline())?;
        if status.is_success() {
            return json_of(&body);
        }
        // 理由の名前だけを使い、返事の中身は画面にも記録にも出さない
        #[derive(Deserialize)]
        struct Refused {
            error: String,
        }
        let why = serde_json::from_slice::<Refused>(&body).map_or_else(|_| status.as_u16().to_string(), |r| r.error);
        Err(if why == "invalid_grant" { Failure::expired() } else { Failure::sign_in(why) })
    }

    /// このパソコンから、ログインの情報を消す
    pub fn forget(&self, email: &str) -> Answer<()> {
        *self.access.lock().unwrap() = None;
        match Entry::new(KEEPER, email).and_then(|e| e.delete_credential()) {
            Ok(()) | Err(keyring::Error::NoEntry) => Ok(()),
            Err(e) => Err(Failure::new(format!("ログインの情報を消せませんでした（{e}）"))),
        }
    }

    fn token(&self, email: &str) -> Answer<String> {
        let mut access = self.access.lock().unwrap();
        if let Some(known) = access.as_ref().filter(|a| a.email == email && a.until > Instant::now()) {
            return Ok(known.token.clone());
        }
        let refresh = Entry::new(KEEPER, email).and_then(|e| e.get_password()).map_err(|e| match e {
            keyring::Error::NoEntry => Failure::expired(),
            e => Failure::new(format!("ログインの情報を読めませんでした（{e}）")),
        })?;
        let tokens = self.tokens(&Self::client()?, &[("grant_type", "refresh_token"), ("refresh_token", &refresh)])?;
        let fresh = Access::new(email, &tokens);
        let token = fresh.token.clone();
        *access = Some(fresh);
        Ok(token)
    }

    /// ドライブを呼ぶ。鍵が使えなくなっていたら、1度だけ新しい鍵で試し直す
    fn call(&self, email: &str, method: Method, path: &str, build: impl Fn(RequestBuilder) -> RequestBuilder) -> Answer<Vec<u8>> {
        body_of(self.fetch(email, method, path, build)?)
    }

    fn fetch(&self, email: &str, method: Method, path: &str, build: impl Fn(RequestBuilder) -> RequestBuilder) -> Answer<Response> {
        let attempt = || send(build(self.http.request(method.clone(), Self::url(path)).bearer_auth(self.token(email)?)));
        match attempt() {
            Err(e) if e.expired && self.access.lock().unwrap().take().is_some() => attempt(),
            result => result,
        }
    }

    /// 隠しフォルダの本とフォルダを、階層をまたいで全部返す
    pub fn files(&self, email: &str) -> Answer<Vec<DriveFile>> {
        let fields = format!("nextPageToken,files({FIELDS})");
        let (mut files, mut page) = (Vec::new(), None::<String>);
        loop {
            let data = self.call(email, Method::GET, "/drive/v3/files", |r| {
                let r = r.query(&[("spaces", "appDataFolder"), ("q", "trashed = false"), ("orderBy", "name"), ("pageSize", "1000"), ("fields", &fields)]);
                page.iter().fold(r, |r, page| r.query(&[("pageToken", page)]))
            })?;
            let list: FileList = json_of(&data)?;
            files.extend(list.files.into_iter().filter_map(RawFile::book_or_folder));
            page = list.next_page_token;
            if page.is_none() {
                return Ok(files);
            }
        }
    }

    // ---- 同期ファイル ----

    /// 隠しフォルダから、その名前のファイルを探す（いくつかあれば、最後に変わったもの）
    pub fn find_file(&self, email: &str, name: &str) -> Answer<Option<String>> {
        let q = format!("name = '{name}' and trashed = false");
        let data = self.call(email, Method::GET, "/drive/v3/files", |r| {
            r.query(&[("spaces", "appDataFolder"), ("q", &q), ("orderBy", "modifiedTime desc"), ("fields", "files(id)")])
        })?;
        Ok(json_of::<FileList>(&data)?.files.into_iter().next().map(|f| f.id))
    }

    pub fn read_text(&self, email: &str, id: &str) -> Answer<String> {
        let data = self.call(email, Method::GET, &file_path(id), |r| r.query(&[("alt", "media")]))?;
        String::from_utf8(data).map_err(|_| Failure::new("ドライブからの返事を読めませんでした"))
    }

    /// 新しいファイルを作って、その id を返す。中身のないファイルが残らないように、1回で送る
    pub fn create_file(&self, email: &str, name: &str, text: &str) -> Answer<String> {
        let edge = format!("glowhoo-{}", Uuid::new_v4().simple());
        let head = "Content-Type: application/json; charset=UTF-8";
        let meta = json!({ "name": name, "parents": ["appDataFolder"] });
        let body = format!("--{edge}\r\n{head}\r\n\r\n{meta}\r\n--{edge}\r\n{head}\r\n\r\n{text}\r\n--{edge}--\r\n");
        let data = self.call(email, Method::POST, "/upload/drive/v3/files", |r| {
            r.query(&[("uploadType", "multipart"), ("fields", "id")]).header("Content-Type", format!("multipart/related; boundary={edge}")).body(body.clone())
        })?;
        json_of::<RawFile>(&data).map(|f| f.id)
    }

    /// ファイルの中身を書き換える
    pub fn update_file(&self, email: &str, id: &str, text: &str) -> Answer<()> {
        let path = format!("/upload{}", file_path(id));
        self.call(email, Method::PATCH, &path, |r| {
            r.query(&[("uploadType", "media"), ("fields", "id")]).header("Content-Type", "application/json; charset=UTF-8").body(text.to_string())
        })
        .map(drop)
    }

    // ---- 整理 ----

    /// 隠しフォルダのいちばん上の、本当の id
    pub fn root(&self, email: &str) -> Answer<String> {
        let data = self.call(email, Method::GET, "/drive/v3/files/appDataFolder", |r| r.query(&[("fields", "id")]))?;
        json_of::<RawFile>(&data).map(|f| f.id)
    }

    /// ファイルの名前や置き場所を書き換えて、変わったあとのファイルを受け取る
    fn change(&self, email: &str, method: Method, path: &str, query: &[(&str, &str)], body: serde_json::Value) -> Answer<DriveFile> {
        let data = self.call(email, method, path, |r| r.query(&[("fields", FIELDS)]).query(query).json(&body))?;
        json_of::<RawFile>(&data).map(Into::into)
    }

    pub fn create_folder(&self, email: &str, name: &str, parent: &str) -> Answer<DriveFile> {
        self.change(email, Method::POST, "/drive/v3/files", &[], json!({ "name": name, "mimeType": FOLDER, "parents": [parent] }))
    }

    pub fn rename(&self, email: &str, id: &str, name: &str) -> Answer<DriveFile> {
        self.change(email, Method::PATCH, &file_path(id), &[], json!({ "name": name }))
    }

    pub fn move_to(&self, email: &str, id: &str, from: &str, to: &str) -> Answer<DriveFile> {
        self.change(email, Method::PATCH, &file_path(id), &[("addParents", to), ("removeParents", from)], json!({}))
    }

    /// すぐに消す（隠しフォルダにはごみ箱がない）。フォルダなら中身ごと消える。もうなければ何もしない
    pub fn delete(&self, email: &str, id: &str) -> Answer<()> {
        match self.fetch(email, Method::DELETE, &file_path(id), |r| r) {
            Err(e) if e.kind != Kind::Status(404) => Err(e),
            _ => Ok(()),
        }
    }

    // ---- 受け取る ----

    /// ファイル全体を to に保存する。progress には受け取ったバイト数を渡し、false が返ったらやめて Ok(false) を返す
    pub fn download(&self, email: &str, id: &str, to: &Path, mut progress: impl FnMut(u64) -> bool) -> Answer<bool> {
        retry(|| {
            let mut from = self.fetch(email, Method::GET, &file_path(id), |r| r.query(&[("alt", "media")]))?;
            let mut out = File::create(to).map_err(Failure::disk)?;
            let (mut buffer, mut done) = (vec![0; 64 * 1024], 0);
            loop {
                let n = from.read(&mut buffer).map_err(|_| offline())?;
                if n == 0 {
                    return Ok(true);
                }
                out.write_all(&buffer[..n]).map_err(Failure::disk)?;
                done += n as u64;
                if !progress(done) {
                    return Ok(false);
                }
            }
        })
    }

    /// ドライブに置いたままの本。読むところだけを受け取る
    pub fn remote<'a>(&'a self, email: &'a str, id: &str, size: u64, failed: &'a Cell<bool>) -> Remote<'a> {
        Remote { google: self, email, path: file_path(id), size, at: 0, start: 0, block: vec![], failed }
    }

    // ---- 途中から続けられるアップロード ----

    /// アップロードを始めて、送り先のアドレスを返す。1週間使え、途中からの続きにも使う
    pub fn start_upload(&self, email: &str, name: &str, parent: &str, size: u64) -> Answer<String> {
        let body = json!({ "name": name, "mimeType": EPUB, "parents": [parent] });
        let response = self.fetch(email, Method::POST, "/upload/drive/v3/files", |r| {
            r.query(&[("uploadType", "resumable"), ("fields", FIELDS)])
                .header("X-Upload-Content-Type", EPUB)
                .header("X-Upload-Content-Length", size)
                .json(&body)
        })?;
        let session = response.headers().get("Location").and_then(|v| v.to_str().ok());
        session.map(str::to_owned).ok_or_else(|| Failure::new("アップロードを始められませんでした"))
    }

    /// どこまで届いているかを聞く
    pub fn upload_status(&self, session: &str, size: u64) -> Answer<Sent> {
        self.put(session, format!("bytes */{size}"), vec![])
    }

    /// from バイト目からの一部を送る。最後の1つのほかは、256KB の倍数にする
    pub fn upload_part(&self, session: &str, data: Vec<u8>, from: u64, size: u64) -> Answer<Sent> {
        self.put(session, format!("bytes {from}-{}/{size}", from + data.len() as u64 - 1), data)
    }

    fn put(&self, session: &str, range: String, data: Vec<u8>) -> Answer<Sent> {
        let response = self.http.put(session).header("Content-Range", range).body(data).send().map_err(|_| offline())?;
        // 308 は「まだ途中」の返事
        if response.status().as_u16() != 308 {
            return json_of::<RawFile>(&body_of(check(response)?)?).map(|f| Sent::Done(f.into()));
        }
        // Range は「bytes=0-12345」。まだ何も届いていなければ付かない
        let last = response.headers().get("Range").and_then(|v| v.to_str().ok()?.rsplit('-').next()?.parse::<u64>().ok());
        Ok(Sent::Until(last.map_or(0, |n| n + 1)))
    }
}

/// ドライブの EPUB を、全部受け取らずに読む。ZIP の一覧は末尾にあるので、末尾はまとめて受け取り、
/// ほかは読むところから少しずつ、続けて読むときはだんだん多めに受け取る
pub struct Remote<'a> {
    google: &'a Google,
    email: &'a str,
    path: String,
    size: u64,
    at: u64,
    /// 今持っている部分と、その始まり
    start: u64,
    block: Vec<u8>,
    /// 通信がうまくいかなかったら true（本が読めないのと見分けるため）
    failed: &'a Cell<bool>,
}

const BLOCK: u64 = 64 * 1024;

impl Read for Remote<'_> {
    fn read(&mut self, out: &mut [u8]) -> io::Result<usize> {
        if self.at >= self.size || out.is_empty() {
            return Ok(0);
        }
        let end = self.start + self.block.len() as u64;
        if !(self.start..end).contains(&self.at) {
            let length = if self.at == end { (self.block.len() as u64 * 2).clamp(BLOCK, 16 * BLOCK) } else { BLOCK };
            let start = self.at.min(self.size.saturating_sub(BLOCK));
            let range = format!("bytes={start}-{}", (start + length).min(self.size) - 1);
            let get = || self.google.call(self.email, Method::GET, &self.path, |r| r.query(&[("alt", "media")]).header("Range", &range));
            self.block = retry(get).map_err(|e| {
                self.failed.set(true);
                io::Error::other(e.text)
            })?;
            self.start = start;
        }
        let have = self.block.get((self.at - self.start) as usize..).unwrap_or_default();
        let n = have.len().min(out.len());
        out[..n].copy_from_slice(&have[..n]);
        self.at += n as u64;
        Ok(n)
    }
}

impl Seek for Remote<'_> {
    fn seek(&mut self, to: SeekFrom) -> io::Result<u64> {
        let at = match to {
            SeekFrom::Start(n) => Some(n),
            SeekFrom::End(n) => self.size.checked_add_signed(n),
            SeekFrom::Current(n) => self.at.checked_add_signed(n),
        };
        self.at = at.ok_or(ErrorKind::InvalidInput)?;
        Ok(self.at)
    }
}

fn file_path(id: &str) -> String {
    format!("/drive/v3/files/{id}")
}

/// 通信の切れ・混み合いなら、少し待ってやり直す（4回まで）
pub fn retry<T>(f: impl FnMut() -> Answer<T>) -> Answer<T> {
    retry_after(2000, f)
}

fn retry_after<T>(wait: u64, mut f: impl FnMut() -> Answer<T>) -> Answer<T> {
    for n in 1..4 {
        match f() {
            Err(e) if e.is_temporary() => sleep(Duration::from_millis(wait * n * n)),
            result => return result,
        }
    }
    f()
}

fn challenge(verifier: &str) -> String {
    BASE64_URL_SAFE_NO_PAD.encode(Sha256::digest(verifier))
}

/// ブラウザーが開いたアドレスの、ホストより後ろ
fn request_path(browser: &mut TcpStream) -> Option<String> {
    browser.set_nonblocking(false).ok()?;
    browser.set_read_timeout(Some(Duration::from_secs(2))).ok()?;
    let (mut request, mut buffer) = (Vec::new(), [0; 2048]);
    while !request.windows(4).any(|end| end == b"\r\n\r\n") && request.len() < 32 * 1024 {
        match browser.read(&mut buffer) {
            Ok(0) | Err(_) => break,
            Ok(n) => request.extend_from_slice(&buffer[..n]),
        }
    }
    let request = String::from_utf8_lossy(&request);
    Some(request.strip_prefix("GET ")?.split(' ').next()?.to_owned())
}

/// ログインの結果のページなら、受け取った印。利用者が断ったら Some(None)。こちらが始めたものでなければ None
fn reply_of(path: &str, state: &str) -> Option<Option<String>> {
    let url = Url::parse("http://127.0.0.1").ok()?.join(path).ok()?;
    let find = |name: &str| url.query_pairs().find(|(key, _)| key == name).map(|(_, value)| value.into_owned());
    if find("state")? != state {
        return None;
    }
    match find("code") {
        Some(code) => Some(Some(code)),
        None => find("error").map(|_| None),
    }
}

fn answer(browser: &mut TcpStream, status: &str, text: &str) -> io::Result<()> {
    let body = format!(
        "<!doctype html><html lang=ja><meta charset=utf-8><meta name=viewport content=\"width=device-width\"><title>Glowhoo Reader</title>\
         <style>body{{display:grid;place-items:center;min-height:90vh;margin:24px;font:600 18px/1.9 'Yu Gothic UI',sans-serif;color:#ede6d6;background:#1b2438}}</style>\
         <p>{text}</p></html>"
    );
    write!(
        browser,
        "HTTP/1.1 {status}\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: {}\r\nCache-Control: no-store\r\n\
         Referrer-Policy: no-referrer\r\nConnection: close\r\n\r\n{body}",
        body.len()
    )
}

fn offline() -> Failure {
    Failure { kind: Kind::Offline, ..Failure::new("ネットワークにつながっていません") }
}

fn json_of<T: DeserializeOwned>(data: &[u8]) -> Answer<T> {
    serde_json::from_slice(data).map_err(|_| Failure::new("Google ドライブからの返事を読めませんでした"))
}

fn send(request: RequestBuilder) -> Answer<Response> {
    check(request.send().map_err(|_| offline())?)
}

fn check(response: Response) -> Answer<Response> {
    let status = response.status();
    if status.is_success() {
        return Ok(response);
    }
    Err(Failure::status(status.as_u16(), &String::from_utf8_lossy(&body_of(response)?)))
}

fn body_of(response: Response) -> Answer<Vec<u8>> {
    response.bytes().map(Into::into).map_err(|_| offline())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn 確かめの印は決まりどおりに作る() {
        // RFC 7636 の付録 B の例
        assert_eq!(challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"), "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
    }

    #[test]
    fn こちらが始めたログインの返事だけを受け取る() {
        assert_eq!(reply_of("/?state=s&code=4%2Fab&scope=x", "s"), Some(Some("4/ab".into())));
        assert_eq!(reply_of("/?error=access_denied&state=s", "s"), Some(None));
        for path in ["/?state=t&code=a", "/?code=a", "/?state=s", "/favicon.ico", "//evil/?code=a"] {
            assert_eq!(reply_of(path, "s"), None, "{path}");
        }
    }

    #[test]
    fn 一覧から本とフォルダだけを取り出す() {
        let list: FileList = serde_json::from_str(
            r#"{"files":[{"id":"1","name":"架空.EPUB","mimeType":"application/octet-stream","size":"1200","modifiedTime":"2026-12-01T00:00:00Z","parents":["f"],"md5Checksum":"m"},
            {"id":"f","name":"棚","mimeType":"application/vnd.google-apps.folder","parents":["root"]},{"id":"s","name":"glowhoo-sync.json","mimeType":"application/json","size":"9"}]}"#,
        )
        .unwrap();
        let files: Vec<_> = list.files.into_iter().filter_map(RawFile::book_or_folder).collect();
        assert_eq!(files.iter().map(|f| (f.id.as_str(), f.is_folder, f.size, f.parent.as_str())).collect::<Vec<_>>(), [("1", false, 1200, "f"), ("f", true, 0, "root")]);
    }

    #[test]
    fn 失敗のわけを見分ける() {
        assert!(Failure::status(401, "").expired);
        assert!(Failure::status(403, "insufficientPermissions").expired);
        assert_eq!(Failure::status(403, "userRateLimitExceeded").text, "Google ドライブが混み合っています");
        assert!(Failure::status(403, "userRateLimitExceeded").is_temporary() && Failure::status(503, "").is_temporary() && offline().is_temporary());
        assert!(!Failure::status(404, "").is_temporary() && !Failure::disk(ErrorKind::StorageFull.into()).is_temporary());
        assert_eq!(Failure::status(500, "x").text, "Google ドライブとのやり取りに失敗しました（500）");
    }

    #[test]
    fn 一時的な失敗だけをやり直す() {
        let mut tries = 0;
        let mut run = |kind, good_at| {
            tries = 0;
            let result = retry_after(0, || {
                tries += 1;
                if tries >= good_at { Ok(tries) } else { Err(Failure { kind, ..Failure::new("") }) }
            });
            (result.ok(), tries)
        };
        assert_eq!(run(Kind::Offline, 3), (Some(3), 3));
        assert_eq!(run(Kind::Status(500), 9), (None, 4));
        assert_eq!(run(Kind::Status(404), 9), (None, 1));
    }
}
