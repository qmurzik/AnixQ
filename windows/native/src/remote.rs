use crate::pairing::{
    connect_packet, connect_with_read_timeout, decode_packets, mqtt_string, open, publish_packet,
    seal, split_publish, write_packet,
};
use anyhow::{Context, Result, bail, ensure};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use serde_json::{Value, json};
use std::collections::HashSet;
use std::io::ErrorKind;
use std::net::{Ipv4Addr, SocketAddrV4};
use std::sync::{
    Arc, Mutex,
    atomic::{AtomicBool, Ordering},
};
use std::time::{Duration, Instant};
use tiny_http::{Header, Method, Response, Server};
use tungstenite::Message;

pub struct Remote {
    pub url: String,
    stop: Arc<AtomicBool>,
    online: Arc<AtomicBool>,
    playback: Arc<Mutex<Value>>,
}
impl Remote {
    pub fn internet(command: impl Fn(&str) + Send + 'static) -> Result<Self> {
        let channel = random_channel()?;
        let mut key = [0; 32];
        getrandom::fill(&mut key).map_err(|error| anyhow::anyhow!("{error}"))?;
        let url = format!(
            "https://qmurzik.github.io/AnixQ/remote/#c={channel}&k={}",
            URL_SAFE_NO_PAD.encode(key)
        );
        let remote = Self::new(url, false);
        let (stop, online, playback) = (
            remote.stop.clone(),
            remote.online.clone(),
            remote.playback.clone(),
        );
        std::thread::spawn(move || {
            let until = Instant::now() + Duration::from_secs(8 * 60 * 60);
            while !stop.load(Ordering::Acquire) && Instant::now() < until {
                let _ = relay_session(&channel, &key, &playback, &online, &stop, until, &command);
                online.store(false, Ordering::Release);
                for _ in 0..5 {
                    if stop.load(Ordering::Acquire) || Instant::now() >= until {
                        break;
                    }
                    std::thread::sleep(Duration::from_millis(200));
                }
            }
            stop.store(true, Ordering::Release);
        });
        Ok(remote)
    }

    fn new(url: String, online: bool) -> Self {
        Self {
            url,
            stop: Arc::new(AtomicBool::new(false)),
            online: Arc::new(AtomicBool::new(online)),
            playback: Arc::new(Mutex::new(json!({"active":false}))),
        }
    }

    pub fn online(&self) -> bool {
        self.online.load(Ordering::Acquire)
    }

    pub fn start(ip: Ipv4Addr, command: impl Fn(&str) + Send + 'static) -> Result<Self> {
        ensure!(
            ip.is_private() || ip.is_link_local(),
            "Выберите локальный IPv4-адрес"
        );
        Self::bind(ip, command)
    }

    fn bind(ip: Ipv4Addr, command: impl Fn(&str) + Send + 'static) -> Result<Self> {
        let server = Server::http(SocketAddrV4::new(ip, 0))
            .map_err(|error| anyhow::anyhow!("{error}"))
            .context("Не удалось открыть пульт в локальной сети")?;
        let port = server
            .server_addr()
            .to_ip()
            .context("Нет адреса пульта")?
            .port();
        let mut bytes = [0; 24];
        getrandom::fill(&mut bytes).map_err(|error| anyhow::anyhow!("{error}"))?;
        let token = bytes
            .iter()
            .map(|byte| format!("{byte:02x}"))
            .collect::<String>();
        let prefix = format!("/{token}/");
        let origin = format!("http://{ip}:{port}");
        let url = format!("{origin}{prefix}");
        let remote = Self::new(url, true);
        let running = remote.stop.clone();
        let shared = remote.playback.clone();
        std::thread::spawn(move || {
            let until = Instant::now() + Duration::from_secs(8 * 60 * 60);
            while !running.load(Ordering::Acquire) && Instant::now() < until {
                let request = match server.recv_timeout(Duration::from_millis(200)) {
                    Ok(Some(request)) => request,
                    Ok(None) => continue,
                    Err(_) => break,
                };
                if running.load(Ordering::Acquire) {
                    break;
                }
                let path = request.url().strip_prefix(&prefix);
                let is_same_origin = request
                    .headers()
                    .iter()
                    .any(|header| header.field.equiv("Origin") && header.value.as_str() == origin);
                let (status, mime, body) = match (request.method(), path) {
                    (&Method::Get, Some("")) => (
                        200,
                        "text/html; charset=utf-8",
                        include_str!("../../../site/remote/index.html").into(),
                    ),
                    (&Method::Get, Some("state")) => {
                        (200, "application/json", shared.lock().unwrap().to_string())
                    }
                    (&Method::Post, Some(path)) if is_same_origin => {
                        match path
                            .strip_prefix("command/")
                            .filter(|cmd| valid_command(cmd))
                        {
                            Some(cmd) => {
                                command(cmd);
                                (204, "text/plain", String::new())
                            }
                            None => (404, "text/plain", String::new()),
                        }
                    }
                    _ => (404, "text/plain", String::new()),
                };
                let response = Response::from_string(body).with_status_code(status)
                    .with_header(Header::from_bytes("Content-Type", mime).unwrap())
                    .with_header(Header::from_bytes("Cache-Control", "no-store").unwrap())
                    .with_header(Header::from_bytes("Referrer-Policy", "no-referrer").unwrap())
                    .with_header(Header::from_bytes("X-Content-Type-Options", "nosniff").unwrap())
                    .with_header(Header::from_bytes("Content-Security-Policy", "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'").unwrap());
                let _ = request.respond(response);
            }
            running.store(true, Ordering::Release);
        });
        Ok(remote)
    }

