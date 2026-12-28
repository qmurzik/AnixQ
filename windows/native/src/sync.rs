use crate::catalog::{Episode, Github, Source, Title};
use crate::library::{Bookmark, Library, Progress, now};
use anyhow::{Context, Result, bail, ensure};
use reqwest::blocking::{Client, Response};
use serde_json::{Map, Value, json};
use std::time::Duration;

const API: &str = "https://api.github.com";
const FILE: &str = "anixq-sync.json";

fn wire_title(title: &Title) -> Option<(i64, String, Value)> {
    let (id, slug) = match title.source {
        Source::AnimeLib => (title.id, title.slug.clone()),
        Source::AnimeGo => return None,
        Source::Yummy => (-title.id, format!("yummy:{}", title.id)),
        Source::Shiki => (-1_000_000_000 - title.id, format!("shiki:{}", title.id)),
        Source::Libria => {
            let shiki = title.shiki?;
            (-1_000_000_000 - shiki, format!("shiki:{shiki}"))
        }
    };
    Some((
        id,
        slug.clone(),
        json!({
            "id":id,"slugURL":slug,"rusName":title.name,"name":title.original,"cover":title.cover,
            "coverThumb":title.cover,"shikiId":title.shiki,"year":title.year,"typeLabel":title.kind,"age":title.age
        }),
    ))
}
fn from_title(value: &Value) -> Option<Title> {
    let id = value["id"].as_i64()?;
    let slug = value["slugURL"].as_str()?;
    let (source, id, slug) = if let Some(source) = slug.strip_prefix("yummy:") {
        (Source::Yummy, source.parse().ok()?, source)
    } else if let Some(source) = slug.strip_prefix("shiki:") {
        (Source::Shiki, source.parse().ok()?, source)
    } else {
        (Source::AnimeLib, id, slug)
    };
    if id <= 0
        || slug.is_empty()
        || !slug
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_')
    {
        return None;
    }
    Some(Title {
        source,
        id,
        slug: slug.into(),
        name: value["rusName"]
            .as_str()
            .or(value["name"].as_str())
            .unwrap_or("Без названия")
            .into(),
        original: text(&value["name"]),
        cover: value["cover"]
            .as_str()
            .or(value["coverThumb"].as_str())
            .map(str::to_string),
        shiki: value["shikiId"]
            .as_i64()
            .filter(|n| *n > 0)
            .or((source == Source::Shiki).then_some(id)),
        year: value["year"].as_i64(),
        kind: text(&value["typeLabel"]),
        age: text(&value["age"]),
        rating: value["rating"].as_f64(),
        genres: vec![],
        synopsis: String::new(),
    })
}
fn text(value: &Value) -> String {
    value.as_str().unwrap_or_default().into()
}
fn at(value: &Value) -> f64 {
    value["at"]
        .as_f64()
        .filter(|v| v.is_finite())
        .unwrap_or(0.0)
}

fn section(doc: &Value, name: &str) -> Map<String, Value> {
    doc.get(name)
        .and_then(Value::as_object)
        .cloned()
        .unwrap_or_default()
}

