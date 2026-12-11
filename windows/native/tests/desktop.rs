use anixq::{
    catalog::{Accounts, Episode, Services, Source, Title, same_title},
    library::{Library, Progress},
    pairing::{Pairing, open, seal},
    playback::{Checkpoint, MirrorRun, Quality, Stream, select_quality},
    sync,
};
use base64::{Engine, engine::general_purpose::URL_SAFE_NO_PAD};
use serde_json::json;
use std::collections::BTreeMap;
use url::Url;

#[test]
fn qr_v2_authenticates_the_session_and_merges_only_present_accounts() {
    let pair = Pairing::new().unwrap();
    let uri = Url::parse(&pair.uri).unwrap();
    assert_eq!(uri.host_str(), Some("pair"));
    assert_eq!(uri.path().len(), 17);
    let params: BTreeMap<_, _> = uri.query_pairs().collect();
    assert_eq!(params["device"], "windows");
    assert_eq!(params["v"], "2");
    let key: [u8; 32] = URL_SAFE_NO_PAD
        .decode(params["k"].as_bytes())
        .unwrap()
        .try_into()
        .unwrap();
    let body = json!({"want": true, "yummy": {"token": "test-session", "application": "test-app"}});
    let encrypted = seal(&key, &body).unwrap();
    assert!(open(&[0; 32], encrypted.as_bytes()).is_err());
    let mut existing: Accounts =
        serde_json::from_value(json!({"animelib": {"token": "test-lib"}})).unwrap();
    let incoming = serde_json::from_value(open(&key, encrypted.as_bytes()).unwrap()).unwrap();
    assert_eq!(existing.merge(incoming), ["YummyAnime"]);
    assert_eq!(existing.yummy.unwrap().application, "test-app");
    assert_eq!(existing.animelib.unwrap().token, "test-lib");
}

#[test]
fn mirror_switch_retains_checkpoint_and_stops_after_each_mirror() {
    let original = Stream::new(
        Url::parse("https://a.example/episode.mp4").unwrap(),
        Some("https://source.example"),
    );
    let alternate = Stream::new(Url::parse("https://b.example/episode.mp4").unwrap(), None);
    let groups = BTreeMap::from([
        (Quality(720), vec![original, alternate]),
        (Quality::AUTO, vec![]),
    ]);
    let selected = select_quality(Quality(1080), &groups).unwrap();
    assert_eq!(selected, Quality(720));
    assert_eq!(select_quality(Quality::AUTO, &groups), Some(Quality::AUTO));
    let before = Checkpoint::new(120.0, false);
    let paused = Checkpoint::new(145.5, true);
    let mut mirrors = MirrorRun::new(groups[&selected].clone(), before).unwrap();
    assert_eq!(
        mirrors.current().referer.as_deref(),
        Some("https://source.example")
    );
    assert!(mirrors.next_mirror(paused));
    assert_eq!(mirrors.current().label(), "b.example");
    assert_eq!(mirrors.current().referer, None);
    assert_eq!(mirrors.checkpoint, paused);
    assert!(!mirrors.next_mirror(paused));
}

fn title(source: Source, shiki: Option<i64>) -> Title {
    Title {
        source,
        id: 45,
        slug: "example".into(),
        name: "Example".into(),
        original: String::new(),
        cover: None,
        shiki,
        year: Some(2013),
        kind: "tv".into(),
        age: String::new(),
        rating: None,
        genres: vec![],
        synopsis: String::new(),
    }
}

#[test]
fn progress_uses_catalog_namespaces_and_continues_across_verified_titles() {
    let original = title(Source::AnimeLib, Some(16498));
    let matched = title(Source::Yummy, Some(16498));
    let unrelated = title(Source::Yummy, None);
    let mut library = Library::default();
    let episode = Episode {
        id: "88".into(),
        number: "2".into(),
        name: String::new(),
    };
    library.save_position(Progress {
        title: original.clone(),
        episode: episode.clone(),
        seconds: 145.5,
        duration: 1440.0,
        at: 10.0,
        team_id: None,
        dub: "example".into(),
        completed: false,
    });
    assert!(same_title(&original, &matched));
    assert_eq!(
        library
            .position(
                &matched,
                &Episode {
                    id: "997".into(),
                    number: "2.0".into(),
                    name: String::new()
                }
            )
            .unwrap()
            .seconds,
        145.5
    );
    assert!(library.position(&unrelated, &episode).is_none());
    assert_ne!(unrelated.key(), title(Source::AnimeLib, None).key());
    let mut different_kind = matched;
    different_kind.kind = "movie".into();
    assert!(!same_title(&original, &different_kind));
}

