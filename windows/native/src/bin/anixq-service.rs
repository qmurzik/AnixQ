#[cfg(windows)]
use anixq::pairing::Pairing;
use anixq::{
    catalog::{Accounts, CatalogOptions, CatalogSort, Episode, Services, Source, Title},
    identity::{self, Identity, Live},
    library::{self, Bookmark, Library, PinnedTitle, PlaybackPreference, Progress, now},
    playback::{Choice, Quality, probe_mirrors, rank_mirrors, select_quality},
    remote::Remote,
    sync,
};
use anyhow::{Context, Result, bail, ensure};
use base64::{Engine, engine::general_purpose::STANDARD};
use serde::de::DeserializeOwned;
use serde_json::{Value, json};
use std::collections::BTreeMap;
use std::io::{BufRead, Write};
use std::path::PathBuf;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, mpsc};

type Output = Mutex<std::io::Stdout>;
struct EpisodeChoices {
    title: Title,
    episode: Episode,
    choices: Vec<Choice>,
}

struct State {
    accounts: Mutex<Accounts>,
    library: Mutex<Library>,
    services: Mutex<Services>,
    choices: Mutex<BTreeMap<u64, EpisodeChoices>>,
    pair: Mutex<Option<Arc<AtomicBool>>>,
    remote: Mutex<Option<Remote>>,
    live: Mutex<Option<Live>>,
    id_remote: AtomicBool,
    library_path: Mutex<PathBuf>,
    transition: Mutex<()>,
    output: Output,
    directory: PathBuf,
    syncing: AtomicBool,
}

fn emit(output: &Output, message: Value) {
    let mut output = output.lock().unwrap();
    let _ = serde_json::to_writer(&mut *output, &message);
    let _ = output.write_all(b"\n");
    let _ = output.flush();
}

fn field<T: DeserializeOwned>(args: &Value, key: &str) -> Result<T> {
    serde_json::from_value(args[key].clone()).with_context(|| format!("Некорректное поле {key}"))
}

fn cover_url(title: &Title) -> Option<&str> {
    title.cover.as_deref()
}

fn visible_title(title: &Title) -> Value {
    let mut value = serde_json::to_value(title).expect("serializable title");
    value["key"] = json!(title.key());
    value["provider"] = json!(title.source.label());
    value["cover"] = json!(cover_url(title));
    value["url"] = match title.source {
        Source::AnimeLib => json!(format!("https://anilib.me/ru/anime/{}", title.slug)),
        Source::Shiki => json!(format!("https://shikimori.io/animes/{}", title.id)),
        _ => Value::Null,
    };
    value
}

fn public_choice(choice: &Choice, index: usize) -> Value {
    json!({ "index": index, "id": choice.id, "source": choice.source.wire(),
        "provider": choice.source.label(), "balancer": choice.balancer, "dub": choice.dub,
        "syncTeam": choice.sync_team, "direct": !choice.groups.is_empty() })
}

fn qr_png(uri: &str) -> Result<String> {
    let code = qrcode::QrCode::new(uri.as_bytes())?;
    let scale = 6;
    let width = (code.width() + 8) * scale;
    let mut pixels = vec![255; width * width];
    for y in 0..code.width() {
        for x in 0..code.width() {
            if code[(x, y)] == qrcode::Color::Dark {
                let left = (x + 4) * scale;
                for line in (y + 4) * scale..(y + 5) * scale {
                    pixels[line * width + left..line * width + left + scale].fill(0);
                }
            }
        }
    }
    let mut image = Vec::new();
    let mut encoder = png::Encoder::new(&mut image, width as u32, width as u32);
    encoder.set_color(png::ColorType::Grayscale);
    encoder.write_header()?.write_image_data(&pixels)?;
    Ok(format!("data:image/png;base64,{}", STANDARD.encode(image)))
}