pub fn export(library: &Library) -> Value {
    let mut titles = Map::new();
    let mut progress = Map::new();
    let mut bookmarks = Map::new();
    let mut watched = Map::new();
    let mut latest = std::collections::BTreeMap::<i64, f64>::new();
    for row in library.progress.values() {
        if let Some((id, _, _)) = wire_title(&row.title) {
            latest
                .entry(id)
                .and_modify(|at| *at = at.max(row.at))
                .or_insert(row.at);
        }
    }
    for row in library.progress.values() {
        let Some((id, _, item)) = wire_title(&row.title) else {
            continue;
        };
        let episode = if row.title.source == Source::Libria {
            let Some(number) = row
                .episode
                .number
                .parse::<i64>()
                .ok()
                .filter(|n| (1..1024).contains(n))
            else {
                continue;
            };
            -1_002_000_000 - row.title.shiki.unwrap_or_default() * 1024 - number
        } else {
            let Ok(episode) = row.episode.id.parse::<i64>() else {
                continue;
            };
            episode
        };
        titles.insert(id.to_string(), item);
        let mut item = json!({"at":row.at,"pos":row.seconds,"dur":row.duration,
            "refTitle":id,"refEpisode":row.episode.number});
        if latest.get(&id) == Some(&row.at) {
            item["title"] = json!(id);
            item["ep"] = json!(row.episode.number);
            item["epName"] = json!(row.episode.name);
            item["team"] = json!(row.team_id.unwrap_or(0));
            item["teamName"] = json!(row.dub);
            let selected = library.playback_preferences.get(&row.title.key());
            item["playbackSource"] = json!(
                selected
                    .map_or(row.title.source, |entry| entry.source)
                    .wire()
            );
            if let Some(selected) = selected {
                item["balancer"] = json!(selected.balancer);
            }
        }
        progress.insert(episode.to_string(), item);
        if row.completed {
            let item = watched
                .entry(id.to_string())
                .or_insert_with(|| json!({"at":0.0,"eps":[]}));
            item["at"] = json!(at(item).max(row.at));
            if let Some(episodes) = item["eps"].as_array_mut() {
                if !episodes.contains(&json!(row.episode.number)) {
                    episodes.push(json!(row.episode.number));
                }
            }
        }
    }
    for bookmark in library.bookmarks.values() {
        if let Some((id, slug, item)) = wire_title(&bookmark.title) {
            titles.insert(id.to_string(), item);
            bookmarks.insert(
                slug,
                json!({"title":id,"status":bookmark.status,"at":bookmark.at}),
            );
        }
    }
    let mut hidden = Map::new();
    for row in library.progress.values() {
        if let Some((id, _, _)) = wire_title(&row.title) {
            if let Some(at) = library.hidden.get(&row.title.key()) {
                if library
                    .restored_history
                    .get(&row.title.key())
                    .is_none_or(|r| r <= at)
                {
                    hidden.insert(id.to_string(), json!(at));
                }
            }
        }
    }
    json!({"v":1,"titles":titles,"progress":progress,"bookmarks":bookmarks,"watched":watched,"hidden":hidden})
}
pub fn import(doc: &Value, library: &mut Library) {
    for (episode, row) in section(doc, "progress") {
        let Some(id) = row["title"].as_i64().or(row["refTitle"].as_i64()) else {
            continue;
        };
        let Some(title) = from_title(&doc["titles"][id.to_string()]) else {
            continue;
        };
        let Some(number) = row["ep"].as_str().or(row["refEpisode"].as_str()) else {
            continue;
        };
        let (Some(seconds), Some(duration)) = (row["pos"].as_f64(), row["dur"].as_f64()) else {
            continue;
        };
        let complete = doc["watched"][id.to_string()]["eps"]
            .as_array()
            .is_some_and(|eps| eps.contains(&json!(number)))
            || duration > 0.0 && seconds / duration > 0.92;
        let hidden = doc["hidden"][id.to_string()].as_f64().unwrap_or(0.0);
        if hidden > 0.0 {
            library
                .hidden
                .entry(title.key())
                .and_modify(|at| *at = at.max(hidden))
                .or_insert(hidden);
        }
        let episode = Episode {
            id: episode,
            number: number.into(),
            name: text(&row["epName"]),
        };
        if library
            .position(&title, &episode)
            .is_some_and(|existing| existing.at >= at(&row))
        {
            continue;
        }
        library.save_position(Progress {
            title,
            episode,
            seconds,
            duration,
            at: at(&row),
            team_id: row["team"].as_i64(),
            dub: text(&row["teamName"]),
            completed: complete,
        });
    }
    for (slug, row) in section(doc, "bookmarks") {
        let title = row["title"]
            .as_i64()
            .and_then(|id| from_title(&doc["titles"][id.to_string()]))
            .or_else(|| {
                library
                    .bookmarks
                    .values()
                    .find(|bookmark| {
                        wire_title(&bookmark.title).is_some_and(|(_, key, _)| key == slug)
                    })
                    .map(|bookmark| bookmark.title.clone())
            });
        let Some(title) = title else {
            continue;
        };
        let key = title.key();
        if library
            .bookmarks
            .get(&key)
            .is_some_and(|mark| mark.at > at(&row))
        {
            continue;
        }
        library.bookmarks.insert(
            key,
            Bookmark {
                title,
                status: row["status"].as_i64(),
                at: at(&row),
            },
        );
    }
}
pub fn merge(remote: &Value, local: &Value) -> Value {
    let mut output = remote.clone();
    if !output.is_object() {
        output = json!({"v":1});
    }
    for key in ["titles", "progress", "bookmarks", "watched"] {
        let mut result = section(remote, key);
        for (id, entry) in section(local, key) {
            if key == "watched" {
                let mut eps = result
                    .get(&id)
                    .and_then(|v| v["eps"].as_array())
                    .cloned()
                    .unwrap_or_default();
                for ep in entry["eps"].as_array().into_iter().flatten() {
                    if !eps.contains(ep) {
                        eps.push(ep.clone());
                    }
                }
                let time = result.get(&id).map(at).unwrap_or_default().max(at(&entry));
                result.insert(id, json!({"eps":eps,"at":time}));
            } else if key == "titles" {
                result.entry(id).or_insert(entry);
            } else if result.get(&id).is_none_or(|old| at(old) < at(&entry)) {
                result.insert(id, entry);
            }
        }
        if !result.is_empty() || remote.get(key).is_some() {
            output[key] = Value::Object(result);
        }
    }
    let mut hidden = section(remote, "hidden");
    for (key, value) in section(local, "hidden") {
        if value
            .as_f64()
            .is_some_and(|n| n >= hidden.get(&key).and_then(Value::as_f64).unwrap_or(0.0))
        {
            hidden.insert(key, value);
        }
    }
    if !hidden.is_empty() || remote.get("hidden").is_some() {
        output["hidden"] = Value::Object(hidden);
    }
    output
}