    pub fn update(&self, value: Value) -> bool {
        if self.stop.load(Ordering::Acquire) {
            return false;
        }
        *self.playback.lock().unwrap() = value;
        true
    }
}
impl Drop for Remote {
    fn drop(&mut self) {
        self.stop.store(true, Ordering::Release);
    }
}

fn random_channel() -> Result<String> {
    let mut bytes = [0u8; 16];
    getrandom::fill(&mut bytes).map_err(|error| anyhow::anyhow!("{error}"))?;
    Ok(bytes.iter().map(|byte| format!("{byte:02x}")).collect())
}

fn accepted_command<'a>(
    message: &'a Value,
    challenge: &str,
    seen: &mut HashSet<String>,
) -> Option<&'a str> {
    let cmd = message["cmd"].as_str().filter(|cmd| valid_command(cmd))?;
    let id = message["id"]
        .as_str()
        .filter(|id| id.len() == 32 && id.bytes().all(|b| b.is_ascii_hexdigit()))?;
    if message["kind"] != "command"
        || message["challenge"] != challenge
        || seen.len() >= 256
        || !seen.insert(id.to_owned())
    {
        return None;
    }
    Some(cmd)
}

fn relay_session(
    channel: &str,
    key: &[u8; 32],
    playback: &Mutex<Value>,
    online: &AtomicBool,
    stop: &AtomicBool,
    until: Instant,
    command: &impl Fn(&str),
) -> Result<()> {
    let mut connection = connect_with_read_timeout(Duration::from_millis(120))?;
    let cmd_topic = format!("anixq/windows-remote/{channel}/cmd");
    let state_topic = format!("anixq/windows-remote/{channel}/state");
    write_packet(&mut connection, 0x10, &connect_packet(&channel[..16]))?;
    let mut challenge = random_channel()?;
    let mut seen = HashSet::new();
    let mut previous_seen = HashSet::new();
    let mut previous_challenge = None;
    let mut previous_playback = Value::Null;
    let mut rotated = Instant::now();
    let mut ping = Instant::now();
    let mut last_packet = Instant::now();
    let mut sent_state = None;
    let mut subscribed = false;
    while !stop.load(Ordering::Acquire) && Instant::now() < until {
        if last_packet.elapsed() > Duration::from_secs(if subscribed { 35 } else { 12 }) {
            bail!("Ретранслятор пульта не отвечает");
        }
        if ping.elapsed() >= Duration::from_secs(12) {
            write_packet(&mut connection, 0xc0, &[])?;
            ping = Instant::now();
        }
        if rotated.elapsed() >= Duration::from_secs(25) {
            previous_challenge = Some(std::mem::replace(&mut challenge, random_channel()?));
            previous_seen = std::mem::take(&mut seen);
            rotated = Instant::now();
            sent_state = None;
        }
        if subscribed {
            let current = playback.lock().unwrap().clone();
            let changed = current != previous_playback;
            if sent_state.is_none_or(|t: Instant| {
                t.elapsed() >= Duration::from_secs(2)
                    || (changed && t.elapsed() >= Duration::from_millis(500))
            }) {
                let state = json!({"kind":"state","challenge":challenge,"playback":current});
                let encrypted = seal(key, &state)?;
                write_packet(
                    &mut connection,
                    0x30,
                    &publish_packet(&state_topic, encrypted.as_bytes()),
                )?;
                previous_playback = current;
                sent_state = Some(Instant::now());
            }
        }
        match connection.read() {
            Ok(Message::Binary(data)) => {
                last_packet = Instant::now();
                for (kind, body) in decode_packets(&data) {
                    match kind {
                        2 => {
                            ensure!(body.get(1) == Some(&0), "Ретранслятор отклонил подключение");
                            let mut subscribe = vec![0, 1];
                            mqtt_string(&mut subscribe, &cmd_topic);
                            subscribe.push(0);
                            write_packet(&mut connection, 0x82, &subscribe)?;
                        }
                        9 if !subscribed => {
                            ensure!(body == [0, 1, 0], "Ретранслятор отклонил канал пульта");
                            subscribed = true;
                            online.store(true, Ordering::Release);
                        }
                        3 if subscribed => {
                            if stop.load(Ordering::Acquire) {
                                break;
                            }
                            let Some((topic, payload)) = split_publish(body) else {
                                continue;
                            };
                            if topic != cmd_topic || payload.len() > 2048 {
                                continue;
                            }
                            let Ok(message) = open(key, payload) else {
                                continue;
                            };
                            let accepted = if message["challenge"] == challenge {
                                accepted_command(&message, &challenge, &mut seen)
                            } else if let Some(previous) = previous_challenge.as_deref()
                                && rotated.elapsed() <= Duration::from_secs(4)
                            {
                                accepted_command(&message, previous, &mut previous_seen)
                            } else {
                                None
                            };
                            if let Some(cmd) = accepted {
                                command(cmd);
                                let ack = seal(
                                    key,
                                    &json!({
                                        "kind":"ack", "challenge":challenge, "id":message["id"],
                                    }),
                                )?;
                                write_packet(
                                    &mut connection,
                                    0x30,
                                    &publish_packet(&state_topic, ack.as_bytes()),
                                )?;
                            }
                        }
                        _ => {}
                    }
                }
            }
            Ok(Message::Close(_)) => break,
            Err(tungstenite::Error::Io(error))
                if matches!(error.kind(), ErrorKind::WouldBlock | ErrorKind::TimedOut) => {}
            Err(error) => return Err(error.into()),
            _ => {}
        }
    }
    if subscribed && (stop.load(Ordering::Acquire) || Instant::now() >= until) {
        let message = seal(
            key,
            &json!({"kind":"closed","reason":"stopped","challenge":challenge}),
        )?;
        let _ = write_packet(
            &mut connection,
            0x30,
            &publish_packet(&state_topic, message.as_bytes()),
        );
    }
    let _ = connection.close(None);
    Ok(())
}