impl State {
    fn new(directory: PathBuf) -> Result<Self> {
        std::fs::create_dir_all(&directory)?;
        let accounts = library::load_accounts(&directory.join("accounts.dpapi"))?;
        let services = Services::new(accounts.clone())?;
        let library_path = match accounts.anixq_id.as_ref() {
            Some(id) => id.path(&directory)?,
            None => directory.join("library.json"),
        };
        let library = Library::load(&library_path);
        Ok(Self {
            accounts: Mutex::new(accounts),
            library: Mutex::new(library),
            services: Mutex::new(services),
            choices: Mutex::new(BTreeMap::new()),
            pair: Mutex::new(None),
            remote: Mutex::new(None),
            live: Mutex::new(None),
            id_remote: AtomicBool::new(false),
            library_path: Mutex::new(library_path),
            transition: Mutex::new(()),
            output: Mutex::new(std::io::stdout()),
            directory,
            syncing: AtomicBool::new(false),
        })
    }

    fn snapshot(&self) -> Value {
        let library = self.library.lock().unwrap();
        let progress_row = |p: &Progress| {
            json!({"title":visible_title(&p.title),"episode":p.episode,"position":p.seconds,
                "duration":p.duration,"finished":p.completed,"at":p.at})
        };
        let recent: Vec<_> = library.recent().into_iter().map(progress_row).collect();
        let hidden: Vec<_> = library
            .hidden_history()
            .into_iter()
            .map(progress_row)
            .collect();
        let pins: Vec<_> = library
            .pinned_titles
            .values()
            .map(|pin| json!({"title":visible_title(&pin.title),"at":pin.at}))
            .collect();
        let bookmarks: Vec<_> = library
            .bookmarks
            .values()
            .filter(|b| b.status.is_some())
            .map(|b| json!({"title": visible_title(&b.title), "status": b.status,"at":b.at}))
            .collect();
        json!({"recent":recent,"bookmarks":bookmarks,"pins":pins,"hidden":hidden,
            "volume":library.volume.unwrap_or(80.0),"quality":library.quality.unwrap_or(0),
            "source":library.source.wire(),"autoSkipOpening":library.auto_skip_opening})
    }

    fn accounts_status(&self) -> Value {
        let accounts = self.accounts.lock().unwrap();
        json!({"github":accounts.github.is_some(),"animelib":accounts.animelib.is_some(),
            "shiki":accounts.shiki.is_some(),"yummy":accounts.yummy.is_some(),
            "id":accounts.anixq_id.is_some(),"idName":accounts.anixq_id.as_ref().map(|id|id.username.clone()),"idSession":accounts.anixq_id.as_ref().map(|id|id.session_id.clone()),"idAvailable":identity::available()})
    }