fn checked(response: reqwest::Result<Response>, step: &str) -> Result<Response> {
    let response = response.map_err(|error| {
        if error.is_timeout() {
            anyhow::anyhow!("GitHub не ответил вовремя. Повторим синхронизацию позже.")
        } else {
            anyhow::anyhow!("Нет связи с GitHub. Данные просмотра остались на компьютере.")
        }
    })?;
    let code = response.status().as_u16();
    match code {
        200..=299 => Ok(response),
        401 => bail!(
            "GitHub отклонил вход (401). Войдите в GitHub на телефоне и подключите компьютер по QR заново."
        ),
        403 if response
            .headers()
            .get("x-ratelimit-remaining")
            .is_some_and(|v| v == "0") =>
        {
            bail!(
                "GitHub временно ограничил запросы (403). Данные просмотра остались на компьютере."
            )
        }
        403 => bail!(
            "GitHub отказал в доступе к Gist (403). Проверьте вход на телефоне и подключитесь по QR заново."
        ),
        429 | 500..=599 => {
            bail!("GitHub временно недоступен ({code}). Данные просмотра остались на компьютере.")
        }
        _ => bail!("GitHub · {step} (HTTP {code}). Данные просмотра остались на компьютере."),
    }
}

/// Read the current copy before every write and preserve other clients' fields.
pub fn exchange(github: &Github, library: &Library) -> Result<(Github, Value)> {
    let client = Client::builder()
        .user_agent("AnixQ-Windows")
        .timeout(Duration::from_secs(8))
        .redirect(reqwest::redirect::Policy::none())
        .build()?;
    let api = |method: reqwest::Method, path: &str| {
        client
            .request(method, format!("{API}{path}"))
            .bearer_auth(&github.token)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
    };
    let mut account = github.clone();
    let mut existing = None;
    if let Some(gist) = account.gist.as_ref().filter(|id| valid_gist(id)) {
        let response = api(reqwest::Method::GET, &format!("/gists/{gist}")).send();
        if !response
            .as_ref()
            .is_ok_and(|r| r.status() == reqwest::StatusCode::NOT_FOUND)
        {
            existing = Some(checked(response, "чтение Gist")?);
        } else {
            account.gist = None;
        }
    } else {
        account.gist = None;
    }
    let local = export(library);
    if account.gist.is_none() {
        let list: Value = checked(
            api(reqwest::Method::GET, "/gists?per_page=100").send(),
            "поиск Gist",
        )?
        .json()?;
        account.gist = list
            .as_array()
            .into_iter()
            .flatten()
            .find(|gist| {
                gist["public"] == false
                    && gist["description"] == "AnixQ sync"
                    && gist["files"].get(FILE).is_some()
            })
            .and_then(|gist| {
                gist["id"]
                    .as_str()
                    .filter(|id| valid_gist(id))
                    .map(str::to_string)
            });
        if account.gist.is_none() {
            let body = json!({"description":"AnixQ sync","public":false,"files":{(FILE):{"content":local.to_string()}}});
            let created: Value = checked(
                api(reqwest::Method::POST, "/gists").json(&body).send(),
                "создание Gist",
            )?
            .json()?;
            account.gist = created["id"]
                .as_str()
                .filter(|id| valid_gist(id))
                .map(str::to_string);
            ensure!(
                account.gist.is_some(),
                "GitHub не вернул ID приватного Gist."
            );
            return Ok((account, local));
        }
    }
    let path = format!(
        "/gists/{}",
        account.gist.as_ref().context("Не найден приватный Gist")?
    );
    let response = match existing {
        Some(response) => response,
        None => checked(api(reqwest::Method::GET, &path).send(), "чтение Gist")?,
    };
    let wrapper: Value = response.json().context("Ошибка чтения ответа GitHub")?;
    ensure!(
        wrapper["public"] == false,
        "Для синхронизации нужен приватный Gist."
    );
    let file = &wrapper["files"][FILE];
    let content = if file["truncated"] == true {
        let url = url::Url::parse(
            file["raw_url"]
                .as_str()
                .context("GitHub не вернул полный файл")?,
        )?;
        ensure!(
            url.scheme() == "https" && url.host_str() == Some("gist.githubusercontent.com"),
            "Неверный адрес файла GitHub"
        );
        checked(client.get(url).send(), "загрузка истории")?.text()?
    } else {
        file["content"]
            .as_str()
            .context("Приватный Gist не содержит файла AnixQ")?
            .to_owned()
    };
    let remote: Value =
        serde_json::from_str(&content).context("Повреждён файл синхронизации AnixQ")?;
    ensure!(remote["v"] == 1, "Неизвестный формат синхронизации AnixQ");
    let mut doc = merge(&remote, &local);
    if remote != doc {
        doc["device"] = json!("Windows");
        doc["updated"] = json!(now());
        checked(
            api(reqwest::Method::PATCH, &path)
                .json(&json!({"files":{(FILE):{"content":doc.to_string()}}}))
                .send(),
            "запись Gist",
        )?;
    }
    Ok((account, doc))
}

