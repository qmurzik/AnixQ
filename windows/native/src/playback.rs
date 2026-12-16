use crate::catalog::Source;
use std::collections::BTreeMap;
use std::fmt;
use std::time::Duration;
use url::Url;

// Keep the media probe and libmpv user agents identical.
const MEDIA_USER_AGENT: &str =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36";

#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord, Debug, Default)]
pub struct Quality(pub u16);
impl Quality {
    pub const AUTO: Self = Self(0);
}
impl fmt::Display for Quality {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self.0 {
            0 => write!(out, "Авто"),
            1440 => write!(out, "1440p (2K)"),
            2160 => write!(out, "2160p (4K)"),
            height => write!(out, "{height}p"),
        }
    }
}

#[derive(Clone, Debug)]
pub struct Stream {
    pub url: Url,
    pub referer: Option<String>,
}
impl Stream {
    pub fn new(url: Url, referer: Option<&str>) -> Self {
        Self {
            url,
            referer: referer.map(str::to_string),
        }
    }
    pub fn label(&self) -> &str {
        self.url.host_str().unwrap_or("Видеосервер")
    }
    fn adaptive(&self) -> bool {
        let path = self.url.path().to_ascii_lowercase();
        path.ends_with(".mpd") || path.ends_with(".m3u8")
    }
}

#[derive(Clone, Copy, Debug)]
pub struct Segment {
    pub opening: bool,
    pub from: f64,
    pub to: f64,
}

#[derive(Clone, Debug)]
pub struct Choice {
    pub id: String,
    pub source: Source,
    pub balancer: String,
    pub dub: String,
    pub sync_team: Option<i64>,
    pub groups: BTreeMap<Quality, Vec<Stream>>,
    pub resolver: Option<Url>,
    pub origin_id: Option<i64>,
    pub segments: Vec<Segment>,
    pub subtitles: Vec<(String, Url)>,
}
impl Choice {
    pub fn deferred(
        source: Source,
        id: String,
        balancer: &str,
        dub: String,
        resolver: Url,
        segments: Vec<Segment>,
    ) -> Self {
        Self {
            id,
            source,
            balancer: balancer.into(),
            dub,
            sync_team: None,
            groups: BTreeMap::new(),
            resolver: Some(resolver),
            origin_id: None,
            segments,
            subtitles: vec![],
        }
    }
}

/// A switch never changes the chosen voice or the user's play/pause state.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Checkpoint {
    pub seconds: f64,
    pub paused: bool,
}
impl Checkpoint {
    pub fn new(seconds: f64, paused: bool) -> Self {
        Self {
            seconds: if seconds.is_finite() {
                seconds.max(0.0)
            } else {
                0.0
            },
            paused,
        }
    }
}

pub fn select_quality(
    current: Quality,
    available: &BTreeMap<Quality, Vec<Stream>>,
) -> Option<Quality> {
    if available.contains_key(&current) {
        return Some(current);
    }
    available
        .keys()
        .copied()
        .rev()
        .find(|q| q.0 != 0 && current.0 != 0 && q.0 <= current.0)
        .or_else(|| {
            available
                .contains_key(&Quality::AUTO)
                .then_some(Quality::AUTO)
        })
        .or_else(|| available.keys().copied().next())
}

/// A slow first mirror must not block a healthy one. Probe only URLs supplied for this exact
/// voice and quality, and leave the other mirrors available for runtime recovery.
pub fn rank_mirrors(streams: Vec<Stream>) -> Vec<Stream> {
    if streams.len() < 2 {
        return streams;
    }
    probe_mirrors(streams).0
}

pub fn probe_mirrors(streams: Vec<Stream>) -> (Vec<Stream>, bool) {
    if streams.is_empty() {
        return (streams, false);
    }
    let Ok(client) = reqwest::blocking::Client::builder()
        .user_agent(MEDIA_USER_AGENT)
        .connect_timeout(Duration::from_millis(1000))
        .timeout(Duration::from_millis(1600))
        .redirect(reqwest::redirect::Policy::none())
        .build()
    else {
        return (streams, false);
    };
    let (tx, rx) = std::sync::mpsc::channel();
    for (index, stream) in streams.iter().take(3).cloned().enumerate() {
        let tx = tx.clone();
        let client = client.clone();
        std::thread::spawn(move || {
            let mut probe = client.get(stream.url.clone());
            if let Some(referer) = &stream.referer {
                probe = probe.header("Referer", referer);
            }
            if !stream.adaptive() {
                probe = probe.header("Range", "bytes=0-63");
            }
            let valid = probe.send().ok().is_some_and(|response| {
                response.status().is_success()
                    && response.headers().get("content-type").is_none_or(|value| {
                        value.to_str().ok().is_none_or(|value| {
                            let mime = value
                                .split(';')
                                .next()
                                .unwrap_or("")
                                .trim()
                                .to_ascii_lowercase();
                            !matches!(
                                mime.as_str(),
                                "text/html"
                                    | "application/json"
                                    | "application/problem+json"
                                    | "application/xhtml+xml"
                            )
                        })
                    })
            });
            let _ = tx.send(valid.then_some(index));
        });
    }
    drop(tx);
    let deadline = std::time::Instant::now() + Duration::from_millis(1650);
    let mut fastest = None;
    while let Ok(result) =
        rx.recv_timeout(deadline.saturating_duration_since(std::time::Instant::now()))
    {
        if result.is_some() {
            fastest = result;
            break;
        }
    }
    let mut result = streams;
    if let Some(index) = fastest {
        result[..=index].rotate_right(1);
    }
    (result, fastest.is_some())
}

#[derive(Clone, Debug)]
pub struct MirrorRun {
    pub items: Vec<Stream>,
    pub index: usize,
    pub checkpoint: Checkpoint,
}
impl MirrorRun {
    pub fn new(items: Vec<Stream>, checkpoint: Checkpoint) -> Option<Self> {
        (!items.is_empty()).then_some(Self {
            items,
            index: 0,
            checkpoint,
        })
    }
    pub fn current(&self) -> &Stream {
        &self.items[self.index]
    }
    pub fn next_mirror(&mut self, checkpoint: Checkpoint) -> bool {
        if self.index + 1 >= self.items.len() {
            return false;
        }
        self.index += 1;
        self.checkpoint = checkpoint;
        true
    }
}
