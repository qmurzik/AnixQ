use crate::playback::{Choice, Quality, Segment, Stream};
use anyhow::{Context, Result, bail, ensure};
use base64::{Engine as _, engine::general_purpose::STANDARD};
use regex::Regex;
use reqwest::{
    StatusCode,
    blocking::{Client, Response},
};
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::{BTreeMap, HashMap};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};
use url::Url;

const EDGE: &str = "https://anixq-edge.qmurzik7.workers.dev";
const ANIME: &str = "https://anilib.me";
const LIBRIA: &str = "https://anilibria.top/api/v1";
const SHIKI: &str = "https://shikimori.io";
const YUMMY: &str = "https://api.yani.tv";
const CVH: &str = "https://plapi.cdnvideohub.com/api/v1/player/sv";
const MIRRORS: [&str; 3] = [
    "https://video1.cdnlibs.org/.аs/",
    "https://video2.cdnlibs.org/",
    "https://video1.imglib.info/",
];
const ANIME_GO: &str = "https://anime-go.org";
const UA: &str = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36 AnixQ";

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, Hash, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Source {
    #[default]
    AnimeLib,
    Yummy,
    Shiki,
    Libria,
    AnimeGo,
}
impl Source {
    pub const ALL: [Self; 4] = [Self::AnimeLib, Self::Yummy, Self::Shiki, Self::Libria];
    pub fn label(self) -> &'static str {
        match self {
            Self::AnimeLib => "AnimeLib",
            Self::Yummy => "YummyAnime",
            Self::Shiki => "Шикимори",
            Self::Libria => "AniLibria",
            Self::AnimeGo => "AnimeGO",
        }
    }
    pub fn wire(self) -> &'static str {
        match self {
            Self::AnimeLib => "animelib",
            Self::Yummy => "yummy",
            Self::Shiki => "shiki",
            Self::Libria => "libria",
            Self::AnimeGo => "animego",
        }
    }
}

#[derive(Clone, Copy, Default, PartialEq, Eq)]
pub enum CatalogSort {
    #[default]
    Popular,
    Rating,
    Updated,
    Newest,
}

impl CatalogSort {
    pub const ALL: [Self; 4] = [Self::Popular, Self::Rating, Self::Updated, Self::Newest];
    pub fn label(self) -> &'static str {
        match self {
            Self::Popular => "Популярные",
            Self::Rating => "По рейтингу",
            Self::Updated => "Новые серии",
            Self::Newest => "Новинки",
        }
    }
}

#[derive(Clone, Copy, Default, PartialEq, Eq)]
pub struct CatalogOptions {
    pub sort: CatalogSort,
    pub status: Option<u8>,
    pub kind: Option<u8>,
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Title {
    pub source: Source,
    pub id: i64,
    pub slug: String,
    pub name: String,
    pub original: String,
    pub cover: Option<String>,
    pub shiki: Option<i64>,
    pub year: Option<i64>,
    pub kind: String,
    pub age: String,
    pub rating: Option<f64>,
    pub genres: Vec<String>,
    pub synopsis: String,
}
impl Title {
    pub fn key(&self) -> String {
        if let Some(id) = self.shiki {
            return format!("shiki:{id}");
        }
        format!("{}:{}", self.source.wire(), self.id)
    }
}

#[derive(Clone, Debug, PartialEq, Serialize, Deserialize)]
pub struct Episode {
    pub id: String,
    pub number: String,
    pub name: String,
}

#[derive(Clone, Debug)]
pub struct Detail {
    pub title: Title,
    pub episodes: Vec<Episode>,
    pub issue: Option<String>,
}

pub struct ShelfEntry {
    pub title: Title,
    pub relation: String,
}

#[derive(Clone, Debug, Default, Serialize, Deserialize)]
pub struct Accounts {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub anixq_id: Option<crate::identity::Identity>,
    pub github: Option<Github>,
    pub animelib: Option<AnimeLib>,
    pub shiki: Option<Shiki>,
    pub yummy: Option<Yummy>,
}
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Github {
    pub token: String,
    pub gist: Option<String>,
}
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct AnimeLib {
    pub token: String,
    pub refresh: Option<String>,
    pub username: Option<String>,
}
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Shiki {
    pub token: Option<String>,
    pub cookies: Option<String>,
    pub csrf: Option<String>,
    #[serde(rename = "userId")]
    pub user_id: Option<i64>,
    pub nickname: Option<String>,
}
#[derive(Clone, Debug, Serialize, Deserialize)]
pub struct Yummy {
    pub token: String,
    pub application: String,
}
impl Accounts {
    pub fn merge(&mut self, incoming: Accounts) -> Vec<String> {
        let mut received = Vec::new();
        if let Some(value) = incoming.github.filter(|x| {
            valid_secret(&x.token)
                && x.gist
                    .as_ref()
                    .is_none_or(|g| !g.is_empty() && g.bytes().all(|b| b.is_ascii_hexdigit()))
        }) {
            self.github = Some(value);
            received.push("GitHub".into());
        }
        if let Some(value) = incoming.animelib.filter(|x| valid_secret(&x.token)) {
            self.animelib = Some(value);
            received.push("AnimeLib".into());
        }
        if let Some(value) = incoming.shiki.filter(|x| {
            x.user_id.is_some_and(|id| id > 0)
                && (x.token.as_deref().is_some_and(valid_secret)
                    || x.cookies.as_deref().is_some_and(valid_secret))
        }) {
            self.shiki = Some(value);
            received.push("Шикимори".into());
        }
        if let Some(value) = incoming
            .yummy
            .filter(|x| valid_secret(&x.token) && valid_secret(&x.application))
        {
            self.yummy = Some(value);
            received.push("YummyAnime".into());
        }
        received
    }
}
fn valid_secret(value: &str) -> bool {
    !value.trim().is_empty() && value.len() <= 16_384 && !value.contains(['\n', '\r'])
}

type Cache = Arc<Mutex<HashMap<String, (Instant, Value)>>>;
#[derive(Clone)]
pub struct Services {
    client: Client,
    accounts: Accounts,
    cache: Cache,
}
impl Services {
    pub fn new(accounts: Accounts) -> Result<Self> {
        let client = Client::builder()
            .user_agent(UA)
            .connect_timeout(Duration::from_secs(3))
            .timeout(Duration::from_secs(7))
            .redirect(reqwest::redirect::Policy::none())
            .build()?;
        Ok(Self {
            client,
            accounts,
            cache: Arc::new(Mutex::new(HashMap::new())),
        })
    }
    fn cached(&self, key: String, call: impl FnOnce() -> Result<Value>) -> Result<Value> {
        if let Some((at, cached)) = self.cache.lock().unwrap().get(&key) {
            if at.elapsed() < Duration::from_secs(40) {
                return Ok(cached.clone());
            }
        }
        let value = call()?;
        let mut cache = self.cache.lock().unwrap();
        if cache.len() >= 80 {
            cache.retain(|_, (time, _)| time.elapsed() < Duration::from_secs(40));
        }
        if cache.len() >= 80 {
            cache.clear();
        }
        cache.insert(key, (Instant::now(), value.clone()));
        Ok(value)
    }
    fn request(&self, address: &str, headers: &[(&str, &str)]) -> Result<Response> {
        let mut req = self
            .client
            .get(address)
            .header("Accept", "application/json");
        for (key, value) in headers {
            req = req.header(*key, *value);
        }
        Ok(req.send()?.error_for_status()?)
    }
    fn raw(&self, address: &str, headers: &[(&str, &str)]) -> Result<Value> {
        Ok(self.request(address, headers)?.json()?)
    }
    pub fn skip_times(&self, title: &Title, episode: &Episode) -> Result<Value> {
        let mal = title
            .shiki
            .filter(|id| *id > 0)
            .context("Не найден ID MyAnimeList")?;
        let ep: u32 = episode
            .number
            .parse()
            .context("У серии нет целого номера")?;
        ensure!(ep > 0, "Некорректный номер серии");
        let address = format!(
            "https://api.aniskip.com/v2/skip-times/{mal}/{ep}?types%5B%5D=op&types%5B%5D=ed&episodeLength=0"
        );
        self.cached(address.clone(), || self.raw(&address, &[]))
    }
    fn al(&self, path: &str, params: &[(&str, String)]) -> Result<Value> {
        let suffix = query(path, params);
        self.cached(suffix.clone(), || {
            let mut hosts = vec!["https://api.cdnlibs.org", "https://api.lib.social"];
            let credential = self
                .accounts
                .animelib
                .as_ref()
                .map(|a| format!("Bearer {}", a.token));
            let public_headers = [("Site-Id", "5"), ("Referer", ANIME), ("Origin", ANIME)];
            if credential.is_none() {
                hosts.push(EDGE);
            }
            let (tx, rx) = std::sync::mpsc::channel();
            for host in hosts {
                let svc = self.clone();
                let tx = tx.clone();
                let url = format!("{host}/api{suffix}");
                let credential = credential.clone();
                std::thread::spawn(move || {
                    let mut headers = public_headers.to_vec();
                    if let Some(token) = &credential {
                        headers.push(("Authorization", token));
                    }
                    let answer = svc
                        .raw(&url, &headers)
                        .ok()
                        .filter(|data| data.get("data").is_some());
                    let _ = tx.send(answer);
                });
            }
            drop(tx);
            if let Some(answer) = rx.into_iter().flatten().next() {
                return Ok(answer);
            }
            if credential.is_some() {
                let answer = self.raw(&format!("{EDGE}/api{suffix}"), &public_headers)?;
                if answer.get("data").is_some() {
                    return Ok(answer);
                }
            }
            bail!("AnimeLib: серверы каталога не ответили")
        })
    }
    fn shiki_request(
        &self,
        method: reqwest::Method,
        suffix: &str,
        body: Option<Value>,
    ) -> Result<Value> {
        let session = self
            .accounts
            .shiki
            .as_ref()
            .context("Подключите Шикимори в настройках аккаунтов.")?;
        let mut request = self
            .client
            .request(method, format!("{SHIKI}{suffix}"))
            .header("Accept", "application/json");
        if let Some(token) = session.token.as_ref() {
            request = request.bearer_auth(token);
        } else if let Some(cookies) = session.cookies.as_ref() {
            request = request.header("Cookie", cookies);
            if let Some(csrf) = session.csrf.as_ref() {
                request = request.header("X-CSRF-Token", csrf).header("Origin", SHIKI);
            }
        }
        if let Some(body) = body {
            request = request.json(&body);
        }
        let response = request.send().context("Шикимори не ответил на запрос.")?;
        match response.status().as_u16() {
            200..=299 => Ok(response.json()?),
            401 => bail!("Сессия Шикимори истекла. Подключите аккаунт заново."),
            403 => bail!("Шикимори ограничил доступ к этому списку (403)."),
            code => bail!("Шикимори ответил HTTP {code}."),
        }
    }

    pub fn shiki_list(&self, page: u32) -> Result<Value> {
        let uid = self
            .accounts
            .shiki
            .as_ref()
            .and_then(|account| account.user_id)
            .filter(|id| *id > 0)
            .context("Подключите Шикимори в настройках аккаунтов.")?;
        let data = self.shiki_request(
            reqwest::Method::GET,
            &format!("/api/users/{uid}/anime_rates?limit=100&page={page}"),
            None,
        )?;
        shiki_list_page(&data)
    }

