//! AnixQ ID's staged HTTPS API. Account secrets never enter provider or Gist requests.
use crate::{library::Library, sync};
use anyhow::{Context, Result, bail, ensure};
use reqwest::blocking::{Client, Response};
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::collections::{HashSet, VecDeque};
use std::io::{BufRead, BufReader, ErrorKind, Read, Write};
use std::net::{TcpStream, ToSocketAddrs};
use std::path::{Path, PathBuf};
use std::sync::{
    Arc, Mutex,
    atomic::{AtomicBool, Ordering},
};
use std::time::{Duration, Instant};
use tungstenite::{Message, WebSocket, client_tls, stream::MaybeTlsStream};
use url::Url;

#[derive(Clone, Serialize, Deserialize)]
pub struct Identity {
    pub account_id: String,
    pub session_id: String,
    pub username: String,
    pub expires: i64,
    pub origin: String,
    session: String,
}
impl std::fmt::Debug for Identity {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("Identity")
            .field("account_id", &self.account_id)
            .field("username", &self.username)
            .finish_non_exhaustive()
    }
}
fn endpoint(raw: &str) -> Result<Url> {
    let url = Url::parse(raw).context("Неверный адрес AnixQ ID")?;
    ensure!(
        url.scheme() == "https"
            && url.username().is_empty()
            && url.password().is_none()
            && url.query().is_none()
            && url.fragment().is_none()
            && url.path() == "/"
            && url.host_str().is_some_and(|h| !h.ends_with(".invalid")),
        "Сервер AnixQ ID ещё не настроен"
    );
    Ok(url)
}
fn base() -> Result<Url> {
    endpoint(option_env!("ANIXQ_ID_BASE_URL").unwrap_or("https://31.77.157.42:8443"))
}
pub fn available() -> bool {
    base().is_ok()
}
fn hex_id(id: &str) -> bool {
    id.len() == 32 && id.bytes().all(|c| c.is_ascii_hexdigit())
}
fn token_valid(token: &str) -> bool {
    token.len() == 43
        && token
            .bytes()
            .all(|c| c.is_ascii_alphanumeric() || c == b'-' || c == b'_')
}
fn client() -> Result<Client> {
    Ok(Client::builder()
        .user_agent("AnixQ-Windows/ID")
        .timeout(Duration::from_secs(8))
        .https_only(true)
        .redirect(reqwest::redirect::Policy::none())
        .build()?)
}
fn checked(response: reqwest::Result<Response>) -> Result<Response> {
    let response = response.map_err(|_| {
        anyhow::anyhow!("Нет связи с сервером AnixQ ID. Локальная история сохранена.")
    })?;
    match response.status().as_u16() {
        200..=299 => Ok(response),
        401 => bail!("AnixQ ID: повторите вход (401)."),
        409 => bail!("AnixQ ID: имя занято или конфликт данных (409)."),
        429 => bail!("AnixQ ID: слишком много запросов. Повторите позже."),
        code => bail!("AnixQ ID: сервер не принял запрос (HTTP {code})."),
    }
}
fn value(response: Response) -> Result<Value> {
    ensure!(
        response
            .content_length()
            .is_none_or(|n| n <= 4 * 1024 * 1024),
        "Ответ AnixQ ID слишком велик"
    );
    let mut body = Vec::new();
    response.take(4 * 1024 * 1024 + 1).read_to_end(&mut body)?;
    ensure!(
        body.len() <= 4 * 1024 * 1024,
        "Ответ AnixQ ID слишком велик"
    );
    serde_json::from_slice(&body).context("Неверный ответ AnixQ ID")
}
impl Identity {
    fn from_response(data: &Value, origin: &Url) -> Result<Self> {
        let field = |key: &str| {
            data[key]
                .as_str()
                .map(str::to_owned)
                .context("Неполный ответ AnixQ ID")
        };
        let result = Self {
            account_id: field("account_id")?,
            session_id: field("session_id")?,
            username: field("username")?,
            expires: data["expires"].as_i64().context("Неверный срок сессии")?,
            session: field("session")?,
            origin: origin.origin().ascii_serialization(),
        };
        ensure!(
            hex_id(&result.account_id)
                && hex_id(&result.session_id)
                && token_valid(&result.session),
            "Неверные данные сессии AnixQ ID"
        );
        Ok(result)
    }
    pub fn path(&self, directory: &Path) -> Result<PathBuf> {
        ensure!(hex_id(&self.account_id), "Неверный ID аккаунта");
        Ok(directory.join(format!("library-id-{}.json", self.account_id)))
    }
    pub fn same_session(&self, other: &Self) -> bool {
        self.account_id == other.account_id
            && self.session_id == other.session_id
            && self.origin == other.origin
    }
    fn origin(&self) -> Result<Url> {
        let configured = base()?;
        ensure!(
            configured.origin().ascii_serialization() == self.origin && token_valid(&self.session),
            "Адрес AnixQ ID изменился: войдите заново."
        );
        Ok(configured)
    }
    fn req(
        &self,
        c: &Client,
        method: reqwest::Method,
        path: &str,
    ) -> Result<reqwest::blocking::RequestBuilder> {
        Ok(c.request(method, self.origin()?.join(path)?)
            .bearer_auth(&self.session)
            .header("Accept", "application/json"))
    }
    pub fn sign_in(
        username: &str,
        password: &str,
        register: bool,
        recover: Option<&str>,
    ) -> Result<(Self, Option<String>)> {
        let origin = base()?;
        let c = client()?;
        let path = if recover.is_some() {
            "/v1/recover"
        } else if register {
            "/v1/register"
        } else {
            "/v1/login"
        };
        let mut body = json!({"username":username,"password":password,"device":"AnixQ Windows"});
        if let Some(code) = recover {
            body["recovery_code"] = json!(code);
        }
        let data = value(checked(c.post(origin.join(path)?).json(&body).send())?)?;
        let id = Self::from_response(&data, &origin)?;
        let recovery = data["recovery_code"].as_str().map(str::to_owned);
        Ok((id, recovery))
    }
    pub fn logout(&self) -> Result<()> {
        let c = client()?;
        let response = self
            .req(&c, reqwest::Method::POST, "/v1/logout")?
            .json(&json!({}))
            .send()
            .map_err(|_| {
                anyhow::anyhow!("Нет связи с AnixQ ID. Повторите выход, когда появится сеть.")
            })?;
        if response.status().as_u16() != 401 {
            checked(Ok(response))?;
        }
        Ok(())
    }
    pub fn sessions(&self) -> Result<Value> {
        let c = client()?;
        value(checked(
            self.req(&c, reqwest::Method::GET, "/v1/sessions")?.send(),
        )?)
    }
    pub fn revoke(&self, session: &str) -> Result<()> {
        ensure!(
            hex_id(session) && session != self.session_id,
            "Для текущего устройства используйте выход."
        );
        let c = client()?;
        checked(
            self.req(
                &c,
                reqwest::Method::DELETE,
                &format!("/v1/sessions/{session}"),
            )?
            .send(),
        )?;
        Ok(())
    }
    pub fn providers(&self) -> Result<Value> {
        let c = client()?;
        value(checked(
            self.req(&c, reqwest::Method::GET, "/v1/providers")?.send(),
        )?)
    }
    pub fn pair_inspect(&self, code: &str) -> Result<Value> {
        let c = client()?;
        value(checked(
            self.req(&c, reqwest::Method::POST, "/v1/pair/inspect")?
                .json(&json!({"user_code":code}))
                .send(),
        )?)
    }
    pub fn pair_confirm(&self, code: &str) -> Result<()> {
        let c = client()?;
        checked(
            self.req(&c, reqwest::Method::POST, "/v1/pair/confirm")?
                .json(&json!({"user_code":code}))
                .send(),
        )?;
        Ok(())
    }
    pub fn exchange(&self, library: &Library, legacy: Option<&Value>) -> Result<Value> {
        let c = client()?;
        let local = sync::export(library);
        let local = legacy
            .map(|other| sync::merge(other, &local))
            .unwrap_or(local);
        for _ in 0..4 {
            let reply = value(checked(
                self.req(&c, reqwest::Method::GET, "/v1/library")?.send(),
            )?)?;
            let rev = reply["revision"]
                .as_i64()
                .filter(|r| *r >= 0)
                .context("Неверная ревизия AnixQ ID")?;
            let remote = &reply["document"];
            ensure!(remote["v"] == 1, "Неизвестный формат AnixQ ID");
            let document = approved_document(&sync::merge(remote, &local));
            if document == approved_document(remote) {
                return Ok(document);
            }
            let response = self
                .req(&c, reqwest::Method::PUT, "/v1/library")?
                .json(&json!({"revision":rev,"document":document}))
                .send()
                .map_err(|_| {
                    anyhow::anyhow!(
                        "Не удалось сохранить облачную библиотеку. Локальная история сохранена."
                    )
                })?;
            if response.status().as_u16() == 409 {
                continue;
            }
            let saved = value(checked(Ok(response))?)?;
            ensure!(
                saved["revision"] == rev + 1 && saved["document"]["v"] == 1,
                "AnixQ ID не подтвердил запись"
            );
            return Ok(saved["document"].clone());
        }
        bail!("Библиотека изменилась на другом устройстве. Повторите синхронизацию.")
    }
}
// Preserve the shared v1 wire schema, not old public-MQTT keys, cookies or bearer tokens.
fn scrub_legacy(value: &Value) -> Value {
    match value {
        Value::Object(fields) => Value::Object(
            fields
                .iter()
                .filter(|(k, _)| {
                    !matches!(
                        k.to_ascii_lowercase().as_str(),
                        "token"
                            | "refresh"
                            | "password"
                            | "cookie"
                            | "cookies"
                            | "csrf"
                            | "authorization"
                            | "secret"
                            | "key"
                    )
                })
                .map(|(k, v)| (k.clone(), scrub_legacy(v)))
                .collect(),
        ),
        Value::Array(values) => Value::Array(values.iter().map(scrub_legacy).collect()),
        v => v.clone(),
    }
}
fn approved_document(source: &Value) -> Value {
    let mut doc = json!({"v":1});
    for key in [
        "titles",
        "progress",
        "watched",
        "bookmarks",
        "hidden",
        "prefs",
    ] {
        doc[key] = source[key]
            .as_object()
            .map(|_| scrub_legacy(&source[key]))
            .unwrap_or_else(|| json!({}));
    }
    doc
}
fn desktop_command(message: &Value) -> Option<String> {
    let cmd = message["cmd"].as_str()?;
    let logical = match cmd {
        "seekTo" => format!(
            "seek:{}",
            message["to"]
                .as_f64()
                .filter(|n| n.is_finite() && *n >= 0.0 && *n <= 86400.0)?
                .round() as u32
        ),
        "seek" => {
            if message["by"].as_f64()? < 0.0 {
                "back".into()
            } else {
                "forward".into()
            }
        }
        "prev" => "previous".into(),
        "volume" => {
            if message["dir"].as_i64()? < 0 {
                "quieter".into()
            } else {
                "louder".into()
            }
        }
        cmd => cmd.to_owned(),
    };
    crate::remote::valid_command(&logical).then_some(logical)
}
fn socket_connect(identity: &Identity) -> Result<WebSocket<MaybeTlsStream<TcpStream>>> {
    let mut url = identity.origin()?.join("/v1/live")?;
    url.set_scheme("wss")
        .map_err(|_| anyhow::anyhow!("Неверная схема AnixQ ID"))?;
    let host = url.host_str().context("Нет адреса AnixQ ID")?.to_string();
    let port = url.port_or_known_default().context("Нет порта AnixQ ID")?;
    let proxy = std::env::var("HTTPS_PROXY")
        .or_else(|_| std::env::var("https_proxy"))
        .ok()
        .and_then(|s| Url::parse(&s).ok())
        .filter(|u| u.scheme() == "http" && u.username().is_empty() && u.password().is_none());
    let address = proxy
        .as_ref()
        .and_then(|u| Some((u.host_str()?, u.port_or_known_default()?)))
        .unwrap_or((&host, port));
    let mut connected = None;
    for addr in address.to_socket_addrs()? {
        if let Ok(stream) = TcpStream::connect_timeout(&addr, Duration::from_secs(4)) {
            connected = Some(stream);
            break;
        }
    }
    let mut stream = connected.context("Нет связи с AnixQ ID")?;
    stream.set_read_timeout(Some(Duration::from_secs(6)))?;
    stream.set_write_timeout(Some(Duration::from_secs(6)))?;
    if proxy.is_some() {
        let authority = format!("{host}:{port}");
        write!(
            stream,
            "CONNECT {authority} HTTP/1.1\r\nHost: {authority}\r\n\r\n"
        )?;
        let mut reader = BufReader::new(&mut stream);
        let mut line = String::new();
        reader.read_line(&mut line)?;
        ensure!(
            line.split_whitespace().nth(1) == Some("200"),
            "Прокси отклонил AnixQ ID"
        );
        for _ in 0..40 {
            line.clear();
            if reader.read_line(&mut line)? == 0 || line == "\r\n" {
                break;
            }
        }
    }
    let (mut socket, _) = client_tls(url.as_str(), stream)?;
    match socket.get_mut() {
        MaybeTlsStream::Plain(s) => s.set_read_timeout(Some(Duration::from_millis(250)))?,
        MaybeTlsStream::NativeTls(s) => s
            .get_mut()
            .set_read_timeout(Some(Duration::from_millis(250)))?,
        _ => {}
    }
    Ok(socket)
}
pub struct Live {
    stop: Arc<AtomicBool>,
    enabled: Arc<AtomicBool>,
    online: Arc<AtomicBool>,
    state: Arc<Mutex<Value>>,
}
impl Live {
    pub fn start(identity: Identity, event: impl Fn(Value) + Send + 'static) -> Self {
        let result = Self {
            stop: Arc::new(AtomicBool::new(false)),
            enabled: Arc::new(AtomicBool::new(false)),
            online: Arc::new(AtomicBool::new(false)),
            state: Arc::new(Mutex::new(json!({"active":false,"ready":false}))),
        };
        let (stop, enabled, online, state) = (
            result.stop.clone(),
            result.enabled.clone(),
            result.online.clone(),
            result.state.clone(),
        );
        std::thread::spawn(move || {
            let mut seen = HashSet::new();
            let mut ordered = VecDeque::<String>::new();
            while !stop.load(Ordering::Acquire) {
                let _ = (|| -> Result<()> {
                    let mut ws = socket_connect(&identity)?;
                    ws.send(Message::Text(json!({"type":"auth","session":identity.session,"device":"AnixQ Windows","role":"desktop"}).to_string().into()))?;
                    let began = Instant::now();
                    let mut last = Instant::now();
                    let mut ready = false;
                    let mut sent = Value::Null;
                    while !stop.load(Ordering::Acquire) {
                        if !ready && began.elapsed() > Duration::from_secs(10) {
                            break;
                        }
                        if ready {
                            let next = if enabled.load(Ordering::Acquire) {
                                state.lock().unwrap().clone()
                            } else {
                                json!({"active":false,"ready":false})
                            };
                            if next != sent && last.elapsed() >= Duration::from_millis(400)
                                || last.elapsed() >= Duration::from_secs(3)
                            {
                                ws.send(Message::Text(json!({"type":"remote-state","state":{"kind":"state","playback":next}}).to_string().into()))?;
                                sent = next;
                                last = Instant::now();
                            }
                        }
                        match ws.read() {
                            Ok(Message::Text(text)) if text.len() <= 64 * 1024 => {
                                let Ok(packet) = serde_json::from_str::<Value>(&text) else {
                                    continue;
                                };
                                match packet["type"].as_str() {
                                    Some("ready")
                                        if packet["session_id"] == identity.session_id
                                            && packet["account_id"] == identity.account_id =>
                                    {
                                        ready = true;
                                        online.store(true, Ordering::Release);
                                        event(json!({"event":"idLive","ready":true}));
                                    }
                                    Some("library") if ready => event(
                                        json!({"event":"idLive","revision":packet["revision"]}),
                                    ),
                                    Some("remote-command")
                                        if ready && enabled.load(Ordering::Acquire) =>
                                    {
                                        let command = &packet["command"];
                                        let Some(id) = command["id"]
                                            .as_str()
                                            .filter(|i| !i.is_empty() && i.len() <= 64)
                                        else {
                                            continue;
                                        };
                                        let Some(cmd) = desktop_command(command) else {
                                            continue;
                                        };
                                        if !seen.insert(id.to_owned()) {
                                            continue;
                                        };
                                        ordered.push_back(id.to_owned());
                                        while ordered.len() > 512 {
                                            if let Some(old) = ordered.pop_front() {
                                                seen.remove(&old);
                                            }
                                        }
                                        if !stop.load(Ordering::Acquire)
                                            && enabled.load(Ordering::Acquire)
                                        {
                                            event(json!({"event":"remote","command":cmd}));
                                        }
                                    }
                                    _ => {}
                                }
                            }
                            Ok(Message::Close(_)) => break,
                            Err(tungstenite::Error::Io(e))
                                if matches!(
                                    e.kind(),
                                    ErrorKind::TimedOut | ErrorKind::WouldBlock
                                ) => {}
                            Err(e) => return Err(e.into()),
                            _ => {}
                        }
                    }
                    let _ = ws.close(None);
                    Ok(())
                })();
                if online.swap(false, Ordering::AcqRel) {
                    event(json!({"event":"idLive","ready":false}));
                }
                for _ in 0..15 {
                    if stop.load(Ordering::Acquire) {
                        break;
                    }
                    std::thread::sleep(Duration::from_millis(200));
                }
            }
        });
        result
    }
    pub fn online(&self) -> bool {
        self.online.load(Ordering::Acquire)
    }
    pub fn remote(&self, enabled: bool) {
        self.enabled.store(enabled, Ordering::Release);
        if !enabled {
            *self.state.lock().unwrap() = json!({"active":false,"ready":false});
        }
    }
    pub fn update(&self, value: Value) {
        *self.state.lock().unwrap() = value;
    }
}
impl Drop for Live {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::Release);
        self.enabled.store(false, Ordering::Release);
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn endpoint_validation() {
        assert!(endpoint("https://example.org:8443").is_ok());
        for banned in [
            "http://example.org",
            "https://name:pass@example.org",
            "https://example.org/a",
            "https://anixq-id.invalid",
            "https://example.org?x=2",
        ] {
            assert!(endpoint(banned).is_err());
        }
    }
    #[test]
    fn fields_and_commands() {
        let doc = approved_document(
            &json!({"v":1,"titles":{},"prefs":{"token":"never","nested":[{"password":"never"}]},"remote":{"key":"never"},"token":"never"}),
        );
        assert!(
            doc.get("remote").is_none()
                && doc.get("token").is_none()
                && doc["prefs"].get("token").is_none()
                && doc["prefs"]["nested"][0].get("password").is_none()
        );
        assert_eq!(
            desktop_command(&json!({"cmd":"seekTo","to":123.6})),
            Some("seek:124".into())
        );
        assert_eq!(
            desktop_command(&json!({"cmd":"volume","dir":-1})),
            Some("quieter".into())
        );
        assert_eq!(
            desktop_command(&json!({"cmd":"open","url":"https://bad"})),
            None
        );
    }
}
