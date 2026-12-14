use crate::catalog::{Accounts, Services};
use crate::library::save_accounts;
use aes_gcm::{Aes256Gcm, KeyInit, Nonce, aead::Aead};
use anyhow::{Context, Result, anyhow, bail, ensure};
use base64::{
    Engine,
    engine::general_purpose::{STANDARD, URL_SAFE_NO_PAD},
};
use serde_json::{Value, json};
use std::io::{BufRead, BufReader, Write};
use std::net::{TcpStream, ToSocketAddrs};
use std::path::Path;
use std::sync::{
    Arc,
    atomic::{AtomicBool, Ordering},
};
use std::time::{Duration, Instant};
use tungstenite::{Message, WebSocket, client_tls, stream::MaybeTlsStream};
use url::Url;

const BROKER: &str = "public.cloud.shiftr.io";
pub struct Pairing {
    pub uri: String,
    code: String,
    key: [u8; 32],
    pub cancelled: Arc<AtomicBool>,
}
impl Pairing {
    pub fn new() -> Result<Self> {
        let mut code = [0u8; 8];
        let mut key = [0u8; 32];
        getrandom::fill(&mut code).map_err(|e| anyhow!("{e}"))?;
        getrandom::fill(&mut key).map_err(|e| anyhow!("{e}"))?;
        let code = code.iter().map(|b| format!("{b:02x}")).collect::<String>();
        let uri = format!(
            "anixq://pair/{code}?k={}&device=windows&v=2",
            URL_SAFE_NO_PAD.encode(key)
        );
        Ok(Self {
            uri,
            code,
            key,
            cancelled: Arc::new(AtomicBool::new(false)),
        })
    }
    pub fn receive(
        &self,
        accounts: Accounts,
        path: &Path,
        status: impl Fn(&str),
    ) -> Result<Accounts> {
        let mut socket = connect()?;
        let topic = format!("anixq/pair/{}", self.code);
        write_packet(&mut socket, 0x10, &connect_packet(&self.code))?;
        let mut subscribed = false;
        let mut last_ping = Instant::now();
        let deadline = Instant::now() + Duration::from_secs(180);
        while Instant::now() < deadline && !self.cancelled.load(Ordering::Relaxed) {
            if last_ping.elapsed() > Duration::from_secs(12) {
                write_packet(&mut socket, 0xc0, &[])?;
                last_ping = Instant::now();
            }
            let data = match socket.read() {
                Ok(Message::Binary(data)) => data,
                Ok(Message::Close(_)) => {
                    bail!("Сервер сопряжения закрыл соединение. Создайте новый QR.")
                }
                Err(tungstenite::Error::Io(err))
                    if matches!(
                        err.kind(),
                        std::io::ErrorKind::WouldBlock | std::io::ErrorKind::TimedOut
                    ) =>
                {
                    continue;
                }
                Err(err) => return Err(err.into()),
                _ => continue,
            };
            for (kind, packet) in decode_packets(&data) {
                if kind == 2 {
                    ensure!(packet.get(1) == Some(&0), "Сервер отклонил сопряжение");
                    let mut data = vec![0, 1];
                    mqtt_string(&mut data, &topic);
                    data.push(0);
                    write_packet(&mut socket, 0x82, &data)?;
                } else if kind == 9 && !subscribed {
                    ensure!(
                        packet.get(2).is_some_and(|n| *n != 0x80),
                        "Сервер не открыл канал сопряжения"
                    );
                    subscribed = true;
                    status("Готово к сканированию");
                } else if kind == 3 {
                    let Some((name, data)) = split_publish(packet) else {
                        continue;
                    };
                    if name != topic || data.is_empty() {
                        continue;
                    }
                    let Ok(incoming) = open(&self.key, data) else {
                        continue;
                    };
                    let mut incoming_accounts: Accounts = serde_json::from_value(incoming.clone())?;
                    if self.cancelled.load(Ordering::Relaxed) {
                        bail!("Подключение отменено");
                    }
                    let yummy_rejected = incoming_accounts.yummy.as_ref().is_some_and(|session| {
                        Services::new(Accounts::default())
                            .and_then(|provider| provider.validate_yummy(session))
                            .is_err()
                    });
                    if yummy_rejected {
                        incoming_accounts.yummy = None;
                    }
                    if self.cancelled.load(Ordering::Relaxed) {
                        bail!("Подключение отменено");
                    }
                    let mut current = accounts.clone();
                    let received = current.merge(incoming_accounts);
                    if !received.is_empty() {
                        save_accounts(path, &current)?;
                    }
                    write_packet(&mut socket, 0x31, &publish_packet(&topic, b""))?;
                    if incoming["want"] == true {
                        let ack = seal(
                            &self.key,
                            &json!({"received":received,"yummyRejected":yummy_rejected}),
                        )?;
                        let mut reply = Vec::new();
                        mqtt_string(&mut reply, &format!("{topic}/back"));
                        reply.extend([0, 2]);
                        reply.extend(ack.as_bytes());
                        write_packet(&mut socket, 0x33, &reply)?;
                        let ack_deadline = Instant::now() + Duration::from_secs(4);
                        while Instant::now() < ack_deadline {
                            if let Ok(Message::Binary(data)) = socket.read() {
                                if decode_packets(&data)
                                    .any(|(kind, packet)| kind == 4 && packet == [0, 2])
                                {
                                    break;
                                }
                            }
                        }
                    }
                    let message = if yummy_rejected {
                        "YummyAnime отклонил сессию. Проверьте вход на телефоне."
                    } else if received.is_empty() {
                        "Телефон ответил. На нём нет подключённых аккаунтов."
                    } else {
                        "Подключено"
                    };
                    status(message);
                    let _ = socket.close(None);
                    return Ok(current);
                }
            }
        }
        bail!(if self.cancelled.load(Ordering::Relaxed) {
            "Подключение отменено"
        } else {
            "QR истёк. Создайте новый код."
        })
    }
}