fn valid_gist(id: &str) -> bool {
    !id.is_empty() && id.bytes().all(|b| b.is_ascii_hexdigit())
}

/// Read old private Gist for an explicitly requested AnixQ ID migration. Never create,
/// update or delete the Gist here, and never include its credential in the new library.
pub fn legacy_snapshot(github: &Github) -> Result<Option<Value>> {
    let client = Client::builder()
        .user_agent("AnixQ-Windows")
        .https_only(true)
        .timeout(Duration::from_secs(8))
        .redirect(reqwest::redirect::Policy::none())
        .build()?;
    let get = |path: &str| {
        client
            .get(format!("{API}{path}"))
            .bearer_auth(&github.token)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .send()
    };
    let mut gist = github.gist.clone().filter(|id| valid_gist(id));
    if gist.is_none() {
        let list: Value = checked(get("/gists?per_page=100"), "поиск Gist")?.json()?;
        gist = list
            .as_array()
            .into_iter()
            .flatten()
            .find(|g| {
                g["public"] == false
                    && g["description"] == "AnixQ sync"
                    && g["files"].get(FILE).is_some()
            })
            .and_then(|g| {
                g["id"]
                    .as_str()
                    .filter(|id| valid_gist(id))
                    .map(str::to_string)
            });
    }
    let Some(gist) = gist else { return Ok(None) };
    let response = get(&format!("/gists/{gist}"));
    if response
        .as_ref()
        .is_ok_and(|r| r.status() == reqwest::StatusCode::NOT_FOUND)
    {
        return Ok(None);
    }
    let wrapper: Value = checked(response, "чтение Gist для миграции")?.json()?;
    ensure!(
        wrapper["public"] == false,
        "Для миграции нужен приватный Gist."
    );
    let file = &wrapper["files"][FILE];
    let content = if file["truncated"] == true {
        let url = url::Url::parse(
            file["raw_url"]
                .as_str()
                .context("GitHub не вернул полный файл")?,
        )?;
        ensure!(
            url.scheme() == "https"
                && url.host_str() == Some("gist.githubusercontent.com")
                && url.username().is_empty()
                && url.password().is_none(),
            "Неверный адрес файла GitHub"
        );
        checked(client.get(url).send(), "загрузка истории")?.text()?
    } else {
        file["content"]
            .as_str()
            .context("Приватный Gist не содержит файла AnixQ")?
            .to_owned()
    };
    ensure!(
        content.len() <= 2 * 1024 * 1024,
        "Архив истории слишком велик для миграции"
    );
    let doc: Value =
        serde_json::from_str(&content).context("Повреждён файл синхронизации AnixQ")?;
    ensure!(doc["v"] == 1, "Неизвестный формат синхронизации AnixQ");
    Ok(Some(doc))
}