    pub fn shiki_status(&self, target: i64, status: &str) -> Result<Value> {
        use reqwest::Method;
        use serde_json::json;
        ensure!(
            target > 0 && valid_shiki_status(status),
            "Некорректный статус или ID Шикимори."
        );
        let uid = self
            .accounts
            .shiki
            .as_ref()
            .and_then(|account| account.user_id)
            .filter(|id| *id > 0)
            .context("Подключите Шикимори в настройках аккаунтов.")?;
        let rates = self.shiki_request(
            Method::GET,
            &format!("/api/v2/user_rates?user_id={uid}&target_id={target}&target_type=Anime"),
            None,
        )?;
        let rows = rates
            .as_array()
            .context("Шикимори вернул неожиданный список.")?;
        let id = rows
            .iter()
            .find(|row| {
                row["user_id"].as_i64() == Some(uid)
                    && row["target_id"].as_i64() == Some(target)
                    && row["target_type"] == "Anime"
            })
            .and_then(|row| row["id"].as_i64())
            .filter(|id| *id > 0);
        if let Some(id) = id {
            self.shiki_request(
                Method::PATCH,
                &format!("/api/v2/user_rates/{id}"),
                Some(json!({"user_rate":{"status":status}})),
            )
        } else {
            ensure!(rows.is_empty(), "Шикимори вернул запись с неожиданным ID.");
            self.shiki_request(Method::POST,"/api/v2/user_rates",
                Some(json!({"user_rate":{"user_id":uid,"target_id":target,"target_type":"Anime","status":status}})))
        }
    }

    fn external(&self, source: Source, path: &str, params: &[(&str, String)]) -> Result<Value> {
        let suffix = query(path, params);
        let host = match source {
            Source::Yummy => YUMMY,
            Source::Shiki => SHIKI,
            Source::Libria => LIBRIA,
            _ => unreachable!(),
        };
        self.cached(format!("{host}{suffix}"), || {
            let mut headers = vec![];
            let auth = self
                .accounts
                .yummy
                .as_ref()
                .map(|section| format!("Bearer {}", section.token));
            if source == Source::Yummy {
                headers.push(("Lang", "ru"));
                if let (Some(session), Some(token)) = (&self.accounts.yummy, &auth) {
                    headers.push(("Authorization", token));
                    headers.push(("X-Application", &session.application));
                }
            }
            let value = self
                .raw(&format!("{host}{suffix}"), &headers)
                .with_context(|| format!("{}: запрос не выполнен", source.label()))?;
            if source == Source::Yummy {
                return Ok(value
                    .get("response")
                    .context("YummyAnime: отсутствует ответ API")?
                    .clone());
            }
            Ok(value)
        })
    }
    pub fn catalog(&self, source: Source, search: &str, page: usize) -> Result<Vec<Title>> {
        let options = CatalogOptions {
            sort: match source {
                Source::AnimeLib => CatalogSort::Updated,
                _ => CatalogSort::Popular,
            },
            ..CatalogOptions::default()
        };
        self.browse(source, search, page, options)
    }

    pub fn browse(
        &self,
        source: Source,
        search: &str,
        page: usize,
        options: CatalogOptions,
    ) -> Result<Vec<Title>> {
        let searching = !search.trim().is_empty();
        let data = match source {
            Source::AnimeGo => bail!("AnimeGO доступен в списке источников серии"),
            Source::AnimeLib => {
                let mut args = vec![("site_id[]", "5".into()), ("page", page.to_string())];
                if searching {
                    args.push(("q", search.into()));
                } else {
                    args.extend([
                        (
                            "sort_by",
                            match options.sort {
                                CatalogSort::Popular => "views",
                                CatalogSort::Rating => "rating_score",
                                CatalogSort::Updated => "last_episode_at",
                                CatalogSort::Newest => "created_at",
                            }
                            .into(),
                        ),
                        ("sort_type", "desc".into()),
                    ]);
                }
                if let Some(status) = options.status {
                    args.push(("status[]", status.to_string()));
                }
                if let Some(kind) = options.kind {
                    args.push(("types[]", kind.to_string()));
                }
                self.al("/anime", &args)?["data"].clone()
            }
            Source::Shiki => {
                let mut args = vec![
                    ("limit", "30".into()),
                    ("page", page.to_string()),
                    ("censored", "true".into()),
                ];
                args.push(if searching {
                    ("search", search.into())
                } else {
                    (
                        "order",
                        match options.sort {
                            CatalogSort::Popular => "popularity",
                            CatalogSort::Rating => "ranked",
                            CatalogSort::Updated => "updated_at_desc",
                            CatalogSort::Newest => "aired_on",
                        }
                        .into(),
                    )
                });
                if let Some(status) = options.status.and_then(|n| match n {
                    1 => Some("ongoing"),
                    2 => Some("released"),
                    3 => Some("anons"),
                    _ => None,
                }) {
                    args.push(("status", status.into()));
                }
                if let Some(kind) = options.kind.and_then(|n| match n {
                    16 => Some("tv"),
                    17 => Some("movie"),
                    19 => Some("special"),
                    20 => Some("ova"),
                    21 => Some("ona"),
                    _ => None,
                }) {
                    args.push(("kind", kind.into()));
                }
                self.external(source, "/api/animes", &args)?
            }
            Source::Yummy => {
                let mut args = vec![
                    ("limit", "30".into()),
                    ("offset", ((page - 1) * 30).to_string()),
                ];
                args.push(if searching {
                    ("q", search.into())
                } else {
                    (
                        "sort",
                        match options.sort {
                            CatalogSort::Popular => "views",
                            CatalogSort::Rating => "rating",
                            CatalogSort::Updated => "year",
                            CatalogSort::Newest => "id",
                        }
                        .into(),
                    )
                });
                args.push(("sort_forward", "false".into()));
                if let Some(status) = options.status.and_then(|n| match n {
                    1 => Some("1"),
                    2 => Some("0"),
                    3 => Some("2"),
                    _ => None,
                }) {
                    args.push(("status", status.into()));
                }
                if let Some(kind) = options.kind.and_then(|n| match n {
                    16 => Some("tv"),
                    17 => Some("movie"),
                    19 => Some("special"),
                    20 => Some("ova"),
                    21 => Some("ona"),
                    _ => None,
                }) {
                    args.push(("types", kind.into()));
                }
                self.external(source, "/anime", &args)?
            }
            Source::Libria => {
                if searching {
                    if page > 1 {
                        return Ok(vec![]);
                    }
                    self.external(source, "/app/search/releases", &[("query", search.into())])?
                } else {
                    self.external(
                        source,
                        "/anime/catalog/releases",
                        &[("page", page.to_string()), ("limit", "30".into())],
                    )?["data"]
                        .clone()
                }
            }
        };
        Ok(rows(&data)
            .filter_map(|row| title_of(source, row))
            .collect())
    }

    fn detail_row(&self, title: &Title) -> Result<Value> {
        match title.source {
            Source::AnimeGo => bail!("AnimeGO доступен в списке источников серии"),
            Source::AnimeLib => Ok(self.al(
                &format!("/anime/{}", title.slug),
                &[
                    ("fields[]", "summary".into()),
                    ("fields[]", "genres".into()),
                    ("fields[]", "releaseDate".into()),
                ],
            )?["data"]
                .clone()),
            Source::Shiki => self.external(title.source, &format!("/api/animes/{}", title.id), &[]),
            Source::Libria => {
                self.external(title.source, &format!("/anime/releases/{}", title.id), &[])
            }
            Source::Yummy => self.external(title.source, &format!("/anime/{}", title.id), &[]),
        }
    }
    fn shiki_playlist(&self, id: i64) -> Result<Value> {
        let url = format!("{CVH}/playlist?pub=3058&id={id}&aggr=mali");
        self.cached(url.clone(), || {
            self.raw(&url, &[("Referer", SHIKI), ("Origin", SHIKI)])
        })
    }
    fn yummy_episodes(&self, id: i64) -> Result<Value> {
        let result = self.external(Source::Yummy, &format!("/anime/{id}/videos"), &[])?;
        if self.accounts.yummy.is_some() {
            return Ok(result);
        }
        let choices: Vec<_> = rows(&result)
            .filter(|row| provider(&string(&row["iframe_url"])) == Some("Aksor"))
            .cloned()
            .collect();
        if choices.is_empty() && rows(&result).next().is_some() {
            bail!("Для этих озвучек войдите в YummyAnime через QR");
        }
        Ok(Value::Array(choices))
    }
    pub fn detail(&self, seed: Title) -> Result<Detail> {
        ensure!(
            seed.source != Source::AnimeLib || valid_slug(&seed.slug),
            "Некорректный адрес тайтла"
        );
        ensure!(seed.id > 0, "Некорректный ID");
        let row = self.detail_row(&seed)?;
        let title = match title_of(seed.source, &row) {
            Some(mut title) => {
                if title.source == Source::AnimeLib
                    && title.id == seed.id
                    && row["shikimori_href"].is_null()
                {
                    title.shiki = seed.shiki;
                }
                title
            }
            None => seed,
        };
        let result = match title.source {
            Source::AnimeGo => unreachable!("AnimeGO is a playback source"),
            Source::AnimeLib => self
                .al("/episodes", &[("anime_id", title.slug.clone())])
                .map(|v| v["data"].clone()),
            Source::Libria => Ok(row["episodes"].clone()),
            Source::Shiki => self.shiki_playlist(title.id),
            Source::Yummy => self.yummy_episodes(title.id),
        };
        let (episodes, issue) = match result {
            Ok(data) => (episodes_of(&title, &data), None),
            Err(err) => (vec![], Some(err.to_string())),
        };
        Ok(Detail {
            title,
            episodes,
            issue,
        })
    }

    pub fn title_shelf(&self, title: &Title, shelf: &str) -> Result<Vec<ShelfEntry>> {
        let al_path = match shelf {
            "franchise" => None,
            "related" => Some("relations"),
            "similar" => Some("similar"),
            _ => bail!("Неизвестный раздел тайтла"),
        };
        let anime_lib =
            al_path.filter(|_| title.source == Source::AnimeLib && valid_slug(&title.slug));
        if let Some(path) = anime_lib {
            let result = self
                .al(&format!("/anime/{}/{path}", title.slug), &[])
                .and_then(|data| parse_title_shelf(title, shelf, Source::AnimeLib, &data["data"]));
            match result {
                Ok(items) if !items.is_empty() || title.shiki.is_none() => return Ok(items),
                Err(error) if title.shiki.is_none() => return Err(error),
                _ => {}
            }
        }
        let Some(id) = title.shiki.filter(|id| *id > 0) else {
            return Ok(vec![]);
        };
        let data = self.external(Source::Shiki, &format!("/api/animes/{id}/{shelf}"), &[])?;
        parse_title_shelf(title, shelf, Source::Shiki, &data)
    }