pub(crate) fn connect() -> Result<WebSocket<MaybeTlsStream<TcpStream>>> {
    connect_with_read_timeout(Duration::from_millis(750))
}

pub(crate) fn connect_with_read_timeout(read_timeout: Duration) -> Result<WebSocket<MaybeTlsStream<TcpStream>>> {
    let proxy = std::env::var("HTTPS_PROXY")
        .or_else(|_| std::env::var("https_proxy"))
        .ok()
        .and_then(|s| Url::parse(&s).ok())
        .filter(|url| {
            url.scheme() == "http" && url.username().is_empty() && url.password().is_none()
        });
    let address = proxy
        .as_ref()
        .and_then(|url| Some((url.host_str()?, url.port_or_known_default()?)))
        .unwrap_or((BROKER, 443));
    let mut connection = None;
    for addr in address.to_socket_addrs()? {
        if let Ok(sock) = TcpStream::connect_timeout(&addr, Duration::from_secs(5)) {
            connection = Some(sock);
            break;
        }
    }
    let mut connection = connection.context("Нет связи с сервером сопряжения")?;
    connection.set_read_timeout(Some(Duration::from_secs(5)))?;
    connection.set_write_timeout(Some(Duration::from_secs(5)))?;
    if proxy.is_some() {
        write!(
            connection,
            "CONNECT {BROKER}:443 HTTP/1.1\r\nHost: {BROKER}:443\r\n\r\n"
        )?;
        let mut reader = BufReader::new(&mut connection);
        let mut line = String::new();
        reader.read_line(&mut line)?;
        ensure!(
            line.split_whitespace().nth(1) == Some("200"),
            "Прокси отклонил подключение к серверу сопряжения"
        );
        for _ in 0..40 {
            line.clear();
            if reader.read_line(&mut line)? == 0 || line == "\r\n" {
                break;
            }
        }
    }
    let request = tungstenite::http::Request::builder()
        .uri(format!("wss://{BROKER}/"))
        .header("Host", BROKER)
        .header("Upgrade", "websocket")
        .header("Connection", "Upgrade")
        .header(
            "Sec-WebSocket-Key",
            tungstenite::handshake::client::generate_key(),
        )
        .header("Sec-WebSocket-Version", "13")
        .header("Sec-WebSocket-Protocol", "mqtt")
        .body(())?;
    let (mut socket, _) = client_tls(request, connection)?;
    match socket.get_mut() {
        MaybeTlsStream::Plain(stream) => {
            stream.set_read_timeout(Some(read_timeout))?
        }
        MaybeTlsStream::NativeTls(stream) => stream
            .get_mut()
            .set_read_timeout(Some(read_timeout))?,
        _ => {}
    }
    Ok(socket)
}
pub fn seal(key: &[u8; 32], value: &Value) -> Result<String> {
    let mut nonce = [0u8; 12];
    getrandom::fill(&mut nonce).map_err(|e| anyhow!("{e}"))?;
    let cipher = Aes256Gcm::new(key.into());
    let encrypted = cipher
        .encrypt(
            Nonce::from_slice(&nonce),
            serde_json::to_vec(value)?.as_ref(),
        )
        .map_err(|_| anyhow!("Ошибка шифрования"))?;
    let mut bytes = nonce.to_vec();
    bytes.extend(encrypted);
    Ok(STANDARD.encode(bytes))
}
pub fn open(key: &[u8; 32], value: &[u8]) -> Result<Value> {
    ensure!(
        value.len() <= 256 * 1024,
        "Сообщение сопряжения слишком велико"
    );
    let bytes = STANDARD.decode(value)?;
    ensure!(bytes.len() >= 29, "Неверный пакет сопряжения");
    let clear = Aes256Gcm::new(key.into())
        .decrypt(Nonce::from_slice(&bytes[..12]), &bytes[12..])
        .map_err(|_| anyhow!("Неверная подпись пакета"))?;
    Ok(serde_json::from_slice(&clear)?)
}
pub(crate) fn mqtt_string(data: &mut Vec<u8>, text: &str) {
    data.extend((text.len() as u16).to_be_bytes());
    data.extend(text.as_bytes());
}
pub(crate) fn connect_packet(id: &str) -> Vec<u8> {
    let mut data = vec![];
    mqtt_string(&mut data, "MQTT");
    data.extend([4, 0xc2, 0, 30]);
    mqtt_string(&mut data, &format!("anixq-win-{id}"));
    mqtt_string(&mut data, "public");
    mqtt_string(&mut data, "public");
    data
}
pub(crate) fn publish_packet(topic: &str, payload: &[u8]) -> Vec<u8> {
    let mut data = vec![];
    mqtt_string(&mut data, topic);
    data.extend(payload);
    data
}
pub(crate) fn write_packet(
    socket: &mut WebSocket<MaybeTlsStream<TcpStream>>,
    header: u8,
    body: &[u8],
) -> Result<()> {
    let mut data = vec![header];
    let mut len = body.len();
    loop {
        let byte = (len % 128) as u8;
        len /= 128;
        data.push(byte | if len > 0 { 128 } else { 0 });
        if len == 0 {
            break;
        }
    }
    data.extend(body);
    socket.send(Message::Binary(data.into()))?;
    Ok(())
}
pub(crate) fn decode_packets(mut body: &[u8]) -> impl Iterator<Item = (u8, &[u8])> {
    std::iter::from_fn(move || {
        let kind = body.first()? >> 4;
        let mut len = 0;
        let mut shift = 0;
        let mut offset = 1;
        loop {
            let byte = *body.get(offset)?;
            offset += 1;
            len |= ((byte & 127) as usize) << shift;
            if byte & 128 == 0 {
                break;
            }
            shift += 7;
            if shift >= 28 {
                return None;
            }
        }
        let packet = body.get(offset..offset + len)?;
        body = &body[offset + len..];
        Some((kind, packet))
    })
}
pub(crate) fn split_publish(data: &[u8]) -> Option<(&str, &[u8])> {
    let size = u16::from_be_bytes(data.get(..2)?.try_into().ok()?) as usize;
    Some((
        std::str::from_utf8(data.get(2..2 + size)?).ok()?,
        data.get(2 + size..)?,
    ))
}