    fn save_library(&self, library: &Library) -> Result<()> {
        library.save(&self.library_path.lock().unwrap())
    }
    fn start_live(state: &Arc<State>) {
        let id = state.accounts.lock().unwrap().anixq_id.clone();
        let mut live = state.live.lock().unwrap();
        if let Some(id) = id.filter(|_| identity::available()) {
            let weak = Arc::downgrade(state);
            let expected = id.clone();
            *live = Some(Live::start(id, move |event| {
                if let Some(state) = weak.upgrade() {
                    let valid = state
                        .accounts
                        .lock()
                        .unwrap()
                        .anixq_id
                        .as_ref()
                        .is_some_and(|active| active.same_session(&expected));
                    if valid {
                        emit(&state.output, event);
                    }
                }
            }));
        } else {
            live.take();
        }
    }
    fn id_login(state: &Arc<State>, args: &Value, register: bool, recover: bool) -> Result<Value> {
        let _transition = state.transition.lock().unwrap();
        let old = state.accounts.lock().unwrap().clone();
        ensure!(
            old.anixq_id.is_none(),
            "Сначала выйдите из текущего AnixQ ID."
        );
        // Old provider pairing must not finish while changing identity.
        if let Some(pair) = state.pair.lock().unwrap().take() {
            pair.store(true, Ordering::Release);
        }
        let username = field::<String>(args, "username")?;
        let password = field::<String>(args, "password")?;
        let migrate = args["migrate"] == true;
        let recovery_code = if recover {
            Some(field::<String>(args, "recoveryCode")?)
        } else {
            None
        };
        let (id, recovery) =
            Identity::sign_in(&username, &password, register, recovery_code.as_deref())?;
        let result = (|| -> Result<Value> {
            let path = id.path(&state.directory)?;
            let guest = state.library.lock().unwrap().clone();
            let mut candidate = if path.exists() {
                Library::load(&path)
            } else if migrate {
                guest.clone()
            } else {
                Library::default()
            };
            let legacy = if migrate {
                old.github
                    .as_ref()
                    .map(sync::legacy_snapshot)
                    .transpose()?
                    .flatten()
            } else {
                None
            };
            let imported = if migrate {
                Some(match legacy {
                    Some(doc) => sync::merge(&doc, &sync::export(&guest)),
                    None => sync::export(&guest),
                })
            } else {
                None
            };
            let doc = id.exchange(&candidate, imported.as_ref())?;
            sync::import(&doc, &mut candidate);
            // Source-specific and local state are retained in the untouched guest
            // library; add changes made locally during the initial HTTP exchange too.
            let mut library = state.library.lock().unwrap();
            if migrate {
                sync::import(&sync::export(&library), &mut candidate);
            }
            candidate.save(&path)?;
            {
                let mut accounts = state.accounts.lock().unwrap();
                ensure!(accounts.anixq_id.is_none(), "Аккаунт изменился.");
                let mut next = accounts.clone();
                next.anixq_id = Some(id.clone());
                library::save_accounts(&state.directory.join("accounts.dpapi"), &next)?;
                *accounts = next;
            }
            *state.library_path.lock().unwrap() = path;
            *library = candidate;
            drop(library);
            state.remote.lock().unwrap().take();
            state.id_remote.store(false, Ordering::Release);
            Self::start_live(state);
            Ok(
                json!({"accounts":state.accounts_status(),"library":state.snapshot(),"recoveryCode":recovery.clone(),"migrated":migrate}),
            )
        })();
        match result {
            Ok(value) => Ok(value),
            Err(error) => {
                let _ = id.logout();
                // Registration was accepted even if importing the library failed.
                if let Some(code) = recovery {
                    return Ok(
                        json!({"error":format!("Аккаунт {}. Перенос не завершён: {error}",if recover{"восстановлен"}else{"создан"}),"recoveryCode":code}),
                    );
                }
                Err(error)
            }
        }
    }
    fn id_logout(state: &Arc<State>) -> Result<Value> {
        let _transition = state.transition.lock().unwrap();
        let id = state
            .accounts
            .lock()
            .unwrap()
            .anixq_id
            .clone()
            .context("Нет входа в AnixQ ID")?;
        id.logout()?;
        let mut library = state.library.lock().unwrap();
        state.save_library(&library)?;
        {
            let mut accounts = state.accounts.lock().unwrap();
            let mut next = accounts.clone();
            next.anixq_id = None;
            library::save_accounts(&state.directory.join("accounts.dpapi"), &next)?;
            *accounts = next;
        }
        let path = state.directory.join("library.json");
        *library = Library::load(&path);
        *state.library_path.lock().unwrap() = path;
        drop(library);
        state.id_remote.store(false, Ordering::Release);
        state.live.lock().unwrap().take();
        state.remote.lock().unwrap().take();
        Ok(json!({"accounts":state.accounts_status(),"library":state.snapshot()}))
    }

    fn settings_pair(state: &Arc<Self>) -> Result<Value> {
        ensure!(
            state.accounts.lock().unwrap().anixq_id.is_none(),
            "Для AnixQ ID используйте подтверждение кода."
        );
        #[cfg(not(windows))]
        {
            let _ = state;
            bail!("Сопряжение по QR доступно в сборке Windows.");
        }
        #[cfg(windows)]
        {
            let pair = Pairing::new()?;
            let qr = qr_png(&pair.uri)?;
            {
                let mut active = state.pair.lock().unwrap();
                if let Some(old) = active.replace(pair.cancelled.clone()) {
                    old.store(true, Ordering::Relaxed);
                }
            }
            let state = Arc::clone(state);
            std::thread::spawn(move || {
                let old = state.accounts.lock().unwrap().clone();
                let result = pair.receive(old, &state.directory.join("accounts.dpapi"), |status| {
                    if !pair.cancelled.load(Ordering::Relaxed) {
                        emit(&state.output, json!({"event":"pair","message":status}));
                    }
                });
                if pair.cancelled.load(Ordering::Relaxed) {
                    return;
                }
                match result {
                    Ok(accounts) => {
                        if let Ok(services) = Services::new(accounts.clone()) {
                            *state.services.lock().unwrap() = services;
                            *state.accounts.lock().unwrap() = accounts;
                            emit(
                                &state.output,
                                json!({"event":"accounts","data": state.accounts_status()}),
                            );
                        }
                    }
                    Err(error) => emit(
                        &state.output,
                        json!({"event":"pair","message":error.to_string()}),
                    ),
                }
            });
            Ok(json!({"image": qr}))
        }
    }

