use anyhow::{Context, Result, ensure};
use serde_json::{Value, json};
use std::net::{Ipv4Addr, SocketAddrV4};
use std::sync::{
    Arc, Mutex,
    atomic::{AtomicBool, Ordering},
};
use std::time::{Duration, Instant};
use tiny_http::{Header, Method, Response, Server};

pub struct Remote {
    pub url: String,
    stop: Arc<AtomicBool>,
    playback: Arc<Mutex<Value>>,
}
impl Remote {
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
        let stop = Arc::new(AtomicBool::new(false));
        let playback = Arc::new(Mutex::new(json!({"active":false})));
        let running = stop.clone();
        let shared = playback.clone();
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
                        include_str!("remote.html").into(),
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
        Ok(Self {
            url,
            stop,
            playback,
        })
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

fn valid_command(command: &str) -> bool {
    matches!(
        command,
        "toggle" | "back" | "forward" | "previous" | "next" | "quieter" | "louder" | "fullscreen"
    )
}

#[cfg(test)]
mod tests {
    use super::*;
    use reqwest::blocking::Client;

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