#[test]
fn restoring_hidden_history_keeps_progress_and_newer_hides_take_precedence() {
    let title = title(Source::AnimeLib, Some(16498));
    let episode = Episode {
        id: "31".into(),
        number: "1".into(),
        name: String::new(),
    };
    let key = title.key();
    let mut library = Library::default();
    library.save_position(Progress {
        title: title.clone(),
        episode: episode.clone(),
        seconds: 120.0,
        duration: 900.0,
        at: 10.0,
        team_id: None,
        dub: String::new(),
        completed: false,
    });
    library.hidden.insert(key.clone(), 20.0);
    assert!(library.recent().is_empty());
    assert_eq!(library.hidden_history().len(), 1);
    library.restored_history.insert(key.clone(), 30.0);
    assert_eq!(library.recent()[0].seconds, 120.0);
    assert!(library.hidden_history().is_empty());
    library.hidden.insert(key, 40.0);
    assert!(library.recent().is_empty());
    assert_eq!(library.position(&title, &episode).unwrap().seconds, 120.0);
}

#[test]
fn sync_preserves_other_client_fields_and_remote_newer_bookmarks() {
    let remote = json!({"v":1, "otherClient":{"enabled":true}, "bookmarks":{"42":{"status":24,"at":30}},
        "watched":{"42":{"eps":[1],"at":30}}});
    let local =
        json!({"bookmarks":{"42":{"status":1,"at":20}},"watched":{"42":{"eps":[2],"at":28}}});
    let merged = sync::merge(&remote, &local);
    assert_eq!(merged["otherClient"], remote["otherClient"]);
    assert_eq!(merged["bookmarks"]["42"]["status"], 24);
    assert_eq!(merged["watched"]["42"]["eps"], json!([1, 2]));
    assert_eq!(merged["watched"]["42"]["at"].as_f64(), Some(30.0));
}

#[test]
#[ignore = "queries public live endpoints"]
fn live_yummy_catalog_and_aksor() -> anyhow::Result<()> {
    let svc = Services::new(Accounts::default())?;
    let title = svc
        .catalog(Source::Yummy, "Атака титанов", 1)?
        .into_iter()
        .find(|t| t.id == 45)
        .ok_or_else(|| anyhow::anyhow!("Yummy did not return the expected title"))?;
    let detail = svc.detail(title)?;
    let episode = detail
        .episodes
        .iter()
        .find(|ep| ep.number == "1")
        .ok_or_else(|| anyhow::anyhow!("Missing episode: {:?}", detail.issue))?;
    let choices = svc.choices(&detail.title, episode)?;
    let choice = choices
        .iter()
        .find(|choice| choice.balancer == "Aksor")
        .ok_or_else(|| anyhow::anyhow!("Aksor missing from the public response"))?;
    let resolved = svc.resolve(choice, episode, &detail.title)?;
    assert!(
        resolved
            .groups
            .values()
            .flatten()
            .all(|stream| stream.url.scheme() == "https")
    );
    assert!(!resolved.groups.is_empty());
    Ok(())
}

#[test]
#[ignore = "opens a temporary subscription on the live pairing broker"]
fn live_pairing_subscription() -> anyhow::Result<()> {
    use std::{cell::Cell, path::Path, sync::atomic::Ordering};
    let pair = Pairing::new()?;
    let subscribed = Cell::new(false);
    let response = pair.receive(Accounts::default(), Path::new("unused"), |message| {
        if message == "Готово к сканированию" {
            subscribed.set(true);
            pair.cancelled.store(true, Ordering::Relaxed);
        }
    });
    let error = response.expect_err("the test sends no account data");
    assert!(subscribed.get(), "{error:#}");
    Ok(())
}