    fn request(state: &Arc<Self>, id: u64, method: &str, args: &Value) -> Result<Value> {
        match method {
            "init" => {
                return Ok(json!({"library":state.snapshot(), "accounts":state.accounts_status()}));
            }
            "library" => return Ok(state.snapshot()),
            "idRegister" | "idLogin" | "idRecover" => {
                return Self::id_login(state, args, method == "idRegister", method == "idRecover");
            }
            "idLogout" => return Self::id_logout(state),
            "idSessions" | "idRevoke" => {
                let id = state
                    .accounts
                    .lock()
                    .unwrap()
                    .anixq_id
                    .clone()
                    .context("Войдите в AnixQ ID.")?;
                if method == "idSessions" {
                    return id.sessions();
                }
                id.revoke(&field::<String>(args, "sessionId")?)?;
                return id.sessions();
            }
            "idProviders" => {
                let id = state
                    .accounts
                    .lock()
                    .unwrap()
                    .anixq_id
                    .clone()
                    .context("Войдите в AnixQ ID.")?;
                return id.providers();
            }
            "idPairInspect" | "idPairConfirm" => {
                let id = state
                    .accounts
                    .lock()
                    .unwrap()
                    .anixq_id
                    .clone()
                    .context("Войдите в AnixQ ID.")?;
                let code = field::<String>(args, "code")?;
                if method == "idPairInspect" {
                    return id.pair_inspect(&code);
                }
                id.pair_confirm(&code)?;
                return Ok(json!({"ok":true}));
            }
            "pair" => return Self::settings_pair(state),
            "remoteStart" => {
                if let Some(id) = state.accounts.lock().unwrap().anixq_id.clone() {
                    ensure!(
                        args["mode"] != "local",
                        "В аккаунте AnixQ ID выберите интернет-пульт."
                    );
                    let live = state.live.lock().unwrap();
                    let live = live.as_ref().context("Нет соединения AnixQ ID")?;
                    state.remote.lock().unwrap().take();
                    state.id_remote.store(true, Ordering::Release);
                    live.remote(true);
                    let url = format!(
                        "https://qmurzik.github.io/AnixQ/remote/#target={}",
                        id.session_id
                    );
                    return Ok(json!({"qr":qr_png(&url)?,"url":url}));
                }
                let weak = Arc::downgrade(state);
                let mut slot = state.remote.lock().unwrap();
                let command = move |cmd: &str| {
                    if let Some(state) = weak.upgrade() {
                        emit(&state.output, json!({"event":"remote","command":cmd}));
                    }
                };
                let remote = if args["mode"] == "internet" {
                    Remote::internet(command)?
                } else {
                    Remote::start(field::<String>(args, "address")?.parse()?, command)?
                };
                let result = json!({"qr":qr_png(&remote.url)?,"url":remote.url});
                *slot = Some(remote);
                return Ok(result);
            }
            "remoteStop" => {
                state.id_remote.store(false, Ordering::Release);
                if let Some(live) = state.live.lock().unwrap().as_ref() {
                    live.remote(false);
                }
                state.remote.lock().unwrap().take();
                return Ok(Value::Null);
            }
            "remoteState" => {
                if state.accounts.lock().unwrap().anixq_id.is_some() {
                    let active = state.id_remote.load(Ordering::Acquire);
                    let live = state.live.lock().unwrap();
                    if active {
                        if let Some(live) = live.as_ref() {
                            live.update(args.clone());
                        }
                    }
                    return Ok(
                        json!({"active":active,"online":live.as_ref().is_some_and(Live::online)}),
                    );
                }
                let slot = state.remote.lock().unwrap();
                let active = slot
                    .as_ref()
                    .is_some_and(|remote| remote.update(args.clone()));
                return Ok(
                    json!({"active":active,"online":slot.as_ref().is_some_and(Remote::online)}),
                );
            }
            "cancelPair" => {
                if let Some(pair) = state.pair.lock().unwrap().take() {
                    pair.store(true, Ordering::Relaxed);
                }
                return Ok(Value::Null);
            }
            "source" => {
                let mut library = state.library.lock().unwrap();
                library.source = field(args, "source")?;
                state.save_library(&library)?;
                return Ok(Value::Null);
            }
            "rememberPlayback" | "autoSkipOpening" => {
                let mut library = state.library.lock().unwrap();
                if method == "rememberPlayback" {
                    let title: Title = field(args, "title")?;
                    let entry: PlaybackPreference = field(args, "preference")?;
                    let key = title.key();
                    if library.playback_preferences.get(&key) == Some(&entry) {
                        return Ok(Value::Null);
                    }
                    library.playback_preferences.insert(key, entry);
                } else {
                    library.auto_skip_opening = field(args, "enabled")?;
                }
                state.save_library(&library)?;
                return Ok(Value::Null);
            }
            "record" | "bookmark" | "hideHistory" | "restoreHistory" | "pinTitle" => {
                let title: Title = field(args, "title")?;
                let mut library = state.library.lock().unwrap();
                if method == "record" {
                    library.save_position(Progress {
                        title,
                        episode: field(args, "episode")?,
                        seconds: field(args, "seconds")?,
                        duration: field(args, "duration")?,
                        dub: field(args, "dub")?,
                        team_id: field(args, "team")?,
                        completed: field(args, "completed")?,
                        at: now(),
                    });
                    if let Some(volume) = args["volume"].as_f64() {
                        library.volume = Some(volume.clamp(0.0, 100.0));
                    }
                    if let Some(quality) = args["quality"].as_u64() {
                        library.quality = u16::try_from(quality).ok();
                    }
                } else if method == "hideHistory" {
                    library.hidden.insert(title.key(), now());
                } else if method == "restoreHistory" {
                    library.restored_history.insert(title.key(), now());
                } else if method == "pinTitle" {
                    if field(args, "enabled")? {
                        library
                            .pinned_titles
                            .insert(title.key(), PinnedTitle { title, at: now() });
                    } else {
                        library.pinned_titles.remove(&title.key());
                    }
                } else {
                    let status = field(args, "status")?;
                    library.bookmarks.insert(
                        title.key(),
                        Bookmark {
                            title,
                            status,
                            at: now(),
                        },
                    );
                }
                state.save_library(&library)?;
                drop(library);
                return Ok(if method != "record" {
                    state.snapshot()
                } else {
                    Value::Null
                });
            }
            "sync" => {
                if state.syncing.swap(true, Ordering::AcqRel) {
                    return Ok(Value::Null);
                }
                struct Reset<'a>(&'a AtomicBool);
                impl Drop for Reset<'_> {
                    fn drop(&mut self) {
                        self.0.store(false, Ordering::Release);
                    }
                }
                let _reset = Reset(&state.syncing);
                let _transition = state.transition.lock().unwrap();
                let id = state.accounts.lock().unwrap().anixq_id.clone();
                if let Some(id) = id {
                    let local = state.library.lock().unwrap().clone();
                    let document = id.exchange(&local, None)?;
                    let mut library = state.library.lock().unwrap();
                    sync::import(&document, &mut library);
                    state.save_library(&library)?;
                    drop(library);
                    return Ok(state.snapshot());
                }
                let Some(account) = state.accounts.lock().unwrap().github.clone() else {
                    return Ok(Value::Null);
                };
                let library = state.library.lock().unwrap().clone();
                let (account, document) = sync::exchange(&account, &library)?;
                {
                    let mut accounts = state.accounts.lock().unwrap();
                    if !accounts
                        .github
                        .as_ref()
                        .is_some_and(|active| active.token == account.token)
                    {
                        return Ok(Value::Null);
                    }
                    accounts.github = Some(account);
                    library::save_accounts(&state.directory.join("accounts.dpapi"), &accounts)?;
                }
                let mut library = state.library.lock().unwrap();
                sync::import(&document, &mut library);
                state.save_library(&library)?;
                drop(library);
                return Ok(state.snapshot());
            }
            _ => {}
        }

        let services = state.services.lock().unwrap().clone();
        match method {
            "publicVideo" => {
                let address: String = field(args, "address")?;
                let groups = services.public_video(&address).map_err(|error| {
                    if let Some(network) = error.downcast_ref::<reqwest::Error>() {
                        if let Some(status) = network.status() {
                            return anyhow::anyhow!(
                                "Видеохостинг ответил HTTP {}.",
                                status.as_u16()
                            );
                        }
                        return anyhow::anyhow!("Не удалось подключиться к видеохостингу.");
                    }
                    error
                })?;
                let preferred_host = groups.iter().next_back().and_then(|(_, streams)| {
                    let (ordered, reachable) = probe_mirrors(streams.clone());
                    reachable.then(|| ordered[0].label().to_owned())
                });
                let variants: Vec<_> = groups
                    .into_iter()
                    .rev()
                    .filter_map(|(quality, mut streams)| {
                        if let Some(index) = streams.iter().position(|stream| Some(stream.label()) == preferred_host.as_deref()) {
                            streams[..=index].rotate_right(1);
                        }
                        let first = streams.first()?;
                        let mirrors: Vec<_> = streams.iter().map(|stream| {
                            json!({"host":stream.label(),"url":stream.url.as_str(),"referer":stream.referer})
                        }).collect();
                        Some(json!({"label":quality.to_string(),"value":quality.0,"host":first.label(),"url":first.url.as_str(),"referer":first.referer,"mirrors":mirrors}))
                    })
                    .collect();
                Ok(json!(variants))
            }
            "catalog" => {
                let source: Source = field(args, "source")?;
                let search = args["search"].as_str().unwrap_or("").trim();
                ensure!(search.chars().count() <= 150, "Слишком длинный запрос.");
                let page = args["page"].as_u64().unwrap_or(1).clamp(1, 1000) as usize;
                let sort = match args["sort"].as_str().unwrap_or("") {
                    "rating" => CatalogSort::Rating,
                    "new" => CatalogSort::Newest,
                    "updates" => CatalogSort::Updated,
                    _ => CatalogSort::Popular,
                };
                let status = args["status"]
                    .as_u64()
                    .filter(|n| (1..=3).contains(n))
                    .map(|n| n as u8);
                let kind = args["kind"]
                    .as_u64()
                    .filter(|n| (16..=21).contains(n))
                    .map(|n| n as u8);
                let titles =
                    services.browse(source, search, page, CatalogOptions { sort, status, kind })?;
                Ok(json!(titles.iter().map(visible_title).collect::<Vec<_>>()))
            }
            "shikiList" => services.shiki_list(field::<u32>(args, "page")?.clamp(1, 50)),
            "shikiStatus" => {
                services.shiki_status(field(args, "id")?, &field::<String>(args, "status")?)
            }
            "titleShelf" => {
                let items = services
                    .title_shelf(&field(args, "title")?, &field::<String>(args, "shelf")?)?;
                Ok(json!(
                    items
                        .iter()
                        .map(|entry| json!({
                            "title": visible_title(&entry.title), "relation": entry.relation
                        }))
                        .collect::<Vec<_>>()
                ))
            }
            "shelfTitle" => Ok(visible_title(
                &services.prefer_anime_lib(field(args, "title")?),
            )),
            "detail" => {
                let title = services.detail_with_fallback(field(args, "title")?)?;
                let library = state.library.lock().unwrap();
                let progress: Vec<_> = title
                    .episodes
                    .iter()
                    .map(|e| {
                        let saved = library.position(&title.title, e);
                        json!({"id":e.id,"name":e.name,"number":e.number,
                        "position":saved.map(|p| p.seconds).unwrap_or_default(),
                        "duration":saved.map(|p| p.duration).unwrap_or_default(),
                        "finished":saved.is_some_and(|p|p.completed),
                        "dub":saved.map(|p|p.dub.as_str()).unwrap_or_default()})
                    })
                    .collect();
                let bookmark = library
                    .bookmarks
                    .get(&title.title.key())
                    .and_then(|b| b.status);
                Ok(
                    json!({"title":visible_title(&title.title),"episodes":progress,"issue":title.issue,"bookmark":bookmark}),
                )
            }
            "skipTimes" => {
                let title: Title = field(args, "title")?;
                let ep: Episode = field(args, "episode")?;
                let document = services.skip_times(&title, &ep)?;
                Ok(skip_markers(&document))
            }
            "choices" => {
                let title: Title = field(args, "title")?;
                let episode: Episode = field(args, "episode")?;
                let preference = state
                    .library
                    .lock()
                    .unwrap()
                    .playback_preferences
                    .get(&title.key())
                    .cloned();
                {
                    let mut cache = state.choices.lock().unwrap();
                    if cache.len() >= 16 {
                        cache.pop_first();
                    }
                    cache.insert(
                        id,
                        EpisodeChoices {
                            title: title.clone(),
                            episode: episode.clone(),
                            choices: Vec::new(),
                        },
                    );
                }
                let state = Arc::clone(state);
                std::thread::spawn(move || {
                    std::thread::scope(|scope| {
                        scope.spawn(|| match services.choices(&title, &episode) {
                            Ok(items) => add_choices(&state, id, items),
                            Err(error) => emit(
                                &state.output,
                                json!({"event":"choicesIssue","group":id,"data":error.to_string()}),
                            ),
                        });
                        services.other_choices(&title, &episode, |items| {
                            add_choices(&state, id, items)
                        });
                    });
                    emit(&state.output, json!({"event":"choicesDone","group":id}));
                });
                Ok(json!({"group":id,"items":[],"preference":preference}))
            }
            "resolve" => {
                let group: u64 = field(args, "group")?;
                let index: usize = field(args, "index")?;
                let quality: u16 = field(args, "quality")?;
                let (title, episode, choice) = {
                    let choices = state.choices.lock().unwrap();
                    let entry = choices.get(&group).context("Список источников устарел")?;
                    (
                        entry.title.clone(),
                        entry.episode.clone(),
                        entry
                            .choices
                            .get(index)
                            .context("Озвучка недоступна")?
                            .clone(),
                    )
                };
                let resolved = services
                    .resolve(&choice, &episode, &title)
                    .map_err(|error| {
                        let Some(network) = error.downcast_ref::<reqwest::Error>() else {
                            return error;
                        };
                        if let Some(status) = network.status() {
                            anyhow::anyhow!("{} ответил HTTP {}.", choice.balancer, status.as_u16())
                        } else if network.is_timeout() {
                            anyhow::anyhow!("{} не ответил вовремя.", choice.balancer)
                        } else {
                            anyhow::anyhow!("Не удалось подключиться к {}.", choice.balancer)
                        }
                    })?;
                let preferred = if quality == 0 && !resolved.groups.contains_key(&Quality::AUTO) {
                    resolved
                        .groups
                        .keys()
                        .next_back()
                        .copied()
                        .unwrap_or_default()
                } else {
                    Quality(quality)
                };
                let selected =
                    select_quality(preferred, &resolved.groups).context("Видеопоток недоступен")?;
                let urls = resolved.groups[&selected].clone();
                let (mirrors, reachable) = if args["race"] == true {
                    probe_mirrors(urls)
                } else {
                    (rank_mirrors(urls), false)
                };
                let streams: Vec<_> = mirrors
                    .iter()
                    .map(|s| json!({"url":s.url.as_str(),"host":s.label(),"referer":s.referer}))
                    .collect();
                let qualities: Vec<_> = resolved
                    .groups
                    .keys()
                    .map(|q| json!({"value":q.0,"label":q.to_string()}))
                    .collect();
                let subtitles: Vec<_> = resolved
                    .subtitles
                    .iter()
                    .map(|(name, url)| json!({"name":name,"url":url.as_str()}))
                    .collect();
                let segments: Vec<_> = resolved
                    .segments
                    .iter()
                    .map(|s| json!({"opening":s.opening,"from":s.from,"to":s.to}))
                    .collect();
                Ok(
                    json!({"mirrors":streams,"reachable":reachable,"selected":selected.0,"qualities":qualities,"subtitles":subtitles,"segments":segments}),
                )
            }
            _ => bail!("Неизвестная команда"),
        }
    }
}