    pub fn prefer_anime_lib(&self, title: Title) -> Title {
        if title.source != Source::Shiki || title.shiki != Some(title.id) {
            return title;
        }
        self.catalog(Source::AnimeLib, &title.name, 1)
            .ok()
            .and_then(|items| items.into_iter().find(|item| item.shiki == title.shiki))
            .unwrap_or(title)
    }

    pub fn choices(&self, title: &Title, episode: &Episode) -> Result<Vec<Choice>> {
        Ok(match title.source {
            Source::AnimeGo => self.anime_go_choices(title, episode)?,
            Source::AnimeLib => {
                ensure!(
                    episode.id.bytes().all(|x| x.is_ascii_digit()),
                    "Некорректный ID эпизода"
                );
                let doc = self.al(&format!("/episodes/{}", episode.id), &[])?;
                let constants = self
                    .al("/constants", &[("fields[]", "videoServers".into())])
                    .ok();
                let mut mirrors: Vec<_> = constants
                    .as_ref()
                    .map(|v| {
                        rows(&v["data"]["videoServers"])
                            .filter_map(|entry| {
                                https(&string(&entry["url"]), ANIME).map(|url| url.to_string())
                            })
                            .collect()
                    })
                    .unwrap_or_default();
                if mirrors.is_empty() {
                    mirrors = MIRRORS.map(str::to_string).to_vec();
                }
                rows(&doc["data"]["players"])
                    .enumerate()
                    .filter_map(|(i, row)| {
                        let name = string(&row["team"]["name"]);
                        let dub = if name.is_empty() {
                            "AnimeLib".into()
                        } else {
                            name
                        };
                        let groups = rows(&row["video"]["quality"])
                            .filter_map(|part| {
                                let href = string(&part["href"]);
                                let quality = number(&part["quality"])
                                    .map(|n| Quality(n as u16))
                                    .unwrap_or(Quality::AUTO);
                                if href.is_empty() {
                                    return None;
                                }
                                let urls = if href.starts_with("https://") || href.starts_with("//")
                                {
                                    https(&href, ANIME)
                                        .into_iter()
                                        .map(|u| Stream::new(u, Some(ANIME)))
                                        .collect()
                                } else {
                                    mirrors
                                        .iter()
                                        .filter_map(|base| {
                                            https(
                                                &format!(
                                                    "{}/{}",
                                                    base.trim_end_matches('/'),
                                                    href.trim_start_matches('/')
                                                ),
                                                ANIME,
                                            )
                                        })
                                        .map(|u| Stream::new(u, Some(ANIME)))
                                        .collect()
                                };
                                Some((quality, urls))
                            })
                            .collect::<BTreeMap<_, Vec<_>>>();
                        let resolver = https(&string(&row["src"]), ANIME)
                            .filter(|url| provider(url.as_str()).is_some());
                        if groups.is_empty() && resolver.is_none() {
                            return None;
                        }
                        Some(Choice {
                            id: format!("al:{}", number(&row["id"]).unwrap_or(i as i64)),
                            source: title.source,
                            balancer: if groups.is_empty() {
                                provider(resolver.as_ref()?.as_str())?.into()
                            } else {
                                "AnimeLib".into()
                            },
                            dub,
                            sync_team: number(&row["team"]["id"]),
                            groups,
                            resolver,
                            origin_id: None,
                            segments: animelib_segments(&row["timecode"]),
                            subtitles: rows(&row["subtitles"])
                                .filter_map(|sub| {
                                    let url = https(
                                        &first(string(&sub["src"]), string(&sub["url"])),
                                        ANIME,
                                    )?;
                                    let name = first(string(&sub["name"]), string(&sub["label"]));
                                    Some((name, url))
                                })
                                .collect(),
                        })
                    })
                    .collect()
            }
            Source::Libria => {
                let row = self.detail_row(title)?;
                ensure!(
                    row["is_blocked_by_geo"] != true && row["is_blocked_by_copyrights"] != true,
                    "AniLibria ограничивает доступ к видео"
                );
                rows(&row["episodes"])
                    .find(|item| string(&item["id"]) == episode.id)
                    .map(|item| {
                        let groups = [480, 720, 1080]
                            .into_iter()
                            .filter_map(|height| {
                                https(&string(&item[format!("hls_{height}")]), LIBRIA)
                                    .map(|u| (Quality(height), vec![Stream::new(u, None)]))
                            })
                            .collect();
                        let segments = markers(item);
                        vec![Choice {
                            id: "libria".into(),
                            source: title.source,
                            balancer: "AniLibria".into(),
                            dub: "AniLibria".into(),
                            sync_team: None,
                            groups,
                            resolver: None,
                            origin_id: None,
                            segments,
                            subtitles: vec![],
                        }]
                    })
                    .unwrap_or_default()
            }
            Source::Shiki => {
                let playlist = self.shiki_playlist(title.id)?;
                let serial = playlist["isSerial"].as_bool().unwrap_or(true);
                rows(&playlist["items"])
                    .filter(|row| {
                        same_number(
                            &episode.number,
                            &if serial {
                                string(&row["episode"])
                            } else {
                                "1".into()
                            },
                        )
                    })
                    .filter_map(|row| {
                        let id = string(&row["vkId"]);
                        if !valid_slug(&id) {
                            return None;
                        }
                        let label = format!(
                            "{} {}",
                            string(&row["voiceType"]),
                            string(&row["voiceStudio"])
                        );
                        Some(Choice::deferred(
                            title.source,
                            format!("cvh:{id}"),
                            "CVH",
                            if label.trim().is_empty() {
                                "CVH".into()
                            } else {
                                label.trim().into()
                            },
                            Url::parse(&format!("{CVH}/video/{id}")).ok()?,
                            vec![],
                        ))
                    })
                    .collect()
            }
            Source::Yummy => rows(&self.yummy_episodes(title.id)?)
                .filter(|row| same_number(&episode.number, &string(&row["number"])))
                .filter_map(|row| {
                    let url = https(&string(&row["iframe_url"]), YUMMY)?;
                    let label = provider(url.as_str())?;
                    let mut name = string(&row["data"]["dubbing"]);
                    if name.is_empty() {
                        name = "Оригинал".into();
                    }
                    let mut choice = Choice::deferred(
                        title.source,
                        format!("yummy:{}", number(&row["video_id"])?),
                        label,
                        name,
                        url,
                        markers(&row["skips"]),
                    );
                    choice.sync_team = number(&row["video_id"]).map(|id| -id);
                    Some(choice)
                })
                .collect(),
        })
    }
    fn matching_title(&self, source: Source, title: &Title) -> Result<Option<Title>> {
        let Some(id) = title.shiki else {
            return Ok(None);
        };
        let mut candidates: Vec<Title> = match source {
            Source::Shiki => vec![
                title_of(
                    source,
                    &self.external(source, &format!("/api/animes/{id}"), &[])?,
                )
                .context("Тайтл не найден")?,
            ],
            Source::Yummy => rows(&self.external(
                source,
                "/anime",
                &[("shikimori_ids", id.to_string()), ("limit", "30".into())],
            )?)
            .filter_map(|v| title_of(source, v))
            .collect(),
            _ => self.catalog(source, &title.name, 1)?,
        }
        .into_iter()
        .filter(|candidate| same_title(title, candidate))
        .collect();
        Ok(if candidates.len() == 1 {
            candidates.pop()
        } else {
            None
        })
    }

    pub fn detail_with_fallback(&self, seed: Title) -> Result<Detail> {
        let original = self.detail(seed.clone());
        if seed.shiki.is_none()
            || original
                .as_ref()
                .is_ok_and(|detail| !detail.episodes.is_empty())
        {
            return original;
        }
        let (send, receive) = std::sync::mpsc::channel();
        for source in Source::ALL
            .into_iter()
            .filter(|source| *source != seed.source)
        {
            let svc = self.clone();
            let seed = seed.clone();
            let send = send.clone();
            std::thread::spawn(move || {
                if let Ok(Some(title)) = svc.matching_title(source, &seed) {
                    if let Ok(detail) = svc.detail(title) {
                        if !detail.episodes.is_empty() {
                            let _ = send.send(detail);
                        }
                    }
                }
            });
        }
        drop(send);
        receive
            .recv_timeout(Duration::from_secs(8))
            .map_or(original, Ok)
    }