pub(crate) fn valid_command(command: &str) -> bool {
    if let Some(position) = command.strip_prefix("seek:") {
        return !position.is_empty()
            && position.len() <= 6
            && position.bytes().all(|byte| byte.is_ascii_digit())
            && position
                .parse::<u32>()
                .is_ok_and(|seconds| seconds <= 86_400);
    }
    matches!(
        command,
        "toggle"
            | "back"
            | "forward"
            | "previous"
            | "next"
            | "quieter"
            | "louder"
            | "fullscreen"
            | "mute"
            | "skip"
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use reqwest::blocking::Client;

    #[test]
    fn relay_ignores_duplicate_commands_and_commands_from_past_connections() {
        let mut seen = HashSet::new();
        let mut message = json!({"kind":"command","cmd":"toggle","challenge":"current",
            "id":"783add3e2be303a38dff028f3b2355c2"});
        assert_eq!(accepted_command(&message, "new", &mut seen), None);
        assert_eq!(
            accepted_command(&message, "current", &mut seen),
            Some("toggle")
        );
        assert_eq!(accepted_command(&message, "current", &mut seen), None);
        message["cmd"] = json!("unknown");
        assert_eq!(
            accepted_command(&message, "current", &mut HashSet::new()),
            None
        );
    }

    #[test]
    fn validates_absolute_seek() {
        assert!(valid_command("skip"));
        assert!(valid_command("mute"));
        assert!(valid_command("seek:0"));
        assert!(valid_command("seek:1723"));
        for bad in [
            "seek:",
            "seek:-1",
            "seek:1.5",
            "seek:+1",
            "seek:86401",
            "seek:1234567",
        ] {
            assert!(!valid_command(bad), "{bad}");
        }
    }

    #[test]
    fn remote_requires_the_qr_token_and_same_origin_for_commands() {
        let (send, receive) = std::sync::mpsc::channel();
        let remote = Remote::bind(Ipv4Addr::LOCALHOST, move |cmd| {
            send.send(cmd.to_owned()).unwrap()
        })
        .unwrap();
        let client = Client::builder()
            .no_proxy()
            .timeout(Duration::from_secs(3))
            .build()
            .unwrap();
        let host = url::Url::parse(&remote.url)
            .unwrap()
            .origin()
            .ascii_serialization();
        assert!(remote.update(json!({"active":true,"title":"Fixture"})));
        assert_eq!(
            client.get(format!("{host}/state")).send().unwrap().status(),
            404
        );
        assert_eq!(
            client
                .get(format!("{}state", remote.url))
                .send()
                .unwrap()
                .json::<Value>()
                .unwrap()["title"],
            "Fixture"
        );
        let endpoint = format!("{}command/toggle", remote.url);
        assert_eq!(
            client
                .post(&endpoint)
                .header("Origin", "http://example.test")
                .send()
                .unwrap()
                .status(),
            404
        );
        assert!(receive.try_recv().is_err());
        assert_eq!(
            client
                .post(&endpoint)
                .header("Origin", host)
                .send()
                .unwrap()
                .status(),
            204
        );
        assert_eq!(
            receive.recv_timeout(Duration::from_secs(1)).unwrap(),
            "toggle"
        );
    }
}