fn same_choice(left: &Choice, right: &Choice) -> bool {
    left.source == right.source
        && left.balancer == right.balancer
        && left.dub == right.dub
        && left.id == right.id
        && left.resolver == right.resolver
}

fn add_choices(state: &State, group: u64, choices: Vec<Choice>) {
    let mut cache = state.choices.lock().unwrap();
    let Some(entry) = cache.get_mut(&group) else {
        return;
    };
    let mut added = Vec::new();
    for choice in choices {
        if entry.choices.iter().any(|old| same_choice(old, &choice)) {
            continue;
        }
        added.push(public_choice(&choice, entry.choices.len()));
        entry.choices.push(choice);
    }
    if !added.is_empty() {
        emit(
            &state.output,
            json!({"event":"choices","group":group,"data":added}),
        );
    }
}

fn skip_markers(document: &Value) -> Value {
    let markers: Vec<_> = document["results"].as_array().into_iter().flatten().filter_map(|row| {
        let opening = match row["skipType"].as_str()? { "op" => true, "ed" => false, _ => return None };
        let from = row["interval"]["startTime"].as_f64()?;
        let to = row["interval"]["endTime"].as_f64()?;
        if from < 0.0 || !(5.0..=240.0).contains(&(to - from)) { return None; }
        Some(json!({"opening": opening, "from": from, "to": to, "duration": row["episodeLength"].as_f64()}))
    }).collect();
    json!(markers)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn identical_provider_ids_do_not_collapse_different_balancers() {
        let aksor = Choice::deferred(
            Source::Yummy,
            "same-id".into(),
            "Aksor",
            "StudioBand".into(),
            "https://example.com/episode".parse().unwrap(),
            vec![],
        );
        let mut cvh = aksor.clone();
        cvh.balancer = "CVH".into();
        assert!(!same_choice(&aksor, &cvh));
        assert!(same_choice(&aksor, &aksor.clone()));
    }

    #[test]
    fn only_valid_intro_and_ending_intervals_are_returned() {
        let result = skip_markers(&json!({"results":[
            {"skipType":"op","interval":{"startTime":12,"endTime":98},"episodeLength":1400},
            {"skipType":"ed","interval":{"startTime":300,"endTime":20}},
            {"skipType":"recap","interval":{"startTime":0,"endTime":80}}
        ]}));
        assert_eq!(
            result,
            json!([{"opening":true,"from":12.0,"to":98.0,"duration":1400.0}])
        );
    }
}