    pub fn other_choices(
        &self,
        title: &Title,
        episode: &Episode,
        mut on_choices: impl FnMut(Vec<Choice>),
    ) {
        if title.shiki.is_none() {
            return;
        }
        let (tx, rx) = std::sync::mpsc::channel();
        {
            let tx = tx.clone();
            let svc = self.clone();
            let title = title.clone();
            let episode = episode.clone();
            std::thread::spawn(move || {
                let _ = tx.send(svc.anime_go_choices(&title, &episode).unwrap_or_default());
            });
        }
        for source in Source::ALL
            .into_iter()
            .filter(|source| *source != title.source)
        {
            let svc = self.clone();
            let title = title.clone();
            let number = episode.number.clone();
            let tx = tx.clone();
            std::thread::spawn(move || {
                let load = || -> Result<Vec<Choice>> {
                    let Some(candidate) = svc.matching_title(source, &title)? else {
                        return Ok(vec![]);
                    };
                    let detail = svc.detail(candidate)?;
                    let Some(ep) = detail
                        .episodes
                        .iter()
                        .find(|ep| same_number(&number, &ep.number))
                    else {
                        return Ok(vec![]);
                    };
                    svc.choices(&detail.title, ep).map(|mut list| {
                        if source == Source::Yummy {
                            for choice in &mut list {
                                choice.origin_id = Some(detail.title.id);
                            }
                        }
                        list
                    })
                };
                let _ = tx.send(load().unwrap_or_default());
            });
        }
        drop(tx);
        for choices in rx {
            if !choices.is_empty() {
                on_choices(choices);
            }
        }
    }
    fn anime_go_choices(&self, title: &Title, episode: &Episode) -> Result<Vec<Choice>> {
        let Some(external_id) = title.shiki else {
            return Ok(vec![]);
        };
        let key = format!("animego:match:{external_id}:{}", title.name);
        let path = self.cached(key, || {
            let query = query("/search", &[("q", title.name.clone())]);
            let html = self
                .request(&format!("{ANIME_GO}{query}"), &[("Accept", "text/html")])?
                .text()?;
            let regex = Regex::new(r#"(?i)href\s*=\s*["'](/anime/[a-z0-9-]+-\d+)["']"#)?;
            let mut paths: Vec<_> = regex
                .captures_iter(&html)
                .map(|cap| cap[1].to_owned())
                .collect();
            paths.sort_unstable();
            paths.dedup();
            let mut matched = Vec::new();
            for batch in paths.into_iter().take(24).collect::<Vec<_>>().chunks(4) {
                std::thread::scope(|scope| {
                    let workers: Vec<_> = batch
                        .iter()
                        .map(|path| {
                            scope.spawn(move || {
                                let (_, id) = path.rsplit_once('-')?;
                                let response = self
                                    .client
                                    .get(format!("{ANIME_GO}/go/mal/{id}"))
                                    .send()
                                    .ok()?;
                                if !response.status().is_redirection() {
                                    return None;
                                }
                                let location = response.headers().get("Location")?.to_str().ok()?;
                                let url = https(location, ANIME_GO)?;
                                let mut parts = url.path_segments()?;
                                if !matches!(
                                    url.host_str(),
                                    Some("myanimelist.net" | "www.myanimelist.net")
                                ) || parts.next() != Some("anime")
                                    || parts.next()?.parse::<i64>().ok()? != external_id
                                {
                                    return None;
                                }
                                Some(path.clone())
                            })
                        })
                        .collect();
                    matched.extend(
                        workers
                            .into_iter()
                            .filter_map(|worker| worker.join().ok().flatten()),
                    );
                });
                if matched.len() > 1 {
                    return Ok(Value::Null);
                }
            }
            Ok(matched.pop().map(Value::String).unwrap_or(Value::Null))
        })?;
        let Some(path) = path.as_str() else {
            return Ok(vec![]);
        };
        let (_, id) = path.rsplit_once('-').context("AnimeGO: неверный ID")?;
        let doc = self.cached(format!("animego:videos:{id}"), || {
            let doc: Value = self
                .client
                .post(format!("{ANIME_GO}/api/player"))
                .header("Referer", format!("{ANIME_GO}{path}"))
                .header("Accept", "application/json")
                .form(&[("id", id)])
                .send()?
                .error_for_status()?
                .json()?;
            ensure!(doc["sources"].is_array(), "AnimeGO: неверный ответ плеера");
            Ok(doc)
        })?;
        let mut variants = Vec::new();
        let mut seasons = std::collections::BTreeSet::new();
        for row in rows(&doc["sources"]).filter(|row| row["kind"] == "iframe") {
            for voice in rows(&row["translations"]) {
                let key = string(&voice["id"]);
                let name = string(&voice["name"]);
                if key.is_empty() || name.is_empty() {
                    continue;
                }
                for entry in rows(&voice["episodes"]) {
                    let Some(season) = number(&entry["season"]).filter(|n| *n >= 0) else {
                        continue;
                    };
                    let Some(url) = https(&string(&entry["link"]), ANIME_GO) else {
                        continue;
                    };
                    let Some(balancer) = provider(url.as_str()) else {
                        continue;
                    };
                    if season > 0 {
                        seasons.insert(season);
                    }
                    if same_number(&episode.number, &string(&entry["num"])) {
                        variants.push((
                            season,
                            format!("animego:{id}:{balancer}:{key}"),
                            balancer,
                            name.clone(),
                            url,
                        ));
                    }
                }
            }
        }
        let season = match seasons.len() {
            1 => *seasons.first().unwrap(),
            0 if matches!(
                title.kind.to_lowercase().as_str(),
                "movie" | "фильм" | "ova" | "special" | "спецвыпуск"
            ) =>
            {
                0
            }
            _ => return Ok(vec![]),
        };
        let mut dedup = BTreeMap::<_, Choice>::new();
        for (_, id, balancer, name, url) in variants.into_iter().filter(|v| v.0 == season) {
            dedup
                .entry((id.clone(), balancer, name.clone(), url.clone()))
                .or_insert_with(|| {
                    Choice::deferred(Source::AnimeGo, id, balancer, name, url, vec![])
                });
        }
        Ok(dedup.into_values().collect())
    }

    pub fn validate_yummy(&self, session: &Yummy) -> Result<()> {
        ensure!(
            valid_secret(&session.application) && valid_secret(&session.token),
            "Некорректные данные YummyAnime"
        );
        let bearer = format!("Bearer {}", session.token);
        let response = self.raw(
            &format!("{YUMMY}/profile"),
            &[
                ("Lang", "ru"),
                ("X-Application", &session.application),
                ("Authorization", &bearer),
            ],
        )?;
        ensure!(
            number(&response["response"]["id"]).is_some_and(|n| n > 0),
            "YummyAnime не подтвердил сессию"
        );
        Ok(())
    }
    pub fn public_video(&self, address: &str) -> Result<BTreeMap<Quality, Vec<Stream>>> {
        let address = address.trim();
        ensure!(
            address.len() <= 8192 && Url::parse(address).is_ok(),
            "Введите полную HTTPS-ссылку на видео"
        );
        let url =
            https(address, "https://ok.ru/").context("Введите полную HTTPS-ссылку на видео")?;
        match provider(url.as_str()) {
            Some("OK Видео") => self.ok_video(&url, "https://ok.ru/"),
            Some("Прямой поток") => Ok(BTreeMap::from([(
                Quality::AUTO,
                vec![Stream::new(url, None)],
            )])),
            _ => {
                bail!("Поддерживаются ссылки на OK Видео и прямые потоки известных видеохостингов")
            }
        }
    }

    fn ok_video(&self, link: &Url, parent: &str) -> Result<BTreeMap<Quality, Vec<Stream>>> {
        let number = link
            .path_segments()
            .and_then(|parts| parts.filter(|part| !part.is_empty()).last())
            .filter(|value| {
                (1..=20).contains(&value.len()) && value.bytes().all(|byte| byte.is_ascii_digit())
            })
            .context("OK Видео: не удалось определить номер видео")?;
        let embed = Url::parse(&format!("https://ok.ru/videoembed/{number}"))?;
        let html = self
            .request(
                embed.as_str(),
                &[("Referer", parent), ("Accept", "text/html")],
            )?
            .text()?;
        ok_streams(&html, &embed)
    }

    pub fn resolve(&self, choice: &Choice, episode: &Episode, title: &Title) -> Result<Choice> {
        let Some(url) = &choice.resolver else {
            return Ok(choice.clone());
        };
        let mut output = choice.clone();
        let referer = url.as_str();
        let parts = || {
            url.path_segments()
                .and_then(|mut segments| segments.next_back())
                .unwrap_or_default()
        };
        let parent = match choice.source {
            Source::AnimeLib => ANIME,
            Source::AnimeGo => ANIME_GO,
            Source::Shiki => SHIKI,
            Source::Libria => "https://anilibria.top/",
            Source::Yummy => "https://yani.tv/",
        };
        output.groups = match provider(url.as_str()) {
            Some("Прямой поток") => {
                BTreeMap::from([(Quality::AUTO, vec![Stream::new(url.clone(), Some(parent))])])
            }
            Some("OK Видео") => self.ok_video(url, parent)?,
            Some("Zedfilm") => {
                let page = self
                    .request(
                        url.as_str(),
                        &[("Referer", parent), ("Accept", "text/html")],
                    )?
                    .text()?;
                zedfilm_streams(&page, url)?
            }

            Some("Aksor") => {
                let hash = parts();
                ensure!(valid_slug(hash), "Aksor: неверная ссылка");
                let api = self.raw(
                    &format!("https://player.aksor.tv/api/video/{hash}"),
                    &[("Referer", referer)],
                );
                if let Ok(doc) = api {
                    ensure!(
                        doc["id"].as_str().is_none_or(|id| id == hash)
                            && doc.get("episode").is_none_or(
                                |ep| ep.is_null() || same_number(&episode.number, &string(ep))
                            )
                            && (choice.source == Source::AnimeGo
                                || number(&doc["anime_id"])
                                    .is_none_or(|id| id == choice.origin_id.unwrap_or(title.id))),
                        "Aksor вернул другую серию"
                    );
                    let keys = [
                        ("q360", 360),
                        ("q480", 480),
                        ("q720", 720),
                        ("q1080", 1080),
                        ("q2k", 1440),
                        ("q4k", 2160),
                    ];
                    let found = quality_map(&doc["qualities"], &keys, Some(referer), url.as_str());
                    if found.is_empty() {
                        self.aksor_fallback(url)?
                    } else {
                        found
                    }
                } else {
                    self.aksor_fallback(url)?
                }
            }
            Some("CVH") => {
                let sdk = url.host_str() == Some("plapi.cdnvideohub.com");
                let referrer = if sdk {
                    SHIKI
                } else {
                    "https://ru.yummyani.me/"
                };
                let params: HashMap<_, _> = url.query_pairs().into_owned().collect();
                let id = if sdk {
                    parts().to_string()
                } else {
                    let anime = params
                        .get("anime_id")
                        .and_then(|v| v.parse::<i64>().ok())
                        .context("CVH: отсутствует идентификатор тайтла")?;
                    let doc = self.raw(
                        &format!("{CVH}/playlist?pub=745&id={anime}&aggr=mali"),
                        &[("Referer", referrer)],
                    )?;
                    select_cvh(&doc, &episode.number, &params)
                        .context("CVH: выбранная озвучка отсутствует или неоднозначна")?
                };
                ensure!(valid_slug(&id), "CVH: неверный ID видео");
                let doc = self.raw(
                    &format!("{CVH}/video/{id}"),
                    &[
                        ("Referer", referrer),
                        ("Origin", if sdk { SHIKI } else { "https://ru.yummyani.me" }),
                    ],
                )?;
                let keys = [
                    ("mpegLowestUrl", 240),
                    ("mpegLowUrl", 360),
                    ("mpegMediumUrl", 480),
                    ("mpegHighUrl", 720),
                    ("mpegFullHdUrl", 1080),
                    ("mpegQhdUrl", 1440),
                    ("mpeg2kUrl", 1440),
                    ("mpeg4kUrl", 2160),
                    ("hlsUrl", 0),
                    ("dashUrl", 0),
                ];
                let mut map = BTreeMap::new();
                for (field, height) in keys {
                    let mut link = https(&string(&doc["sources"][field]), CVH);
                    if let Some(link) = link.as_mut() {
                        if link
                            .host_str()
                            .is_some_and(|host| host.parse::<std::net::IpAddr>().is_ok())
                        {
                            let host = string(&doc["failoverHost"]);
                            if !host.is_empty() {
                                let _ = link.set_host(Some(&host));
                            }
                        }
                        if permitted_stream(link) {
                            insert_stream(
                                &mut map,
                                Quality(height),
                                Stream::new(link.clone(), None),
                            );
                        }
                    }
                }
                map
            }
            Some("Kodik") => self.kodik(url, parent)?,
            Some("Rutube") => {
                let id = Regex::new(r"(?i)[a-f0-9]{32}")?
                    .find(url.path())
                    .context("Rutube: ID видео не найден")?
                    .as_str();
                let doc = self.raw(
                    &format!("https://rutube.ru/api/play/options/{id}/?no_404=true"),
                    &[("Referer", referer)],
                )?;
                quality_map(
                    &doc["video_balancer"],
                    &[("m3u8", 0), ("default", 0)],
                    Some(referer),
                    url.as_str(),
                )
            }
            Some("VK Видео") => {
                let read_page = |link: &Url, referer: &str| {
                    self.request(
                        link.as_str(),
                        &[("Referer", referer), ("Accept", "text/html")],
                    )?
                    .text()
                    .context("VK Видео: не удалось прочитать страницу плеера")
                };
                let page = normalized_player_page(&read_page(url, parent)?);
                if let Some(embed) = vk_embed(&page, url)? {
                    vk_streams(
                        &normalized_player_page(&read_page(&embed, referer)?),
                        &embed,
                    )?
                } else {
                    vk_streams(&page, url)?
                }
            }
            Some("Sibnet") => {
                let html = self
                    .request(
                        url.as_str(),
                        &[("Referer", parent), ("Accept", "text/html")],
                    )?
                    .text()?;
                sibnet_streams(&normalized_player_page(&html), url)?
            }
            _ => bail!("Этот балансер не предоставляет поддерживаемый поток"),
        };
        ensure!(
            !output.groups.is_empty(),
            "{} не вернул доступных качеств. Выберите другой сервер или озвучку.",
            choice.balancer
        );
        Ok(output)
    }
    fn aksor_fallback(&self, url: &Url) -> Result<BTreeMap<Quality, Vec<Stream>>> {
        let page = self
            .request(
                url.as_str(),
                &[("Referer", "https://yani.tv/"), ("Accept", "text/html")],
            )?
            .text()?;
        let match_url =
            Regex::new(r#"(?i)<meta\b[^>]*name=["']video_url["'][^>]*content=["']([^"']+)"#)?
                .captures(&page)
                .and_then(|m| https(&m[1].replace("&amp;", "&"), url.as_str()))
                .filter(permitted_stream);
        Ok(match_url
            .map(|u| BTreeMap::from([(Quality::AUTO, vec![Stream::new(u, Some(url.as_str()))])]))
            .unwrap_or_default())
    }
    fn kodik(&self, url: &Url, parent: &str) -> Result<BTreeMap<Quality, Vec<Stream>>> {
        let result = self.kodik_request(url, parent, false);
        if result.as_ref().is_err_and(|error| {
            error
                .downcast_ref::<KodikHttpFailure>()
                .is_some_and(|failure| matches!(failure.status.as_u16(), 500 | 502 | 503 | 504))
        }) {
            return self.kodik_request(url, parent, true);
        }
        result
    }

    fn kodik_request(
        &self,
        url: &Url,
        parent: &str,
        refresh: bool,
    ) -> Result<BTreeMap<Quality, Vec<Stream>>> {
        use base64::{Engine, engine::general_purpose::STANDARD_NO_PAD};
        let mut request = self
            .client
            .get(url.clone())
            .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
            .header("Referer", parent);
        if refresh {
            request = request.header("Cache-Control", "no-cache");
        }
        let response = kodik_http(request.send()?, url, "страница плеера", refresh)?;
        let cookies = response
            .headers()
            .get_all("set-cookie")
            .iter()
            .filter_map(|value| value.to_str().ok())
            .filter_map(|value| value.split(';').next())
            .collect::<Vec<_>>()
            .join("; ");
        let page = response.text()?;
        let field = |pattern: &str| {
            Regex::new(pattern)
                .ok()?
                .captures(&page)?
                .get(1)
                .map(|m| m.as_str().to_string())
        };
        let params: Value =
            serde_json::from_str(&field(r#"\burlParams\s*=\s*'([^']+)'"#).unwrap_or_default())
                .context("Kodik изменил формат страницы")?;
        let mut data = vec![
            ("info", "{}".to_string()),
            ("bad_user", "true".into()),
            ("cdn_is_working", "true".into()),
        ];
        for key in ["type", "hash", "id"] {
            let pattern = format!(r#"\b(?:videoInfo|vInfo)\.{key}\s*=\s*'([^']+)'"#);
            data.push((
                key,
                field(&pattern).context("Kodik: параметры эпизода отсутствуют")?,
            ));
        }
        for key in ["d", "d_sign", "pd", "pd_sign", "ref_sign"] {
            data.push((key, string(&params[key])));
        }
        // The iframe already form-encodes ref. Decode it once before reqwest encodes the form.
        // Escape literal ampersands so this remains a single value even on older iframe pages.
        let encoded_ref = format!("ref={}", string(&params["ref"]).replace('&', "%26"));
        let referer = url::form_urlencoded::parse(encoded_ref.as_bytes())
            .next()
            .map(|(_, value)| value.into_owned())
            .unwrap_or_default();
        data.push(("ref", referer));
        let mut path = "/ftor".to_string();
        if let Some(script) = field(r#"src=["']([^"']*/assets/js/app\.player_single[^"']+)["']"#)
            .and_then(|script| url.join(&script).ok())
            .filter(|script| script.origin() == url.origin())
        {
            if let Ok(response) = self.request(script.as_str(), &[("Referer", url.as_str())]) {
                let text = response.text().unwrap_or_default();
                let pattern = Regex::new(r#"atob\(["']([A-Za-z0-9+/=]+)["']\)"#)?;
                if let Some(found) = pattern
                    .captures_iter(&text)
                    .filter_map(|m| STANDARD_NO_PAD.decode(m[1].trim_end_matches('=')).ok())
                    .filter_map(|data| String::from_utf8(data).ok())
                    .find(|s| s.strip_prefix('/').is_some_and(valid_slug) && s.len() <= 10)
                {
                    path = found;
                }
            }
        }
        let endpoint = url.join(&path)?;
        let response = self
            .client
            .post(endpoint.clone())
            .header("Referer", url.as_str())
            .header("Cookie", cookies)
            .header("X-Requested-With", "XMLHttpRequest")
            .form(&data)
            .send()?;
        let reply: Value = kodik_http(response, &endpoint, "запрос потоков", refresh)?
            .json()
            .map_err(|_| anyhow::anyhow!("Kodik: ответ на запрос потоков не распознан."))?;
        let mut links = BTreeMap::new();
        for (height, values) in reply["links"].as_object().into_iter().flatten() {
            let Ok(height) = height.parse::<u16>() else {
                continue;
            };
            let raw = string(&values[0]["src"]);
            let decoded = if raw.contains("//") {
                raw
            } else {
                let rotation: Vec<_> = raw
                    .trim_end_matches('=')
                    .bytes()
                    .map(|c| match c {
                        b'A'..=b'Z' => b'A' + (c - b'A' + 18) % 26,
                        b'a'..=b'z' => b'a' + (c - b'a' + 18) % 26,
                        _ => c,
                    })
                    .collect();
                STANDARD_NO_PAD
                    .decode(rotation)
                    .ok()
                    .and_then(|bytes| String::from_utf8(bytes).ok())
                    .unwrap_or_default()
            };
            if let Some(link) = https(&decoded, url.as_str()).filter(|link| {
                permitted_stream(link)
                    || link
                        .host_str()
                        .is_some_and(|host| inside(host, "solodcdn.com"))
            }) {
                links.insert(Quality(height), vec![Stream::new(link, None)]);
            }
        }
        Ok(links)
    }
}

#[derive(Debug)]
struct KodikHttpFailure {
    host: String,
    stage: &'static str,
    status: StatusCode,
    retried: bool,
}

impl std::fmt::Display for KodikHttpFailure {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        write!(
            f,
            "Kodik · {} · {} · HTTP {}{}",
            self.host,
            self.stage,
            self.status.as_u16(),
            if self.retried {
                " после повторного запроса"
            } else {
                ""
            }
        )
    }
}

impl std::error::Error for KodikHttpFailure {}

fn kodik_http(
    response: Response,
    url: &Url,
    stage: &'static str,
    retried: bool,
) -> Result<Response> {
    if !response.status().is_success() {
        return Err(KodikHttpFailure {
            host: url.host_str().unwrap_or("Kodik").into(),
            stage,
            status: response.status(),
            retried,
        }
        .into());
    }
    Ok(response)
}

fn query(path: &str, params: &[(&str, String)]) -> String {
    if params.is_empty() {
        return path.to_string();
    }
    let encoded = url::form_urlencoded::Serializer::new(String::new())
        .extend_pairs(params.iter().map(|(k, v)| (*k, v.as_str())))
        .finish();
    format!("{path}?{encoded}")
}
fn rows(value: &Value) -> impl Iterator<Item = &Value> {
    value.as_array().into_iter().flatten()
}
fn string(value: &Value) -> String {
    value
        .as_str()
        .map(str::to_string)
        .or_else(|| value.as_number().map(ToString::to_string))
        .unwrap_or_default()
}
fn number(value: &Value) -> Option<i64> {
    value.as_i64().or_else(|| value.as_str()?.parse().ok())
}
fn decimal(value: &Value) -> Option<f64> {
    value
        .as_f64()
        .or_else(|| value.as_str()?.parse().ok())
        .filter(|n: &f64| n.is_finite())
}
fn first(a: String, b: String) -> String {
    if a.is_empty() { b } else { a }
}
fn valid_slug(slug: &str) -> bool {
    !slug.is_empty()
        && slug.len() < 220
        && slug
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
}
pub fn same_number(a: &str, b: &str) -> bool {
    a == b
        || a.parse::<f64>()
            .ok()
            .filter(|n| n.is_finite())
            .is_some_and(|n| b.parse::<f64>() == Ok(n))
}
fn https(raw: &str, base: &str) -> Option<Url> {
    if raw.trim().is_empty() {
        return None;
    }
    let url = Url::parse(raw.trim())
        .ok()
        .or_else(|| Url::parse(base).ok()?.join(raw.trim()).ok())?;
    if url.scheme() == "https"
        && url.username().is_empty()
        && url.password().is_none()
        && url.port().is_none()
    {
        Some(url)
    } else {
        None
    }
}
fn inside(host: &str, suffix: &str) -> bool {
    host == suffix || host.strip_suffix(suffix).is_some_and(|p| p.ends_with('.'))
}
fn permitted_stream(url: &Url) -> bool {
    let domains = [
        "cdnlibs.org",
        "mangalib.me",
        "imglib.info",
        "lib.social",
        "libria.fun",
        "anilibria.top",
        "anilibria.tv",
        "aksor.tv",
        "aksorcdn.net",
        "tut-video.net",
        "cdnvideohub.com",
        "videohubcdn.com",
        "kodikplayer.com",
        "kodik-cdn.com",
        "kodik.info",
        "kodik.biz",
        "kodik.cc",
        "aniqit.com",
        "rutube.ru",
        "rutube.video",
        "rtvideo.ru",
        "sibnet.ru",
        "vk.com",
        "vkvideo.ru",
        "vkvideo.com",
        "vk.ru",
        "vkuser.net",
        "userapi.com",
        "mycdn.me",
        "okcdn.ru",
        "ok.ru",
        "odnoklassniki.ru",
        "zedfilm.ru",
        "hlamer.ru",
    ];
    url.host_str()
        .is_some_and(|host| domains.into_iter().any(|d| inside(host, d)))
}
fn provider(link: &str) -> Option<&'static str> {
    let url = https(link, YUMMY)?;
    let host = url.host_str()?;
    if permitted_stream(&url) && media_path(&url) {
        return Some("Прямой поток");
    }
    if ["zedfilm.ru", "hlamer.ru"]
        .into_iter()
        .any(|d| inside(host, d))
    {
        return Some("Zedfilm");
    }
    if ["ok.ru", "odnoklassniki.ru"]
        .into_iter()
        .any(|d| inside(host, d))
        && (url.path().starts_with("/video/") || url.path().starts_with("/videoembed/"))
    {
        return Some("OK Видео");
    }
    if inside(host, "aksor.tv") {
        return Some("Aksor");
    }
    if host == "plapi.cdnvideohub.com"
        || (inside(host, "yummyani.me") && url.path().to_ascii_lowercase().contains("iframecvh"))
    {
        return Some("CVH");
    }
    if [
        "kodikplayer.com",
        "kodik.info",
        "kodik.cc",
        "kodik.biz",
        "kodik.online",
    ]
    .into_iter()
    .any(|d| inside(host, d))
    {
        return Some("Kodik");
    }
    if inside(host, "rutube.ru") {
        return Some("Rutube");
    }
    if host == "video.sibnet.ru" {
        return Some("Sibnet");
    }
    if vk_host(host)
        || ((inside(host, "yummyani.me") || inside(host, "yani.tv"))
            && url.path().to_ascii_lowercase().contains("iframevk"))
    {
        return Some("VK Видео");
    }
    None
}
fn flat(value: &Value) -> String {
    match value {
        Value::Array(values) => values.iter().map(flat).collect::<Vec<_>>().join(" "),
        Value::Object(_) => flat(
            value
                .get("content")
                .or_else(|| value.get("text"))
                .unwrap_or(&Value::Null),
        ),
        Value::String(value) => value.clone(),
        _ => String::new(),
    }
}
fn valid_shiki_status(status: &str) -> bool {
    matches!(
        status,
        "planned" | "watching" | "rewatching" | "completed" | "on_hold" | "dropped"
    )
}

fn parse_title_shelf(
    current: &Title,
    shelf: &str,
    source: Source,
    data: &Value,
) -> Result<Vec<ShelfEntry>> {
    if shelf == "franchise" {
        let mut seen = std::collections::HashSet::new();
        let nodes = data["nodes"]
            .as_array()
            .context("Шикимори вернул неожиданный список частей")?;
        let mut ordered: Vec<_> = nodes
            .iter()
            .filter_map(|node| {
                let kind = string(&node["kind"]);
                if matches!(
                    kind.as_str(),
                    "Проморолик" | "Клип" | "Реклама" | "Манга" | "Ранобэ"
                ) {
                    return None;
                }
                let name = string(&node["name"]);
                let image = string(&node["image_url"]);
                let normalized = serde_json::json!({
                    "id": node["id"], "name": name, "kind": kind,
                    "image": {"original": if image.contains("/missing_") { "" } else { &image }}
                });
                let mut title = title_of(Source::Shiki, &normalized)?;
                if !seen.insert(title.id) {
                    return None;
                }
                title.year = number(&node["year"]).filter(|year| (1900..=2100).contains(year));
                if current.shiki == title.shiki {
                    title = current.clone();
                }
                let date = number(&node["date"])
                    .filter(|date| *date > 0)
                    .unwrap_or(i64::MAX);
                Some((
                    date,
                    ShelfEntry {
                        title,
                        relation: kind,
                    },
                ))
            })
            .collect();
        ordered.sort_by_key(|(date, entry)| (*date, entry.title.year, entry.title.id));
        return Ok(if ordered.len() > 1 {
            ordered.into_iter().map(|(_, entry)| entry).collect()
        } else {
            vec![]
        });
    }

    let mut seen = std::collections::HashSet::new();
    let entries = data
        .as_array()
        .context("Каталог вернул неожиданный список тайтлов")?;
    Ok(entries
        .iter()
        .filter_map(|row| {
            let (item, relation) = match (source, shelf) {
                (Source::AnimeLib, "related") if row["media"]["model"] != "anime" => return None,
                (Source::AnimeLib, _) => (&row["media"], string(&row["related_type"]["label"])),
                (Source::Shiki, "related") => (&row["anime"], string(&row["relation_russian"])),
                _ => (row, String::new()),
            };
            let title = title_of(source, item)?;
            let key = title.key();
            if key == current.key()
                || (title.source == current.source && title.id == current.id)
                || !seen.insert(key)
            {
                return None;
            }
            Some(ShelfEntry { title, relation })
        })
        .take(24)
        .collect())
}

fn shiki_list_page(data: &Value) -> Result<Value> {
    use serde_json::json;
    let rows = data
        .as_array()
        .context("Шикимори вернул неожиданный список.")?;
    let items: Vec<_> = rows.iter().filter_map(|row| {
        let title = title_of(Source::Shiki, &row["anime"])?;
        let status = row["status"].as_str().filter(|s| valid_shiki_status(s))?;
        let episodes = row["episodes"].as_u64().unwrap_or(0);
        let total = row["anime"]["episodes"].as_u64().unwrap_or(0);
        let mut title_value = serde_json::to_value(&title).ok()?;
        title_value["key"] = json!(title.key());
        title_value["provider"] = json!(Source::Shiki.label());
        title_value["url"] = json!(format!("{SHIKI}/animes/{}", title.id));
        Some(json!({"title":title_value,"status":status,"watched":episodes,"total":total,"score": row["score"]}))
    }).collect();
    Ok(json!({"items":items,"more":rows.len()>=100}))
}

#[cfg(test)]
mod kodik_tests {
    use super::*;
    use tiny_http::{Header, Response, Server};

    #[test]
    fn public_players_keep_quality_referer_and_declared_failovers() {
        let embed = Url::parse("https://ok.ru/videoembed/123").unwrap();
        let metadata = serde_json::json!({
            "hlsManifestUrl": "https://ok6-5.vkuser.net/manifest.m3u8",
            "failoverHosts": ["vd710.okcdn.ru", "fake.okcdn.ru.example"],
            "videos": [{"name":"hd","url":"https://ok6-5.vkuser.net/video?token=redacted"}]
        });
        let options = serde_json::json!({"flashvars":{"metadata":metadata.to_string()}});
        let page = format!(
            "<div data-options=\"{}\">",
            options.to_string().replace('"', "&quot;")
        );
        let streams = ok_streams(&page, &embed).unwrap();
        assert_eq!(streams[&Quality(720)].len(), 2);
        assert_eq!(streams[&Quality(720)][0].label(), "vd710.okcdn.ru");
        assert_eq!(
            streams[&Quality::AUTO][0].referer.as_deref(),
            Some(embed.as_str())
        );

        let vk = Url::parse("https://vkvideo.ru/video_ext.php?id=1").unwrap();
        let redirect = vk_embed(
            r#"<iframe src="//vkvideo.ru/video_ext.php?id=1">"#,
            &Url::parse("https://ru.yummyani.me/iframeVK").unwrap(),
        )
        .unwrap()
        .unwrap();
        assert_eq!(redirect, vk);
        let video = r#"{"url720":"https://video.vkuser.net/a.mp4","hls":"https://video.vkuser.net/b.m3u8"}"#;
        assert_eq!(vk_streams(video, &vk).unwrap().len(), 2);

        let sibnet = Url::parse("https://video.sibnet.ru/shell.php?videoid=1").unwrap();
        let video = r#"player.src([{src: "/video/episode.mp4",type:"video/mp4"}]);"#;
        assert_eq!(
            sibnet_streams(video, &sibnet).unwrap()[&Quality::AUTO][0]
                .url
                .as_str(),
            "https://video.sibnet.ru/video/episode.mp4"
        );
    }

    #[test]
    fn public_player_metadata_keeps_alternate_streams_and_rejects_non_media() {
        let embed = Url::parse("https://zedfilm.ru/embed/123").unwrap();
        let data = serde_json::json!({"url":"/stream/episode.m3u8","url2":"https://hlamer.ru/episode.mp4"});
        let page = format!("video_Init('{}');", STANDARD.encode(data.to_string()));
        let streams = zedfilm_streams(&page, &embed).unwrap();
        assert_eq!(streams[&Quality::AUTO].len(), 2);
        assert_eq!(
            streams[&Quality::AUTO][0].url.as_str(),
            "https://hlamer.ru/stream/episode.m3u8"
        );
        assert_eq!(
            streams[&Quality::AUTO][0].referer.as_deref(),
            Some(embed.as_str())
        );
        assert_eq!(
            provider("https://hlamer.ru/episode.mp4?token=redacted"),
            Some("Прямой поток")
        );
        assert_eq!(
            provider("https://hlamer.ru.other.example/episode.mp4"),
            None
        );
    }

    #[test]
    fn kodik_reloads_the_iframe_and_uses_fresh_cookies_after_a_server_error() {
        let server = Server::http("127.0.0.1:0").unwrap();
        let url = Url::parse(&format!("http://{}/video/test", server.server_addr())).unwrap();
        let worker = std::thread::spawn(move || {
            for attempt in 0..2 {
                let get = server
                    .recv_timeout(Duration::from_secs(3))
                    .unwrap()
                    .unwrap();
                assert_eq!(get.url(), "/video/test");
                assert_eq!(
                    get.headers()
                        .iter()
                        .any(|header| header.field.equiv("Cache-Control")
                            && header.value.as_str() == "no-cache"),
                    attempt == 1
                );
                let body = format!(
                    r#"<script>var urlParams='{{"ref":"https%3A%2F%2Fanilib.me"}}';
                    videoInfo.type='seria'; videoInfo.hash='test{attempt}'; videoInfo.id='7';</script>"#
                );
                let cookie = format!("session=test{attempt}");
                get.respond(
                    Response::from_string(body)
                        .with_header(Header::from_bytes("Set-Cookie", cookie.clone()).unwrap()),
                )
                .unwrap();
                let mut post = server
                    .recv_timeout(Duration::from_secs(3))
                    .unwrap()
                    .unwrap();
                assert_eq!(post.url(), "/ftor");
                assert!(
                    post.headers()
                        .iter()
                        .any(|header| header.field.equiv("Cookie")
                            && header.value.as_str() == cookie)
                );
                let mut form = String::new();
                post.as_reader().read_to_string(&mut form).unwrap();
                assert!(form.contains(&format!("hash=test{attempt}")));
                post.respond(
                    Response::from_string(
                        r#"{"links":{"720":[{"src":"https://p12.solodcdn.com/720.m3u8"}]}}"#,
                    )
                    .with_status_code(if attempt == 0 { 500 } else { 200 }),
                )
                .unwrap();
            }
        });
        let mut services = Services::new(Accounts::default()).unwrap();
        services.client = Client::builder()
            .no_proxy()
            .timeout(Duration::from_secs(3))
            .build()
            .unwrap();
        let result = services.kodik(&url, ANIME);
        worker.join().unwrap();
        assert!(result.unwrap().contains_key(&Quality(720)));
    }

    #[test]
    fn kodik_posts_the_iframe_referer_with_exactly_one_layer_of_form_encoding() {
        let server = Server::http("127.0.0.1:0").unwrap();
        let url = Url::parse(&format!("http://{}/video/test", server.server_addr())).unwrap();
        let worker = std::thread::spawn(move || {
            let request = server
                .recv_timeout(Duration::from_secs(3))
                .unwrap()
                .unwrap();
            assert_eq!(request.url(), "/video/test");
            let iframe = r#"<script>
                var urlParams = '{"d":"kodikplayer.com","d_sign":"signature%25","ref":"https%3A%2F%2Fanilib.me%2F%3Fq%3DA%2BB%26page%3D2"}';
                videoInfo.type = 'seria'; videoInfo.hash = 'fixture'; videoInfo.id = '7';
            </script>"#;
            request
                .respond(Response::from_string(iframe).with_header(
                    Header::from_bytes("Set-Cookie", "session=fixture; Path=/").unwrap(),
                ))
                .unwrap();
            let mut request = server
                .recv_timeout(Duration::from_secs(3))
                .unwrap()
                .unwrap();
            assert_eq!(request.url(), "/ftor");
            assert!(
                request
                    .headers()
                    .iter()
                    .any(|header| header.field.equiv("Cookie")
                        && header.value.as_str() == "session=fixture")
            );
            let mut body = String::new();
            request.as_reader().read_to_string(&mut body).unwrap();
            assert!(body.contains("ref=https%3A%2F%2Fanilib.me%2F%3Fq%3DA%2BB%26page%3D2"));
            let fields: HashMap<_, _> = url::form_urlencoded::parse(body.as_bytes()).collect();
            assert_eq!(fields["ref"], "https://anilib.me/?q=A+B&page=2");
            assert_eq!(fields["d_sign"], "signature%25");
            request
                .respond(Response::from_string(
                    r#"{"links":{
                    "720":[{"src":"https://p12.solodcdn.com/720.mp4:hls:manifest.m3u8"}],
                    "480":[{"src":"https://solodcdn.com.example.net/480.m3u8"}]
                }}"#,
                ))
                .unwrap();
        });
        let mut services = Services::new(Accounts::default()).unwrap();
        services.client = Client::builder()
            .no_proxy()
            .timeout(Duration::from_secs(3))
            .build()
            .unwrap();
        let result = services.kodik(&url, ANIME);
        worker.join().unwrap();
        let result = result.unwrap();
        assert_eq!(
            result[&Quality(720)][0].url.host_str(),
            Some("p12.solodcdn.com")
        );
        assert!(!result.contains_key(&Quality(480)));
    }
}

#[cfg(test)]
mod shiki_list_tests {
    use super::*;
    use serde_json::json;
    #[test]
    fn lists_preserve_planned_and_watching_entries_and_exact_title_ids() {
        let list = shiki_list_page(&json!([
            {"status":"planned","score":0,"episodes":0,"anime":{"id":17,"name":"Example","episodes":24}},
            {"status":"watching","score":8,"episodes":6,"anime":{"id":34,"name":"Another","episodes":12}},
            {"status":"unknown","anime":{"id":50,"name":"Invalid"}}
        ])).unwrap();
        assert_eq!(list["items"].as_array().unwrap().len(), 2);
        assert_eq!(list["items"][0]["status"], "planned");
        assert_eq!(list["items"][1]["title"]["shiki"], 34);
        assert_eq!(list["items"][1]["watched"], 6);
        assert_eq!(list["items"][1]["total"], 12);
        assert_eq!(list["more"], false);
    }
}

#[cfg(test)]
mod title_shelf_tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn franchise_keeps_release_order_and_the_current_catalog_entry() {
        let current = title_of(
            Source::AnimeLib,
            &json!({
                "id": 900, "slug_url": "900--season-3", "name": "Season 3",
                "shikimori_href": "https://shikimori.io/animes/62542"
            }),
        )
        .unwrap();
        let nodes = json!({"nodes":[
            {"id": 65037, "name": "Season 4", "kind": "TV Сериал", "date": 1796986526},
            {"id": 62542, "name": "Season 3", "kind": "TV Сериал", "date": 1783371600},
            {"id": 37105, "name": "Season 1", "kind": "TV Сериал", "date": 1531515600, "year": 2018},
            {"id": 101, "name": "PV", "kind": "Проморолик", "date": 1500000000},
            {"id": 59986, "name": "Season 2", "kind": "TV Сериал", "date": 1751922000},
            {"id": 59986, "name": "Duplicate", "kind": "TV Сериал"}
        ]});
        let entries = parse_title_shelf(&current, "franchise", Source::Shiki, &nodes).unwrap();
        let ids: Vec<_> = entries
            .iter()
            .filter_map(|entry| entry.title.shiki)
            .collect();
        assert_eq!(ids, [37105, 59986, 62542, 65037]);
        assert_eq!(entries[2].title.source, Source::AnimeLib);
        assert_eq!(entries[2].title.id, 900);
    }

    #[test]
    fn shelves_exclude_the_current_anime_manga_and_duplicates() {
        let current = title_of(Source::Shiki, &json!({"id": 1, "name": "Current"})).unwrap();
        let related = json!([
            {"anime":{"id":1,"name":"Current"}},
            {"manga":{"id":2,"name":"Adaptation"}},
            {"anime":{"id":3,"name":"Next"},"relation_russian":"Продолжение"},
            {"anime":{"id":3,"name":"Duplicate"}}
        ]);
        let entries = parse_title_shelf(&current, "related", Source::Shiki, &related).unwrap();
        assert_eq!(entries.len(), 1);
        assert_eq!(entries[0].relation, "Продолжение");
        assert_eq!(entries[0].title.id, 3);

        let similar = json!([
            {"media":{"id":8,"name":"Similar","slug_url":"8--similar"}},
            {"media":{"id":8,"name":"Similar","slug_url":"8--similar"}},
            {"media":{"id":9,"name":"Same title","slug_url":"9--same","shikimori_href":"/animes/1"}}
        ]);
        let entries = parse_title_shelf(&current, "similar", Source::AnimeLib, &similar).unwrap();
        assert_eq!(entries.len(), 1);
        assert_eq!(entries[0].title.id, 8);
    }
}

fn title_of(source: Source, row: &Value) -> Option<Title> {
    let id = number(
        &row[if source == Source::Yummy {
            "anime_id"
        } else {
            "id"
        }],
    )
    .filter(|id| *id > 0 && *id < 1_000_000_000)?;
    let shiki = match source {
        Source::AnimeGo => return None,
        Source::AnimeLib => Regex::new(r"/animes/[a-zA-Z]?(\d+)")
            .ok()?
            .captures(row["shikimori_href"].as_str().unwrap_or_default())
            .and_then(|hit| hit[1].parse().ok()),
        Source::Shiki => Some(id),
        Source::Yummy => {
            let a = number(&row["remote_ids"]["shikimori_id"]).filter(|id| *id > 0);
            let b = number(&row["remote_ids"]["myanimelist_id"]).filter(|id| *id > 0);
            if a.zip(b).is_some_and(|(x, y)| x != y) {
                None
            } else {
                a.or(b)
            }
        }
        Source::Libria => number(&row["shikimori"]["id"])
            .filter(|id| *id > 0 && number(&row["mal"]["id"]).is_none_or(|second| second == *id)),
    };
    let (name, original, cover, year, kind, rating, age, synopsis) = match source {
        Source::AnimeGo => return None,
        Source::AnimeLib => (
            first(string(&row["rus_name"]), string(&row["name"])),
            string(&row["name"]),
            first(
                string(&row["cover"]["default"]),
                string(&row["cover"]["thumbnail"]),
            ),
            row["releaseDateString"].as_str().and_then(|s| {
                s.split_ascii_whitespace()
                    .find_map(|x| x.parse::<i64>().ok().filter(|n| (1900..=2100).contains(n)))
            }),
            string(&row["type"]["label"]),
            decimal(&row["rating"]["average"]),
            string(&row["ageRestriction"]["label"]),
            flat(&row["summary"]),
        ),
        Source::Shiki => (
            first(string(&row["russian"]), string(&row["name"])),
            string(&row["name"]),
            first(
                string(&row["image"]["original"]),
                string(&row["image"]["preview"]),
            ),
            row["aired_on"]
                .as_str()
                .and_then(|s| s.get(..4)?.parse().ok()),
            string(&row["kind"]),
            decimal(&row["score"]),
            string(&row["rating"]),
            string(&row["description"]),
        ),
        Source::Yummy => (
            string(&row["title"]),
            string(&row["original_title"]),
            first(
                string(&row["poster"]["big"]),
                first(
                    string(&row["poster"]["fullsize"]),
                    string(&row["poster"]["small"]),
                ),
            ),
            number(&row["year"]),
            string(&row["type"]["shortname"]),
            decimal(&row["rating"]["average"]),
            string(&row["min_age"]["title"]),
            string(&row["description"]),
        ),
        Source::Libria => (
            string(&row["name"]["main"]),
            string(&row["name"]["english"]),
            string(&row["poster"]["src"]),
            number(&row["year"]),
            string(&row["type"]["description"]),
            decimal(&row["shikimori"]["rating"]),
            string(&row["age_rating"]["label"]),
            string(&row["description"]),
        ),
    };
    let slug = if source == Source::AnimeLib {
        string(&row["slug_url"])
    } else {
        id.to_string()
    };
    if !valid_slug(&slug) || name.trim().is_empty() {
        return None;
    }
    let cover = https(
        &cover,
        match source {
            Source::Libria => "https://anilibria.top",
            Source::Shiki => SHIKI,
            Source::AnimeLib => ANIME,
            Source::Yummy => YUMMY,
            Source::AnimeGo => return None,
        },
    )
    .map(|u| u.to_string());
    let genres = rows(&row["genres"])
        .map(|v| {
            first(
                string(&v["title"]),
                first(string(&v["russian"]), string(&v["name"])),
            )
        })
        .filter(|v| !v.is_empty())
        .collect();
    Some(Title {
        source,
        id,
        slug,
        name,
        original,
        cover,
        shiki,
        year: year.filter(|date| *date > 0),
        kind,
        age,
        rating: rating.filter(|score| *score > 0.0),
        genres,
        synopsis,
    })
}
fn episodes_of(title: &Title, data: &Value) -> Vec<Episode> {
    let column = match title.source {
        Source::Shiki => &data["items"],
        _ => data,
    };
    let mut list = Vec::<Episode>::new();
    for row in rows(column) {
        let (id, number) = match title.source {
            Source::AnimeGo => continue,
            Source::AnimeLib => (string(&row["id"]), string(&row["number"])),
            Source::Libria => (string(&row["id"]), string(&row["ordinal"])),
            Source::Shiki => {
                if row["vkId"].as_str().is_none() {
                    continue;
                }
                let n = if data["isSerial"] == false {
                    1
                } else {
                    decimal(&row["episode"]).unwrap_or_default() as i64
                };
                if !(1..1024).contains(&n) {
                    continue;
                }
                (
                    (-1_002_000_000 - title.id * 1024 - n).to_string(),
                    n.to_string(),
                )
            }
            Source::Yummy => (
                number(&row["video_id"])
                    .map(|n| (-n).to_string())
                    .unwrap_or_default(),
                string(&row["number"]),
            ),
        };
        if id.is_empty() || number.is_empty() {
            continue;
        }
        if let Some(previous) = list.iter_mut().find(|ep| same_number(&ep.number, &number)) {
            if title.source == Source::Yummy
                && id.parse::<i64>().ok() > previous.id.parse::<i64>().ok()
            {
                previous.id = id;
            }
        } else {
            list.push(Episode {
                id,
                number,
                name: string(&row["name"]),
            });
        }
    }
    list.sort_by(|a, b| {
        a.number
            .parse::<f64>()
            .unwrap_or(f64::MAX)
            .total_cmp(&b.number.parse().unwrap_or(f64::MAX))
    });
    list
}
fn select_cvh(doc: &Value, number: &str, params: &HashMap<String, String>) -> Option<String> {
    let serial = doc["isSerial"].as_bool().unwrap_or(true);
    let list: Vec<_> = rows(&doc["items"])
        .filter(|row| {
            (if serial {
                same_number(number, &string(&row["episode"]))
            } else {
                same_number(number, "1")
            }) && params
                .get("season")
                .is_none_or(|season| *season == string(&row["season"]))
        })
        .collect();
    let code = params.get("dubbing_code").filter(|s| !s.trim().is_empty());
    let label = params
        .get("dubbing")
        .map(|s| s.trim_start_matches("Озвучка ").trim().to_lowercase());
    let studio = |row: &Value| string(&row["voiceStudio"]).to_lowercase();
    let mut matches: Vec<_> = list
        .iter()
        .copied()
        .filter(|row| code.is_some_and(|code| studio(row) == code.to_lowercase()))
        .collect();
    if matches.is_empty() {
        matches = list
            .into_iter()
            .filter(|row| {
                if let Some(label) = &label {
                    studio(row) == *label
                        || format!("{} {}", string(&row["voiceType"]), studio(row)).to_lowercase()
                            == *label
                } else {
                    code.is_none()
                }
            })
            .collect();
    }
    (matches.len() == 1)
        .then(|| string(&matches[0]["vkId"]))
        .filter(|s| !s.is_empty())
}
fn ok_streams(page: &str, embed: &Url) -> Result<BTreeMap<Quality, Vec<Stream>>> {
    let attributes = Regex::new(r#"(?i)\bdata-options\s*=\s*(?:"([^"]+)"|'([^']+)')"#)?;
    let mut groups = BTreeMap::new();
    for row in attributes.captures_iter(page) {
        let Some(value) = row.get(1).or_else(|| row.get(2)) else {
            continue;
        };
        let value = value
            .as_str()
            .replace("&quot;", "\"")
            .replace("&#34;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&");
        let Ok(options) = serde_json::from_str::<Value>(&value) else {
            continue;
        };
        let metadata = &options["flashvars"]["metadata"];
        let doc = if let Some(raw) = metadata.as_str() {
            serde_json::from_str::<Value>(raw).unwrap_or_default()
        } else {
            metadata.clone()
        };
        let failovers: Vec<_> = rows(&doc["failoverHosts"])
            .filter_map(Value::as_str)
            .filter(|host| inside(host, "okcdn.ru") || inside(host, "mycdn.me"))
            .take(3)
            .collect();
        let mut add_variant = |quality, address: &Value| {
            let Some(link) = https(&string(address), embed.as_str()).filter(permitted_stream)
            else {
                return;
            };
            for host in &failovers {
                let mut mirror = link.clone();
                if mirror.set_host(Some(host)).is_ok() {
                    insert_stream(
                        &mut groups,
                        Quality(quality),
                        Stream::new(mirror, Some(embed.as_str())),
                    );
                }
            }
            insert_stream(
                &mut groups,
                Quality(quality),
                Stream::new(link, Some(embed.as_str())),
            );
        };
        add_variant(0, &doc["hlsManifestUrl"]);
        for video in rows(&doc["videos"]) {
            let quality = number(&video["height"])
                .and_then(|height| u16::try_from(height).ok())
                .unwrap_or(match video["name"].as_str() {
                    Some("mobile") => 144,
                    Some("lowest") => 240,
                    Some("low") => 360,
                    Some("sd") => 480,
                    Some("hd") => 720,
                    Some("full") => 1080,
                    Some("quad") => 1440,
                    Some("ultra") => 2160,
                    _ => 0,
                });
            add_variant(quality, &video["url"]);
        }
    }
    ensure!(
        !groups.is_empty(),
        "OK Видео: открытый видеопоток недоступен"
    );
    Ok(groups)
}

fn normalized_player_page(text: &str) -> String {
    text.replace("\\/", "/")
        .replace("\\u0026", "&")
        .replace("&amp;", "&")
}

fn vk_host(host: &str) -> bool {
    ["vk.com", "vkvideo.ru", "vkvideo.com", "vk.ru"]
        .into_iter()
        .any(|d| inside(host, d))
}

fn vk_embed(page: &str, current: &Url) -> Result<Option<Url>> {
    if current.host_str().is_some_and(vk_host) {
        return Ok(None);
    }
    let embeds = Regex::new(r#"(?i)["']((?:https:)?//[^"'\s]+/video_ext\.php\?[^"']+)["']"#)?;
    Ok(embeds
        .captures_iter(page)
        .filter_map(|row| https(&row[1], current.as_str()))
        .find(|embed| embed.host_str().is_some_and(vk_host) && embed.path() == "/video_ext.php"))
}

fn vk_streams(page: &str, embed: &Url) -> Result<BTreeMap<Quality, Vec<Stream>>> {
    let fields = Regex::new(
        r#"(?i)["']?(url\d{3,4}|mp4_\d{3,4}|hls(?:_fmp4)?|dash)["']?\s*[:=]\s*["']([^"']+)["']"#,
    )?;
    let mut groups = BTreeMap::new();
    for row in fields.captures_iter(page) {
        let Some(stream) = https(&row[2], embed.as_str()).filter(permitted_stream) else {
            continue;
        };
        let height = row[1]
            .trim_start_matches("url")
            .trim_start_matches("mp4_")
            .parse()
            .unwrap_or(0);
        insert_stream(
            &mut groups,
            Quality(height),
            Stream::new(stream, Some(embed.as_str())),
        );
    }
    ensure!(
        !groups.is_empty(),
        "VK Видео: прямые ссылки недоступны для этого видео"
    );
    Ok(groups)
}

fn sibnet_streams(page: &str, embed: &Url) -> Result<BTreeMap<Quality, Vec<Stream>>> {
    let sources = Regex::new(r#"(?i)(?:\bsrc\s*:\s*|<source\b[^>]*\bsrc\s*=\s*)["']([^"']+)["']"#)?;
    let mut groups = BTreeMap::new();
    for row in sources.captures_iter(page) {
        if let Some(stream) =
            https(&row[1], embed.as_str()).filter(|url| permitted_stream(url) && media_path(url))
        {
            insert_stream(
                &mut groups,
                Quality::AUTO,
                Stream::new(stream, Some(embed.as_str())),
            );
        }
    }
    ensure!(
        !groups.is_empty(),
        "Sibnet: прямые ссылки недоступны для этого видео"
    );
    Ok(groups)
}

fn media_path(url: &Url) -> bool {
    let path = url.path().to_ascii_lowercase();
    [".m3u8", ".mpd", ".mp4", ".webm", ".mkv"]
        .iter()
        .any(|suffix| path.ends_with(suffix))
}

fn insert_stream(groups: &mut BTreeMap<Quality, Vec<Stream>>, quality: Quality, stream: Stream) {
    let items = groups.entry(quality).or_default();
    if !items
        .iter()
        .any(|item| item.url == stream.url && item.referer == stream.referer)
    {
        items.push(stream);
    }
}

// Public player metadata. Protocol reference in windows/src/licenses/YummyTV-NOTICE.
fn zedfilm_streams(page: &str, embed: &Url) -> Result<BTreeMap<Quality, Vec<Stream>>> {
    let pattern = Regex::new(r#"(?i)video_Init\(\s*["']([a-z0-9+/=]+)["']"#)?;
    let fields = pattern
        .captures(page)
        .context("Zedfilm: отсутствуют данные плеера")?;
    let payload: Value = serde_json::from_slice(&STANDARD.decode(&fields[1])?)?;
    let base = "https://hlamer.ru/";
    let mut groups = BTreeMap::new();
    for field in ["url", "url2"] {
        let raw = string(&payload[field])
            .replace("\\/", "/")
            .replace("&amp;", "&");
        let parent = if raw.starts_with('/') && !raw.starts_with("//") {
            base
        } else {
            embed.as_str()
        };
        if let Some(url) =
            https(&raw, parent).filter(|url| permitted_stream(url) && media_path(url))
        {
            insert_stream(
                &mut groups,
                Quality::AUTO,
                Stream::new(url, Some(embed.as_str())),
            );
        }
    }
    Ok(groups)
}

fn quality_map(
    doc: &Value,
    keys: &[(&str, u16)],
    referer: Option<&str>,
    base: &str,
) -> BTreeMap<Quality, Vec<Stream>> {
    let mut result = BTreeMap::new();
    for (field, height) in keys {
        if let Some(url) = https(&string(&doc[*field]), base).filter(permitted_stream) {
            insert_stream(&mut result, Quality(*height), Stream::new(url, referer));
        }
    }
    result
}
fn animelib_segments(doc: &Value) -> Vec<Segment> {
    fn seconds(value: &Value) -> Option<f64> {
        decimal(value).or_else(|| {
            value.as_str()?.split(':').try_fold(0.0, |time, value| {
                Some(time * 60.0 + value.parse::<f64>().ok()?)
            })
        })
    }
    let segment = |name: &str, doc: &Value| {
        let from = seconds(&doc["from"]).or_else(|| seconds(&doc["start"]))?;
        let to = seconds(&doc["to"]).or_else(|| seconds(&doc["end"]))?;
        let opening = match name.to_ascii_lowercase().as_str() {
            "opening" | "op" | "intro" => true,
            "ending" | "ed" | "outro" => false,
            _ => return None,
        };
        (from >= 0.0 && to > from && to.is_finite()).then_some(Segment { opening, from, to })
    };
    if let Some(fields) = doc.as_object() {
        fields
            .iter()
            .filter_map(|(name, row)| segment(name, row))
            .collect()
    } else {
        rows(doc)
            .filter_map(|row| segment(row["type"].as_str().or(row["name"].as_str())?, row))
            .collect()
    }
}
fn markers(doc: &Value) -> Vec<Segment> {
    ["opening", "ending"]
        .into_iter()
        .filter_map(|name| {
            let row = &doc[name];
            let from = decimal(&row["start"])
                .or_else(|| decimal(&row["time"]))
                .or_else(|| decimal(&row[0]))?;
            let to = decimal(&row["stop"])
                .or_else(|| decimal(&row["length"]).map(|n| n + from))
                .or_else(|| decimal(&row[1]))?;
            (from >= 0.0 && to > from).then_some(Segment {
                opening: name == "opening",
                from,
                to,
            })
        })
        .collect()
}
pub fn same_title(a: &Title, b: &Title) -> bool {
    if a.shiki.is_none() || a.shiki != b.shiki || a.year.zip(b.year).is_some_and(|(a, b)| a != b) {
        return false;
    }
    let norm = |s: &str| match s.to_lowercase().as_str() {
        "тв" | "tv" | "tv сериал" | "сериал" => "tv",
        "movie" | "фильм" => "movie",
        "ova" => "ova",
        "ona" => "ona",
        "спешл" | "special" | "tv_special" => "special",
        _ => "",
    };
    let x = norm(&a.kind);
    let y = norm(&b.kind);
    x.is_empty() || y.is_empty() || x == y
}