fn respond(state: &Arc<State>, command: &Value) {
    let id = command["id"].as_u64().unwrap_or_default();
    let method = command["method"].as_str().unwrap_or("");
    let response = State::request(state, id, method, &command["args"]);
    emit(
        &state.output,
        match response {
            Ok(data) => json!({"id": id, "data": data}),
            Err(error) => json!({"id": id, "error": error.to_string()}),
        },
    );
}

fn main() -> Result<()> {
    let directory = if cfg!(windows) {
        library::data_dir()?
    } else {
        std::env::args_os()
            .nth(1)
            .map(PathBuf::from)
            .context("Укажите рабочий каталог")?
    };
    let state = Arc::new(State::new(directory)?);
    State::start_live(&state);
    // Slow stream probes must not starve navigation, synchronization or the phone remote.
    let start_workers = |count, capacity| {
        let (writer, queue) = mpsc::sync_channel::<Value>(capacity);
        let queue = Arc::new(Mutex::new(queue));
        for _ in 0..count {
            let state = Arc::clone(&state);
            let queue = Arc::clone(&queue);
            std::thread::spawn(move || {
                loop {
                    let next = queue.lock().unwrap().recv();
                    let Ok(command) = next else { break };
                    respond(&state, &command);
                }
            });
        }
        writer
    };
    let writer = start_workers(4, 24);
    let resolve_writer = start_workers(3, 10);
    for line in std::io::stdin().lock().lines() {
        let line = line?;
        if line.len() > 262_144 {
            continue;
        }
        let Ok(value) = serde_json::from_str::<Value>(&line) else {
            continue;
        };
        let id = value["id"].as_u64().unwrap_or_default();
        if matches!(
            value["method"].as_str(),
            Some(
                "record"
                    | "source"
                    | "bookmark"
                    | "hideHistory"
                    | "restoreHistory"
                    | "pinTitle"
                    | "rememberPlayback"
                    | "autoSkipOpening"
                    | "remoteState"
            )
        ) {
            respond(&state, &value);
            continue;
        }
        let queue = if value["method"] == "resolve" {
            &resolve_writer
        } else {
            &writer
        };
        if queue.try_send(value).is_err() {
            emit(
                &state.output,
                json!({"id":id,"error":"Слишком много запросов. Повторите ещё раз."}),
            );
        }
    }
    Ok(())
}
