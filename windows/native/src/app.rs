use crate::cinema::{self as c, Art, Grid};
use crate::mpv::{Mpv, PlayerEvent};
use anixq::catalog::{
    Accounts, CatalogOptions, CatalogSort, Detail, Services, Source, Title, same_number,
};
use anixq::library::{
    Appearance, Bookmark, Library, Progress, data_dir, load_accounts, now, save_accounts,
};
use anixq::pairing::Pairing;
use anixq::playback::{Checkpoint, Choice, MirrorRun, Quality, rank_mirrors, select_quality};
use anixq::sync;
use qrcode::{Color, QrCode};
use std::collections::{BTreeMap, HashSet, VecDeque};
use std::path::PathBuf;
use std::sync::{
    Arc,
    atomic::{AtomicBool, Ordering},
    mpsc,
};
use std::time::{Duration, Instant};
use windows_sys::Win32::Foundation::*;
use windows_sys::Win32::Graphics::Dwm::DwmSetWindowAttribute;
use windows_sys::Win32::Graphics::Gdi::*;
use windows_sys::Win32::System::LibraryLoader::GetModuleHandleW;
use windows_sys::Win32::UI::Controls::*;
use windows_sys::Win32::UI::Input::KeyboardAndMouse::*;
use windows_sys::Win32::UI::Shell::{DefSubclassProc, SetWindowSubclass};
use windows_sys::Win32::UI::WindowsAndMessaging::*;

const ID_CATALOG: usize = 11;
const ID_HISTORY: usize = 12;
const ID_BOOKMARKS: usize = 13;
const ID_PAIR: usize = 14;
const ID_SYNC: usize = 15;
const ID_SEARCH: usize = 16;
const ID_SOURCE: usize = 17;
const ID_MORE: usize = 18;
const ID_EPISODES: usize = 20;
const ID_OPEN: usize = 21;
const ID_BOOKMARK: usize = 22;
const ID_BACK: usize = 23;
const ID_PLAY: usize = 24;
const ID_PREVIOUS: usize = 25;
const ID_NEXT: usize = 26;
const ID_SPEED: usize = 27;
const ID_SCREEN: usize = 28;
const ID_STREAM_SOURCE: usize = 29;
const ID_BALANCER: usize = 30;
const ID_DUB: usize = 31;
const ID_QUALITY: usize = 32;
const ID_SERVER: usize = 33;
const ID_TIMELINE: usize = 34;
const ID_VOLUME: usize = 35;
const ID_RETRY: usize = 36;
const ID_SKIP: usize = 37;
const ID_SUB: usize = 38;
const ID_POSITION: usize = 39;
const ID_SUMMARY: usize = 40;
const ID_STATUS: usize = 41;
const ID_VIDEO: usize = 42;
const ID_PAIR_TEXT: usize = 43;
const ID_SEARCH_TEXT: usize = 44;
const ID_REFRESH: usize = 45;
const ID_MARK: usize = 46;
const ID_TITLE: usize = 47;
const ID_RESET_LOGINS: usize = 49;
const ID_PLAYER_INFO: usize = 50;
const ID_EPISODE_PAGE_BACK: usize = 51;
const ID_EPISODE_PAGE_NEXT: usize = 52;
const ID_HOME: usize = 53;
const ID_SEARCH_TAB: usize = 54;
const ID_LIBRARY: usize = 55;
const ID_SEEK_BACK: usize = 56;
const ID_SEEK_FORWARD: usize = 57;
const ID_HOME_CATALOG: usize = 58;
const ID_FEATURE: usize = 59;
const ID_SORT: usize = 60;
const ID_KIND: usize = 61;
const ID_AIRING: usize = 62;
const ID_RELEASED: usize = 63;
const ID_ANNOUNCED: usize = 64;
const ID_LOOK: usize = 69;
const SEARCH_SOURCES: [usize; 4] = [65, 66, 67, 68];
const KINDS: [Option<u8>; 6] = [None, Some(16), Some(17), Some(20), Some(21), Some(19)];
const STATUSES: [usize; 3] = [ID_AIRING, ID_RELEASED, ID_ANNOUNCED];

#[derive(Clone, Copy, PartialEq, Eq, PartialOrd, Ord)]
enum View {
    Home,
    Catalog,
    Search,
    History,
    Bookmarks,
    Title,
    Player,
    Pair,
}
struct Ui {
    hwnd: HWND,
    controls: BTreeMap<usize, HWND>,
    font: HFONT,
    heading: HFONT,
    small: HFONT,
    strong: HFONT,
    display: HFONT,
    brush: HBRUSH,
    panel: HBRUSH,
}
impl Ui {
    fn create(hwnd: HWND) -> Self {
        unsafe {
            let font = c::font(16, 400);
            let heading = c::heading(34);
            let small = c::font(14, 500);
            let strong = c::font(16, 650);
            let display = c::heading(49);
            let brush = CreateSolidBrush(c::bg());
            let panel = CreateSolidBrush(c::surface());
            let mut ui = Self {
                hwnd,
                controls: BTreeMap::new(),
                font,
                heading,
                small,
                strong,
                display,
                brush,
                panel,
            };
            for (id, label) in [
                (ID_HOME, "Главная"),
                (ID_LOOK, "Оформление"),
                (ID_CATALOG, "Каталог"),
                (ID_SEARCH_TAB, "Поиск"),
                (ID_LIBRARY, "Медиатека"),
                (ID_HOME_CATALOG, "В каталог  ›"),
                (ID_FEATURE, "Открыть тайтл  ›"),
                (ID_AIRING, "Онгоинги"),
                (ID_RELEASED, "Вышедшие"),
                (ID_ANNOUNCED, "Анонсы"),
                (ID_SEEK_BACK, "−10 с"),
                (ID_SEEK_FORWARD, "+10 с"),
                (ID_HISTORY, "История"),
                (ID_BOOKMARKS, "Закладки"),
                (ID_PAIR, "Телефон по QR"),
                (ID_SYNC, "Синхронизация"),
                (ID_SEARCH, "Найти"),
                (ID_MORE, "Ещё"),
                (ID_OPEN, "Смотреть"),
                (ID_BOOKMARK, "В закладки"),
                (ID_BACK, "← Назад"),
                (ID_PLAY, "▶"),
                (ID_PREVIOUS, "‹"),
                (ID_NEXT, "›"),
                (ID_SCREEN, "Во весь экран"),
                (ID_RETRY, "Повторить"),
                (ID_SKIP, "Пропустить"),
                (ID_SUB, "Субтитры"),
                (ID_REFRESH, "Новый QR"),
                (ID_MARK, "Просмотрено"),
                (ID_RESET_LOGINS, "Отключить аккаунты"),
                (ID_EPISODE_PAGE_BACK, "‹"),
                (ID_EPISODE_PAGE_NEXT, "›"),
            ] {
                ui.add(id, "BUTTON", label, WS_TABSTOP | BS_OWNERDRAW as u32, 0);
            }
            for (id, source) in SEARCH_SOURCES.into_iter().zip(Source::ALL) {
                ui.add(
                    id,
                    "BUTTON",
                    source.label(),
                    WS_TABSTOP | BS_OWNERDRAW as u32,
                    0,
                );
            }
            ui.add(
                ID_SEARCH_TEXT,
                "EDIT",
                "",
                WS_TABSTOP | ES_AUTOHSCROLL as u32,
                0,
            );
            SendMessageW(
                ui.get(ID_SEARCH_TEXT),
                EM_SETCUEBANNER,
                1,
                wide("Название аниме").as_ptr() as isize,
            );
            SendMessageW(ui.get(ID_SEARCH_TEXT), EM_SETMARGINS, 3, 12 | (12 << 16));
            SetWindowSubclass(ui.get(ID_SEARCH_TEXT), Some(search_skin), 0, small as usize);
            ui.add(
                ID_EPISODES,
                "LISTBOX",
                "",
                WS_TABSTOP
                    | WS_VSCROLL
                    | (LBS_NOTIFY | LBS_NOINTEGRALHEIGHT | LBS_OWNERDRAWFIXED | LBS_HASSTRINGS)
                        as u32,
                0,
            );
            SendMessageW(ui.get(ID_EPISODES), LB_SETITEMHEIGHT, 0, 40);

            ui.add(
                ID_SUMMARY,
                "EDIT",
                "",
                WS_VSCROLL | ES_AUTOVSCROLL as u32 | ES_MULTILINE as u32 | ES_READONLY as u32,
                0,
            );
            for id in [
                ID_SOURCE,
                ID_SORT,
                ID_KIND,
                ID_SPEED,
                ID_STREAM_SOURCE,
                ID_BALANCER,
                ID_DUB,
                ID_QUALITY,
                ID_SERVER,
            ] {
                ui.add(
                    id,
                    "COMBOBOX",
                    "",
                    WS_TABSTOP | WS_VSCROLL | CBS_DROPDOWNLIST as u32,
                    0,
                );
            }
            for id in [
                ID_SOURCE,
                ID_SORT,
                ID_KIND,
                ID_SPEED,
                ID_STREAM_SOURCE,
                ID_BALANCER,
                ID_DUB,
                ID_QUALITY,
                ID_SERVER,
            ] {
                SendMessageW(ui.get(id), CB_SETITEMHEIGHT, usize::MAX, 34);
                SetWindowSubclass(ui.get(id), Some(combo_skin), 0, font as usize);
            }
            for id in [ID_TIMELINE, ID_VOLUME] {
                ui.add(id, "msctls_trackbar32", "", WS_TABSTOP | TBS_NOTICKS, 0);
            }
            for id in [
                ID_TITLE,
                ID_STATUS,
                ID_POSITION,
                ID_PAIR_TEXT,
                ID_PLAYER_INFO,
                ID_VIDEO,
            ] {
                ui.add(
                    id,
                    "STATIC",
                    "",
                    if id == ID_VIDEO { WS_CLIPCHILDREN } else { 0 },
                    0,
                );
            }
            SetWindowSubclass(ui.get(ID_VIDEO), Some(video_background), 0, 0);
            SendMessageW(ui.get(ID_TITLE), WM_SETFONT, heading as usize, 1);
            ui.combo(
                ID_SOURCE,
                Source::ALL.iter().map(|s| s.label().to_owned()),
                0,
            );
            ui.combo(
                ID_SORT,
                CatalogSort::ALL.map(|sort| sort.label().to_owned()),
                0,
            );
            ui.combo(
                ID_KIND,
                ["Все форматы", "Сериалы", "Фильмы", "OVA", "ONA", "Спешлы"].map(str::to_owned),
                0,
            );
            ui.combo(
                ID_SPEED,
                ["0,75×", "1×", "1,25×", "1,5×", "2×"].map(str::to_owned),
                1,
            );
            SendMessageW(ui.get(ID_TIMELINE), TBM_SETRANGEMAX, 1, 1000);
            SendMessageW(ui.get(ID_VOLUME), TBM_SETRANGEMAX, 1, 100);
            ui
        }
    }
    unsafe fn add(&mut self, id: usize, class: &str, label: &str, style: u32, ex: u32) {
        unsafe {
            let control = CreateWindowExW(
                ex,
                wide(class).as_ptr(),
                wide(label).as_ptr(),
                WS_CHILD | style,
                0,
                0,
                0,
                0,
                self.hwnd,
                id as HMENU,
                GetModuleHandleW(std::ptr::null()),
                std::ptr::null(),
            );
            SendMessageW(control, WM_SETFONT, self.font as usize, 1);
            self.controls.insert(id, control);
        }
    }
    fn change_appearance(&mut self) {
        unsafe {
            let bg = std::mem::replace(&mut self.brush, CreateSolidBrush(c::bg()));
            let panel = std::mem::replace(&mut self.panel, CreateSolidBrush(c::surface()));
            let heading = std::mem::replace(&mut self.heading, c::heading(34));
            let display = std::mem::replace(&mut self.display, c::heading(49));
            SendMessageW(self.get(ID_TITLE), WM_SETFONT, self.heading as usize, 1);
            DeleteObject(bg);
            DeleteObject(panel);
            DeleteObject(heading);
            DeleteObject(display);
        }
    }
    fn get(&self, id: usize) -> HWND {
        self.controls
            .get(&id)
            .copied()
            .unwrap_or(std::ptr::null_mut())
    }
    fn text(&self, id: usize, value: &str) {
        unsafe {
            SetWindowTextW(self.get(id), wide(value).as_ptr());
        }
    }
    fn input(&self, id: usize) -> String {
        unsafe {
            let handle = self.get(id);
            let size = GetWindowTextLengthW(handle).clamp(0, 200);
            let mut text = vec![0; size as usize + 1];
            let read = GetWindowTextW(handle, text.as_mut_ptr(), size + 1).max(0);
            String::from_utf16_lossy(&text[..read as usize])
        }
    }
    fn selected(&self, id: usize) -> Option<usize> {
        let kind = if id == ID_EPISODES {
            LB_GETCURSEL
        } else {
            CB_GETCURSEL
        };
        usize::try_from(unsafe { SendMessageW(self.get(id), kind, 0, 0) }).ok()
    }
    fn select(&self, id: usize, index: usize) {
        let kind = if id == ID_EPISODES {
            LB_SETCURSEL
        } else {
            CB_SETCURSEL
        };
        unsafe {
            SendMessageW(self.get(id), kind, index, 0);
        }
    }
    fn combo(&self, id: usize, items: impl IntoIterator<Item = String>, index: usize) {
        unsafe {
            SendMessageW(self.get(id), CB_RESETCONTENT, 0, 0);
            for text in items {
                SendMessageW(self.get(id), CB_ADDSTRING, 0, wide(&text).as_ptr() as isize);
            }
        }
        self.select(id, index);
    }
    fn list(&self, id: usize, items: impl IntoIterator<Item = String>, index: Option<usize>) {
        unsafe {
            SendMessageW(self.get(id), LB_RESETCONTENT, 0, 0);
            for text in items {
                SendMessageW(self.get(id), LB_ADDSTRING, 0, wide(&text).as_ptr() as isize);
            }
        }
        if let Some(index) = index {
            self.select(id, index);
        }
    }
    fn place(&self, id: usize, x: i32, y: i32, w: i32, h: i32) {
        unsafe {
            MoveWindow(self.get(id), x, y, w.max(1), h.max(1), 1);
            ShowWindow(self.get(id), SW_SHOWNA);
        }
    }
    fn hide(&self, id: usize) {
        unsafe {
            ShowWindow(self.get(id), SW_HIDE);
        }
    }
    fn enable(&self, id: usize, value: bool) {
        unsafe {
            EnableWindow(self.get(id), i32::from(value));
        }
    }
    fn set_slider(&self, id: usize, value: i32) {
        unsafe {
            SendMessageW(self.get(id), TBM_SETPOS, 1, value as isize);
        }
    }
    fn slider(&self, id: usize) -> f64 {
        unsafe { SendMessageW(self.get(id), WM_USER, 0, 0) as f64 }
    }
}
impl Drop for Ui {
    fn drop(&mut self) {
        unsafe {
            DeleteObject(self.font);
            DeleteObject(self.heading);
            DeleteObject(self.small);
            DeleteObject(self.strong);
            DeleteObject(self.display);
            DeleteObject(self.brush);
            DeleteObject(self.panel);
        }
    }
}

enum Action {
    Catalog(u64, usize, Result<Vec<Title>, String>),
    Poster(String, Option<Art>),
    Detail(u64, Result<Detail, String>),
    Choices(u64, ChoiceUpdate),
    Stream(u64, Result<(Choice, Quality, MirrorRun), String>),
    PairStatus(u64, String),
    Pair(u64, Result<Accounts, String>),
    Sync(Result<(anixq::catalog::Github, serde_json::Value), String>),
}
enum ChoiceUpdate {
    Primary(ResultUi<Vec<Choice>>),
    Extra(Vec<Choice>),
    ExtraDone,
}
type ResultUi<T> = Result<T, String>;
fn result<T>(r: anyhow::Result<T>) -> ResultUi<T> {
    r.map_err(|error| error.to_string())
}
type StreamSelection = (Source, String, String);
struct BrowsePage {
    titles: Vec<Title>,
    page: usize,
    row: usize,
    query: String,
    source: Source,
}

struct Fullscreen {
    placement: WINDOWPLACEMENT,
    style: u32,
}

struct State {
    ui: Option<Ui>,
    view: View,
    previous_view: View,
    previous_player_view: View,
    browse_view: View,
    browse_row: usize,
    browse_pages: BTreeMap<View, BrowsePage>,
    search_source: Source,
    search_text: String,
    search_pending: Option<Instant>,
    catalog_options: CatalogOptions,
    resume_on_detail: bool,
    detail_seed: Option<Title>,
    hover: Option<usize>,
    catalog_focus: bool,
    poster_jobs: mpsc::SyncSender<String>,
    poster_pending: HashSet<String>,
    poster_cache: VecDeque<(String, Option<Art>)>,
    hwnd: HWND,
    bin: PathBuf,
    store: PathBuf,
    paired_file: PathBuf,
    library: Library,
    accounts: Accounts,
    services: Services,
    tx: mpsc::Sender<Action>,
    rx: mpsc::Receiver<Action>,
    catalog: Vec<Title>,
    page: usize,
    requested: bool,
    search: String,
    selection: Option<usize>,
    detail: Option<Detail>,
    episode: usize,
    episode_page: usize,
    choices: Vec<Choice>,
    preferred: Option<StreamSelection>,
    selected: Option<usize>,
    resolved: Option<Choice>,
    quality: Quality,
    mirror: Option<MirrorRun>,
    checkpoint: Checkpoint,
    mpv: Option<Mpv>,
    last_save: Instant,
    loaded_since: Instant,
    buffering_since: Option<Instant>,
    play_request_active: bool,
    primary_done: bool,
    extra_done: bool,
    catalog_generation: u64,
    detail_generation: u64,
    episode_generation: u64,
    switch_generation: u64,
    pair_generation: u64,
    qr: Option<QrCode>,
    cancel_pair: Option<Arc<AtomicBool>>,
    sync_running: bool,
    sync_time: Instant,
    dirty: bool,
    fullscreen: Option<Fullscreen>,
    seek_preview: bool,
}
impl State {
    fn new(store: PathBuf, bin: PathBuf) -> anyhow::Result<Self> {
        let library = Library::load(&store.join("library.json"));
        c::use_appearance(library.appearance);
        let paired_file = store.join("accounts.dpapi");
        let accounts = load_accounts(&paired_file)?;
        let services = Services::new(accounts.clone())?;
        let (tx, rx) = mpsc::channel();
        let poster_events = tx.clone();
        let poster_jobs = c::posters(move |url, art| {
            let _ = poster_events.send(Action::Poster(url, art));
        });
        Ok(Self {
            ui: None,
            view: View::Catalog,
            previous_view: View::Catalog,
            previous_player_view: View::Catalog,
            browse_view: View::Catalog,
            browse_row: 0,
            browse_pages: BTreeMap::new(),
            search_source: library.source,
            search_text: String::new(),
            search_pending: None,
            catalog_options: CatalogOptions::default(),
            resume_on_detail: false,
            detail_seed: None,
            hover: None,
            catalog_focus: false,
            poster_jobs,
            poster_pending: HashSet::new(),
            poster_cache: VecDeque::new(),
            hwnd: std::ptr::null_mut(),
            bin,
            store,
            paired_file,
            library,
            accounts,
            services,
            tx,
            rx,
            catalog: vec![],
            page: 1,
            requested: false,
            search: String::new(),
            selection: None,
            detail: None,
            episode: 0,
            episode_page: 0,
            choices: vec![],
            preferred: None,
            selected: None,
            resolved: None,
            quality: Quality(720),
            mirror: None,
            checkpoint: Checkpoint::new(0.0, false),
            mpv: None,
            last_save: Instant::now(),
            loaded_since: Instant::now(),
            buffering_since: None,
            play_request_active: false,
            primary_done: false,
            extra_done: false,
            catalog_generation: 0,
            detail_generation: 0,
            episode_generation: 0,
            switch_generation: 0,
            pair_generation: 0,
            qr: None,
            cancel_pair: None,
            sync_running: false,
            sync_time: Instant::now(),
            dirty: false,
            fullscreen: None,
            seek_preview: false,
        })
    }
    fn ui(&self) -> &Ui {
        self.ui.as_ref().unwrap()
    }
    fn status(&self, text: &str) {
        self.ui().text(ID_STATUS, text);
    }
    fn load_catalog(&mut self, search: String, page: usize) {
        if page > 1 && self.requested {
            return;
        }
        self.catalog_generation += 1;
        let generation = self.catalog_generation;
        self.requested = true;
        self.search = search.clone();
        self.layout();
        let svc = self.services.clone();
        let tx = self.tx.clone();
        let source = self.catalog_source();
        let options = (self.view == View::Catalog).then_some(self.catalog_options);
        self.status(&format!("Загружаем {}…", source.label()));
        self.ui().enable(ID_MORE, false);
        std::thread::spawn(move || {
            let _ = tx.send(Action::Catalog(
                generation,
                page,
                result(match options {
                    Some(options) => svc.browse(source, &search, page, options),
                    None => svc.catalog(source, &search, page),
                }),
            ));
        });
    }
    fn load_detail(&mut self, title: Title) {
        self.detail_generation += 1;
        let generation = self.detail_generation;
        self.detail = None;
        self.ui().list(ID_EPISODES, Vec::<String>::new(), None);
        self.ui().enable(ID_BOOKMARK, false);
        self.ui().enable(ID_MARK, false);
        self.ui().enable(ID_OPEN, false);
        self.ui().text(ID_TITLE, &title.name);
        self.ui().text(ID_SUMMARY, "Карточка загружается…");
        let svc = self.services.clone();
        let tx = self.tx.clone();
        std::thread::spawn(move || {
            let _ = tx.send(Action::Detail(generation, result(svc.detail(title))));
        });
    }
    fn redraw(&self) {
        unsafe {
            InvalidateRect(self.hwnd, std::ptr::null(), 0);
        }
    }

    fn client_rect(&self) -> RECT {
        let mut rect = RECT::default();
        unsafe {
            GetClientRect(self.hwnd, &mut rect);
        }
        rect
    }

    fn catalog_source(&self) -> Source {
        if self.view == View::Search {
            self.search_source
        } else {
            self.library.source
        }
    }

    fn network_view(&self) -> bool {
        matches!(self.view, View::Home | View::Catalog | View::Search)
    }

    fn home_feature(&self) -> bool {
        self.view == View::Home && self.browse_row == 0 && !self.catalog.is_empty()
    }

    fn home_resume(&self) -> bool {
        self.home_feature() && !self.library.recent().is_empty()
    }

    fn home_hero(&self) -> RECT {
        let r = self.client_rect();
        let h = (r.bottom * 39 / 100).clamp(194, c::HERO + 40);
        c::bounds(c::PAD, c::HEADER, r.right - c::PAD * 2, h)
    }

    fn resume_rect(&self, index: usize) -> RECT {
        let hero = self.home_hero();
        let width = (hero.right - hero.left - 24) / 3;
        c::bounds(
            hero.left + index as i32 * (width + 12),
            hero.bottom + 58,
            width,
            69,
        )
    }

    fn grid(&self) -> Grid {
        let r = self.client_rect();
        let top = match self.view {
            View::Home if self.home_resume() => self.home_hero().bottom + 194,
            View::Home if self.home_feature() => self.home_hero().bottom + 69,
            View::Home => 130,
            View::Search => 195,
            View::History | View::Bookmarks => 130,
            View::Catalog if self.library.source != Source::Libria => 189,
            _ => 145,
        };
        Grid::new(r.right, r.bottom, top)
    }

    fn grid_view(&self) -> bool {
        self.network_view() || matches!(self.view, View::History | View::Bookmarks)
    }

    fn grid_hit(&self, x: i32, y: i32) -> Option<usize> {
        self.grid().hit(x, y, self.browse_row, self.catalog.len())
    }

    fn render_catalog(&mut self) {
        self.layout();
        let grid = self.grid();
        let first = grid.first(self.browse_row);
        let last = first
            .saturating_add(grid.cols * (grid.rows() + 1))
            .min(self.catalog.len());
        let covers: Vec<_> = (first.min(last)..last)
            .filter_map(|index| self.catalog[index].cover.clone())
            .collect();
        let recent: Vec<_> = if self.home_resume() {
            self.library
                .recent()
                .into_iter()
                .take(3)
                .filter_map(|row| row.title.cover.clone())
                .collect()
        } else {
            Vec::new()
        };
        for cover in recent.into_iter().chain(covers) {
            self.queue_poster(cover);
        }
        self.redraw();
    }

    fn queue_poster(&mut self, cover: String) {
        if self.poster_pending.contains(&cover)
            || self.poster_cache.iter().any(|(url, _)| url == &cover)
        {
            return;
        }
        if self.poster_jobs.try_send(cover.clone()).is_ok() {
            self.poster_pending.insert(cover);
        }
    }

    fn poster(&self, title: &Title) -> Option<&Art> {
        let url = title.cover.as_ref()?;
        self.poster_cache
            .iter()
            .find(|(value, _)| value == url)?
            .1
            .as_ref()
    }

    fn open_card(&mut self, index: usize) {
        let Some(title) = self.catalog.get(index).cloned() else {
            return;
        };
        self.resume_on_detail = false;
        self.open_title(title, Some(index));
    }

    fn open_title(&mut self, title: Title, index: Option<usize>) {
        self.browse_view = self.view;
        if self.requested {
            self.catalog_generation += 1;
            self.requested = false;
        }
        self.selection = index;
        self.detail_seed = Some(title.clone());
        self.view = View::Title;
        self.episode_page = 0;
        if let Some(cover) = title.cover.clone() {
            self.queue_poster(cover);
        }
        self.load_detail(title);
        self.layout();
    }

    fn return_to_grid(&mut self) {
        self.detail_generation += 1;
        self.detail = None;
        self.view = self.browse_view;
        self.layout();
        self.render_catalog();
        unsafe {
            SetFocus(self.hwnd);
        }
    }

    fn scroll_grid(&mut self, delta: i32) {
        let grid = self.grid();
        let max_row = self
            .catalog
            .len()
            .div_ceil(grid.cols)
            .saturating_sub(grid.rows().saturating_sub(1).max(1));
        let next = self
            .browse_row
            .saturating_add_signed(delta as isize)
            .min(max_row);
        if self.browse_row != next {
            self.browse_row = next;
            self.hover = None;
            self.selection = None;
            self.render_catalog();
        } else if delta > 0
            && self.network_view()
            && (self.view != View::Search || !self.search.is_empty())
            && !self.requested
            && self.catalog.len() >= 20
        {
            self.load_catalog(self.search.clone(), self.page + 1);
        }
    }

    fn grid_key(&mut self, key: u16) -> bool {
        if key == VK_ESCAPE {
            self.selection = None;
            self.redraw();
            return true;
        }
        if key == VK_NEXT || key == VK_PRIOR {
            let rows = self.grid().rows().max(1) as i32;
            self.scroll_grid(if key == VK_NEXT { rows } else { -rows });
            return true;
        }
        if self.catalog.is_empty() {
            return false;
        }
        if key == VK_RETURN {
            let index = self.selection.unwrap_or(self.grid().first(self.browse_row));
            self.open_card(index);
            return true;
        }
        let grid = self.grid();
        let current = self.selection.unwrap_or(grid.first(self.browse_row));
        let offset = match key {
            VK_LEFT => -1,
            VK_RIGHT => 1,
            VK_UP => -(grid.cols as isize),
            VK_DOWN => grid.cols as isize,
            _ => return false,
        };
        let index = if self.selection.is_some() {
            current
                .saturating_add_signed(offset)
                .min(self.catalog.len() - 1)
        } else {
            current
        };
        let target = index / grid.cols;
        let row = if target < self.browse_row {
            target
        } else {
            self.browse_row
                .max(target.saturating_sub(grid.rows().saturating_sub(1)))
        };
        self.browse_row = row;
        self.selection = Some(index);
        self.catalog_focus = true;
        self.render_catalog();
        true
    }

    fn render_detail(&mut self) {
        let Some(detail) = &self.detail else {
            return;
        };
        let title = &detail.title;
        self.ui().text(ID_TITLE, &title.name);
        let mut lines = Vec::new();
        if !title.original.is_empty() && title.original != title.name {
            lines.push(title.original.clone());
        }
        if !title.genres.is_empty() {
            lines.push(title.genres.join("  ·  "));
        }
        if !title.synopsis.trim().is_empty() {
            if !lines.is_empty() {
                lines.push(String::new());
            }
            lines.push(title.synopsis.replace('\n', "\r\n"));
        }
        if let Some(issue) = &detail.issue {
            lines.push(issue.clone());
        } else if detail.episodes.is_empty() {
            lines.push("Серии недоступны в этом каталоге.".into());
        }
        self.ui().text(ID_SUMMARY, &lines.join("\r\n"));
        let mut recommended = 0;
        if let Some(latest) = self
            .library
            .recent()
            .into_iter()
            .find(|row| row.title.key() == title.key())
        {
            if let Some(index) = detail
                .episodes
                .iter()
                .position(|ep| same_number(&ep.number, &latest.episode.number))
            {
                recommended = if latest.completed && index + 1 < detail.episodes.len() {
                    index + 1
                } else {
                    index
                };
            }
        }
        self.ui().list(
            ID_EPISODES,
            detail.episodes.iter().map(|episode| {
                let progress = self
                    .library
                    .position(title, episode)
                    .map(|p| {
                        if p.completed {
                            "  ✓".into()
                        } else {
                            format!("  ·  {}", clock(p.seconds))
                        }
                    })
                    .unwrap_or_default();
                if episode.name.is_empty() {
                    format!("Серия {}{progress}", episode.number)
                } else {
                    format!("{}   {}{progress}", episode.number, episode.name)
                }
            }),
            Some(recommended),
        );
        self.ui().enable(ID_OPEN, !detail.episodes.is_empty());
        let watch = detail
            .episodes
            .get(recommended)
            .map(|episode| {
                let partial = self
                    .library
                    .position(title, episode)
                    .is_some_and(|p| !p.completed);
                if partial {
                    format!("Продолжить · серия {}", episode.number)
                } else {
                    format!("Смотреть серию {}", episode.number)
                }
            })
            .unwrap_or_else(|| "Смотреть".into());
        self.ui().text(ID_OPEN, &watch);
        self.ui().enable(ID_BOOKMARK, true);
        self.ui().enable(ID_MARK, true);
        self.episode_page = recommended / (self.episode_columns() * 2);
        self.layout();
    }
    fn navigate(&mut self, view: View) {
        if self.view == View::Player {
            self.finish_player();
        }
        if self.view == View::Pair && view != View::Pair {
            self.stop_pair();
        }
        if self.view == View::Search {
            self.search_text = self.ui().input(ID_SEARCH_TEXT);
        }
        if self.network_view() && !self.catalog.is_empty() {
            let old = BrowsePage {
                titles: std::mem::take(&mut self.catalog),
                page: self.page,
                row: self.browse_row,
                query: self.search.clone(),
                source: self.catalog_source(),
            };
            self.browse_pages.insert(self.view, old);
        }
        self.search_pending = None;
        self.resume_on_detail = false;
        self.catalog_generation += 1;
        self.requested = false;
        self.catalog.clear();
        self.page = 1;
        self.search.clear();
        self.status("");
        self.view = view;
        self.browse_row = 0;
        self.hover = None;
        self.catalog_focus = false;
        self.detail_generation += 1;
        self.detail = None;
        self.ui().text(
            ID_TITLE,
            match view {
                View::Catalog => "AnixQ",
                View::History => "Продолжить просмотр",
                View::Bookmarks => "Закладки",
                View::Pair => "Войти с телефона",
                _ => "AnixQ",
            },
        );
        self.ui().text(ID_SUMMARY, "");
        self.ui().list(ID_EPISODES, Vec::new(), None);
        self.ui().enable(ID_OPEN, false);
        self.selection = None;
        match view {
            View::Home | View::Catalog | View::Search => {
                let source = self.catalog_source();
                self.ui().select(
                    ID_SOURCE,
                    Source::ALL
                        .iter()
                        .position(|choice| *choice == source)
                        .unwrap_or(0),
                );
                if view == View::Search {
                    self.ui().text(ID_SEARCH_TEXT, &self.search_text);
                    self.search_pending = None;
                }
                if let Some(page) = self.browse_pages.remove(&view).filter(|page| {
                    page.source == source
                        && (view != View::Search || page.query == self.search_text.trim())
                }) {
                    self.catalog = page.titles;
                    self.page = page.page;
                    self.browse_row = page.row;
                    self.search = page.query;
                    self.render_catalog();
                } else if view != View::Search || self.search_text.trim().chars().count() >= 2 {
                    let query = if view == View::Search {
                        self.search_text.trim().to_owned()
                    } else {
                        String::new()
                    };
                    self.load_catalog(query, 1);
                }
            }
            View::History => {
                self.catalog = self
                    .library
                    .recent()
                    .into_iter()
                    .map(|row| row.title.clone())
                    .collect();
                self.render_catalog();
                self.status(if self.catalog.is_empty() {
                    "Здесь появятся просмотренные серии."
                } else {
                    ""
                });
            }
            View::Bookmarks => {
                self.catalog = self
                    .library
                    .bookmarks
                    .values()
                    .filter(|row| row.status.is_some())
                    .map(|row| row.title.clone())
                    .collect();
                self.render_catalog();
                self.status(if self.catalog.is_empty() {
                    "Здесь появятся сохранённые тайтлы."
                } else {
                    ""
                });
            }
            View::Pair => self.start_pair(),
            _ => {}
        }
        self.layout();
    }
    fn enter_player(&mut self, index: usize) {
        if self
            .detail
            .as_ref()
            .is_none_or(|d| index >= d.episodes.len())
        {
            return;
        }
        if self.view == View::Player {
            self.save(false);
        }
        if self.mpv.is_none() {
            match Mpv::open(self.ui().get(ID_VIDEO) as usize, &self.bin) {
                Ok(mpv) => self.mpv = Some(mpv),
                Err(err) => {
                    self.status(&err.to_string());
                    alert(self.hwnd, &err.to_string());
                    return;
                }
            }
        }
        if self.view != View::Player {
            self.previous_player_view = self.view;
        }
        self.episode = index;
        self.view = View::Player;
        self.layout();
        self.episode_generation += 1;
        self.switch_generation += 1;
        self.choices.clear();
        self.resolved = None;
        self.selected = None;
        self.mirror = None;
        self.primary_done = false;
        self.extra_done = false;
        self.play_request_active = false;
        if let Some(mpv) = &mut self.mpv {
            mpv.stop();
        }
        let detail = self.detail.as_ref().unwrap();
        let episode = detail.episodes[index].clone();
        let title = detail.title.clone();
        self.ui().text(ID_TITLE, &title.name);
        self.ui().text(
            ID_PLAYER_INFO,
            &if episode.name.is_empty() {
                format!("Серия {}", episode.number)
            } else {
                format!("Серия {}   ·   {}", episode.number, episode.name)
            },
        );
        self.ui().set_slider(ID_TIMELINE, 0);
        self.ui().text(ID_POSITION, "0:00 / —");
        self.ui().text(ID_PLAY, "▶");
        self.ui().enable(ID_SKIP, false);
        self.ui().select(ID_EPISODES, index);
        let start = self
            .library
            .position(&title, &episode)
            .filter(|p| !p.completed)
            .map(|p| p.seconds)
            .unwrap_or_default();
        self.checkpoint = Checkpoint::new(start, false);
        self.quality = Quality(self.library.quality.unwrap_or(720));
        self.refresh_choices();
        self.status("Загружаем источники и озвучки…");
        let generation = self.episode_generation;
        let svc = self.services.clone();
        let tx = self.tx.clone();
        let (primary_title, primary_episode) = (title.clone(), episode.clone());
        std::thread::spawn(move || {
            let choices = result(svc.choices(&primary_title, &primary_episode));
            let _ = tx.send(Action::Choices(generation, ChoiceUpdate::Primary(choices)));
        });
        let svc = self.services.clone();
        let tx = self.tx.clone();
        std::thread::spawn(move || {
            svc.other_choices(&title, &episode, |choices| {
                let _ = tx.send(Action::Choices(generation, ChoiceUpdate::Extra(choices)));
            });
            let _ = tx.send(Action::Choices(generation, ChoiceUpdate::ExtraDone));
        });
    }
    fn current_checkpoint(&self) -> Checkpoint {
        self.mpv
            .as_ref()
            .map(|mpv| mpv.checkpoint(self.checkpoint))
            .unwrap_or(self.checkpoint)
    }
    fn refresh_choices(&self) {
        let selected = self.selected.and_then(|i| self.choices.get(i));
        let current_source = selected
            .map(|c| c.source)
            .or_else(|| self.choices.first().map(|c| c.source));
        let sources = self.available_sources();
        self.ui().combo(
            ID_STREAM_SOURCE,
            sources.iter().map(|s| s.label().into()),
            sources
                .iter()
                .position(|s| Some(*s) == current_source)
                .unwrap_or(0),
        );
        let balancers = self.available_balancers(current_source);
        let current_balancer = selected
            .map(|c| c.balancer.as_str())
            .or_else(|| balancers.first().map(String::as_str));
        self.ui().combo(
            ID_BALANCER,
            balancers.iter().cloned(),
            balancers
                .iter()
                .position(|b| Some(b.as_str()) == current_balancer)
                .unwrap_or(0),
        );
        let dubs = self.available_dubs(current_source, current_balancer);
        self.ui().combo(
            ID_DUB,
            dubs.iter().map(|i| self.choices[*i].dub.clone()),
            dubs.iter()
                .position(|i| Some(*i) == self.selected)
                .unwrap_or(0),
        );
        self.ui().enable(ID_STREAM_SOURCE, sources.len() > 1);
        self.ui().enable(ID_BALANCER, balancers.len() > 1);
        self.ui().enable(ID_DUB, dubs.len() > 1);
        let qualities = self.qualities();
        self.ui().combo(
            ID_QUALITY,
            qualities.iter().map(|q| q.to_string()),
            qualities
                .iter()
                .position(|q| *q == self.quality)
                .unwrap_or(0),
        );
        self.ui()
            .enable(ID_QUALITY, !self.play_request_active && qualities.len() > 1);
        let mirrors = self
            .mirror
            .as_ref()
            .map(|run| {
                run.items
                    .iter()
                    .map(|s| s.label().to_string())
                    .collect::<Vec<_>>()
            })
            .unwrap_or_default();
        self.ui().enable(ID_SERVER, mirrors.len() > 1);
        self.ui().combo(
            ID_SERVER,
            mirrors,
            self.mirror.as_ref().map(|m| m.index).unwrap_or_default(),
        );
    }
    fn available_sources(&self) -> Vec<Source> {
        let mut sources = vec![];
        for choice in &self.choices {
            if !sources.contains(&choice.source) {
                sources.push(choice.source);
            }
        }
        sources
    }
    fn available_balancers(&self, source: Option<Source>) -> Vec<String> {
        let mut list = vec![];
        for choice in self.choices.iter().filter(|c| Some(c.source) == source) {
            if !list.contains(&choice.balancer) {
                list.push(choice.balancer.clone());
            }
        }
        list
    }
    fn available_dubs(&self, source: Option<Source>, balancer: Option<&str>) -> Vec<usize> {
        self.choices
            .iter()
            .enumerate()
            .filter(|(_, choice)| {
                Some(choice.source) == source && Some(choice.balancer.as_str()) == balancer
            })
            .map(|(index, _)| index)
            .collect()
    }
    fn qualities(&self) -> Vec<Quality> {
        self.resolved
            .as_ref()
            .map(|choice| choice.groups.keys().rev().copied().collect())
            .unwrap_or_default()
    }
    fn pick_choice(&mut self, index: usize, requested: Quality) {
        let Some(choice) = self.choices.get(index).cloned() else {
            return;
        };
        let Some(detail) = &self.detail else {
            return;
        };
        let title = detail.title.clone();
        let episode = detail.episodes[self.episode].clone();
        self.checkpoint = self.current_checkpoint();
        self.save(false);
        self.preferred = Some((choice.source, choice.balancer.clone(), choice.dub.clone()));
        self.selected = Some(index);
        self.switch_generation += 1;
        let generation = self.switch_generation;
        self.play_request_active = true;
        self.resolved = None;
        self.mirror = None;
        if let Some(mpv) = &mut self.mpv {
            mpv.stop();
        }
        self.refresh_choices();
        self.status(&format!(
            "{} · {} — подключаем видео…",
            choice.balancer, choice.dub
        ));
        let svc = self.services.clone();
        let tx = self.tx.clone();
        let checkpoint = self.checkpoint;
        std::thread::spawn(move || {
            let work = || -> anyhow::Result<_> {
                let ready = svc.resolve(&choice, &episode, &title)?;
                let quality = select_quality(requested, &ready.groups)
                    .ok_or_else(|| anyhow::anyhow!("Поток не предоставил ни одного качества"))?;
                let list = rank_mirrors(ready.groups[&quality].clone());
                let mirrors = MirrorRun::new(list, checkpoint)
                    .ok_or_else(|| anyhow::anyhow!("У этого качества нет серверов"))?;
                Ok((ready, quality, mirrors))
            };
            let _ = tx.send(Action::Stream(generation, result(work())));
        });
    }
    fn connect_current(&mut self) {
        if let (Some(mpv), Some(run)) = (&mut self.mpv, &self.mirror) {
            self.loaded_since = Instant::now();
            self.buffering_since = None;
            let name = run.current().label().to_string();
            let load = mpv.load(run.current());
            self.status(&format!("Подключаем {name}…"));
            if let Err(err) = load {
                self.status(&err.to_string());
            }
        }
    }
    fn retry_mirror(&mut self) {
        let at = self.current_checkpoint();
        self.checkpoint = at;
        if let Some(run) = &mut self.mirror {
            if run.next_mirror(at) {
                self.connect_current();
                self.refresh_choices();
                return;
            }
        }
        if let Some(mpv) = &mut self.mpv {
            mpv.stop();
        }
        self.status(
            "Серверы выбранной озвучки не ответили. Повторите или выберите другой балансер.",
        );
    }
    fn finish_player(&mut self) {
        self.save(false);
        self.episode_generation += 1;
        self.switch_generation += 1;
        if self.fullscreen.is_some() {
            self.toggle_fullscreen();
        }
        if let Some(mpv) = &mut self.mpv {
            mpv.stop();
        }
        self.view = self.previous_player_view;
        self.render_detail();
        self.status("");
        self.layout();
        if self.dirty && self.sync_time.elapsed() >= Duration::from_secs(60) {
            self.sync();
        }
    }
    fn save(&mut self, complete: bool) {
        let Some(mpv) = &self.mpv else {
            return;
        };
        if !mpv.ready {
            return;
        }
        let Some(detail) = &self.detail else {
            return;
        };
        let title = &detail.title;
        if title.age.eq_ignore_ascii_case("rx")
            || title.age.eq_ignore_ascii_case("r_x")
            || title.genres.iter().any(|g| {
                g.trim().eq_ignore_ascii_case("hentai") || g.to_lowercase().trim() == "хентай"
            })
        {
            return;
        }
        let Some(episode) = detail.episodes.get(self.episode) else {
            return;
        };
        let Some(seconds) = mpv.double("time-pos") else {
            return;
        };
        let Some(duration) = mpv.double("duration") else {
            return;
        };
        if seconds < 3.0 || duration <= 0.0 {
            return;
        }
        let selected = self.selected.and_then(|index| self.choices.get(index));
        let progress = Progress {
            title: title.clone(),
            episode: episode.clone(),
            seconds,
            duration,
            at: now(),
            team_id: selected.and_then(|c| c.sync_team),
            dub: selected.map(|c| c.dub.clone()).unwrap_or_default(),
            completed: complete || seconds / duration > 0.94,
        };
        self.library.save_position(progress);
        let _ = self.library.save(&self.store.join("library.json"));
        self.last_save = Instant::now();
        self.dirty = true;
    }
    fn bookmark(&mut self, status: i64) {
        if let Some(detail) = &self.detail {
            let title = detail.title.clone();
            let status = if self
                .library
                .bookmarks
                .get(&title.key())
                .is_some_and(|mark| mark.status == Some(status))
            {
                None
            } else {
                Some(status)
            };
            self.library.bookmarks.insert(
                title.key(),
                Bookmark {
                    title,
                    status,
                    at: now(),
                },
            );
            let _ = self.library.save(&self.store.join("library.json"));
            self.dirty = true;
            self.status(if status.is_none() {
                "Закладка удалена"
            } else {
                "Закладка сохранена"
            });
        }
    }
    fn toggle(&mut self) {
        let current = self.current_checkpoint();
        self.checkpoint = Checkpoint::new(current.seconds, !current.paused);
        if let Some(mirror) = &mut self.mirror {
            mirror.checkpoint = self.checkpoint;
        }
        if let Some(mpv) = &self.mpv {
            if mpv.ready {
                mpv.set("pause", if self.checkpoint.paused { "yes" } else { "no" });
            }
        }
    }
    fn relative_seek(&mut self, seconds: f64) {
        if let Some(mpv) = &self.mpv {
            if mpv.ready {
                let at = mpv.double("time-pos").unwrap_or(0.0);
                let end = mpv.double("duration").unwrap_or(f64::MAX);
                mpv.seek((at + seconds).clamp(0.0, end.max(0.0)));
            }
        }
    }
    fn start_pair(&mut self) {
        self.stop_pair();
        self.pair_generation += 1;
        let generation = self.pair_generation;
        let Ok(pair) = Pairing::new() else {
            self.status("Не удалось создать QR");
            return;
        };
        self.cancel_pair = Some(pair.cancelled.clone());
        self.qr = QrCode::new(pair.uri.as_bytes()).ok();
        self.ui().text(ID_PAIR_TEXT,
            "В AnixQ на телефоне откройте «Настройки → Подключить ТВ или ПК по QR» и отсканируйте код.\r\n\r\nДля передачи YummyAnime нужен телефон с поддержкой QR для ПК. После сканирования подтвердите входы на телефоне.");
        self.status("Подключаемся к серверу сопряжения…");
        unsafe {
            InvalidateRect(self.hwnd, std::ptr::null(), 1);
        }
        let tx = self.tx.clone();
        let accounts = self.accounts.clone();
        let path = self.paired_file.clone();
        std::thread::spawn(move || {
            let res = pair.receive(accounts, &path, |status| {
                let _ = tx.send(Action::PairStatus(generation, status.into()));
            });
            let _ = tx.send(Action::Pair(generation, result(res)));
        });
    }
    fn stop_pair(&mut self) {
        if let Some(cancel) = self.cancel_pair.take() {
            cancel.store(true, Ordering::Relaxed);
        }
        self.qr = None;
        self.pair_generation += 1;
    }
    fn sync(&mut self) {
        if self.sync_running {
            return;
        }
        let Some(account) = self.accounts.github.clone() else {
            self.status("Подключите GitHub с телефона по QR.");
            return;
        };
        self.sync_running = true;
        self.sync_time = Instant::now();
        if self.view != View::Player {
            self.status("Синхронизация…");
        }
        let tx = self.tx.clone();
        let library = self.library.clone();
        std::thread::spawn(move || {
            let _ = tx.send(Action::Sync(result(sync::exchange(&account, &library))));
        });
    }
    fn drain(&mut self) {
        while let Ok(event) = self.rx.try_recv() {
            match event {
                Action::Poster(url, art) => {
                    self.poster_pending.remove(&url);
                    if self.poster_cache.len() >= 52 {
                        self.poster_cache.pop_front();
                    }
                    self.poster_cache.push_back((url, art));
                    if self.grid_view() || self.view == View::Title {
                        self.redraw();
                    }
                }
                Action::Catalog(generation, page, answer)
                    if generation == self.catalog_generation && self.network_view() =>
                {
                    self.requested = false;
                    self.ui().enable(ID_MORE, true);
                    match answer {
                        Ok(titles) => {
                            if page == 1 {
                                self.catalog.clear();
                                self.selection = None;
                                self.browse_row = 0;
                                self.hover = None;
                            }
                            for title in titles {
                                if !self
                                    .catalog
                                    .iter()
                                    .any(|v| v.source == title.source && v.id == title.id)
                                {
                                    self.catalog.push(title);
                                }
                            }
                            self.page = page;
                            self.render_catalog();
                            self.status(if self.catalog.is_empty() {
                                "Ничего не найдено"
                            } else {
                                ""
                            });
                        }
                        Err(err) => self.status(&err),
                    }
                }
                Action::Detail(generation, answer)
                    if generation == self.detail_generation && self.view != View::Player =>
                {
                    match answer {
                        Ok(detail) => {
                            if let Some(cover) = detail.title.cover.clone() {
                                self.queue_poster(cover);
                            }
                            self.detail = Some(detail);
                            self.render_detail();
                            self.status("");
                            if std::mem::take(&mut self.resume_on_detail) {
                                if let Some(index) = self.ui().selected(ID_EPISODES) {
                                    self.enter_player(index);
                                }
                            }
                        }
                        Err(err) => self.status(&err),
                    }
                }
                Action::Choices(generation, update)
                    if generation == self.episode_generation && self.view == View::Player =>
                {
                    let before = self.choices.len();
                    let choices = match update {
                        ChoiceUpdate::Primary(answer) => {
                            self.primary_done = true;
                            if let Err(message) = &answer {
                                self.status(message);
                            }
                            answer.unwrap_or_default()
                        }
                        ChoiceUpdate::Extra(choices) => choices,
                        ChoiceUpdate::ExtraDone => {
                            self.extra_done = true;
                            Vec::new()
                        }
                    };
                    for choice in choices {
                        if !self
                            .choices
                            .iter()
                            .any(|old| old.source == choice.source && old.id == choice.id)
                        {
                            self.choices.push(choice);
                        }
                    }
                    if self.selected.is_none() && self.primary_done {
                        if self.choices.is_empty() {
                            if self.extra_done {
                                self.status("Для этой серии не найдено доступного видео.");
                            }
                        } else {
                            let detail = self.detail.as_ref().unwrap();
                            let saved = self
                                .library
                                .position(&detail.title, &detail.episodes[self.episode]);
                            let preference =
                                self.preferred.as_ref().and_then(|(source, balancer, dub)| {
                                    self.choices.iter().position(|c| {
                                        &c.source == source
                                            && &c.balancer == balancer
                                            && &c.dub == dub
                                    })
                                });
                            let candidate = preference
                                .or_else(|| {
                                    saved.and_then(|entry| {
                                        self.choices
                                            .iter()
                                            .position(|choice| choice.dub == entry.dub)
                                    })
                                })
                                .or_else(|| {
                                    self.choices
                                        .iter()
                                        .position(|choice| choice.source == detail.title.source)
                                })
                                .unwrap_or(0);
                            self.pick_choice(candidate, self.quality);
                        }
                    }
                    if before != self.choices.len() {
                        self.refresh_choices();
                    }
                }
                Action::Stream(generation, answer)
                    if generation == self.switch_generation && self.view == View::Player =>
                {
                    self.play_request_active = false;
                    match answer {
                        Ok((choice, quality, mut mirrors)) => {
                            mirrors.checkpoint = self.checkpoint;
                            self.resolved = Some(choice);
                            self.quality = quality;
                            self.mirror = Some(mirrors);
                            self.connect_current();
                        }
                        Err(err) => self.status(&err),
                    }
                    self.refresh_choices();
                }
                Action::PairStatus(generation, status)
                    if generation == self.pair_generation && self.view == View::Pair =>
                {
                    self.status(&status)
                }
                Action::Pair(generation, res)
                    if generation == self.pair_generation && self.view == View::Pair =>
                {
                    self.qr = None;
                    match res {
                        Ok(accounts) => {
                            self.accounts = accounts;
                            if let Ok(services) = Services::new(self.accounts.clone()) {
                                self.services = services;
                            }
                            self.refresh_pair_details();
                            if self.accounts.github.is_some() {
                                self.sync();
                            }
                        }
                        Err(err) => self.status(&err),
                    }
                    unsafe {
                        InvalidateRect(self.hwnd, std::ptr::null(), 1);
                    }
                }
                Action::Sync(answer) => {
                    self.sync_running = false;
                    match answer {
                        Ok((account, doc)) => {
                            if self
                                .accounts
                                .github
                                .as_ref()
                                .is_some_and(|current| current.token == account.token)
                            {
                                self.accounts.github = Some(account);
                                let _ = save_accounts(&self.paired_file, &self.accounts);
                                sync::import(&doc, &mut self.library);
                                let _ = self.library.save(&self.store.join("library.json"));
                                if self.view != View::Player {
                                    self.status("Синхронизировано с телефоном");
                                }
                            }
                        }
                        Err(err) => {
                            if self.view != View::Player {
                                self.status(&format!("Синхронизация: {err}"));
                            }
                        }
                    }
                }
                _ => {}
            }
        }
    }
    fn refresh_pair_details(&self) {
        let list = [
            ("GitHub", self.accounts.github.is_some()),
            ("AnimeLib", self.accounts.animelib.is_some()),
            ("Шикимори", self.accounts.shiki.is_some()),
            ("YummyAnime", self.accounts.yummy.is_some()),
        ];
        let value = list
            .iter()
            .map(|(name, on)| {
                format!(
                    "{name}  ·  {}",
                    if *on {
                        "подключён"
                    } else {
                        "нет входа"
                    }
                )
            })
            .collect::<Vec<_>>()
            .join("\r\n");
        self.ui().text(ID_PAIR_TEXT, &value);
    }
    fn tick(&mut self) {
        if self.view == View::Search
            && self
                .search_pending
                .is_some_and(|at| at.elapsed() >= Duration::from_millis(330))
        {
            self.search_pending = None;
            if self.ui().input(ID_SEARCH_TEXT).trim() != self.search {
                self.command(ID_SEARCH, BN_CLICKED as u16);
            }
        }

        self.drain();
        if self.accounts.github.is_some() && self.sync_time.elapsed() >= Duration::from_secs(120) {
            self.sync();
        }
        if self.view != View::Player {
            return;
        }
        loop {
            let Some(event) = self.mpv.as_mut().and_then(Mpv::event) else {
                break;
            };
            match event {
                PlayerEvent::Loaded => {
                    let Some(run) = &self.mirror else {
                        continue;
                    };
                    let mpv = self.mpv.as_ref().unwrap();
                    mpv.restore(run.checkpoint);
                    mpv.set("volume", &self.library.volume.unwrap_or(78.0).to_string());
                    let speed = [0.75, 1.0, 1.25, 1.5, 2.0]
                        [self.ui().selected(ID_SPEED).unwrap_or(1).min(4)];
                    mpv.set("speed", &speed.to_string());
                    if let Some(choice) = &self.resolved {
                        for (name, url) in &choice.subtitles {
                            mpv.command(&["sub-add", url.as_str(), "auto", name]);
                        }
                    }
                    self.status(&format!("{}   ·   {}", run.current().label(), self.quality));
                }
                PlayerEvent::Error => self.retry_mirror(),
                PlayerEvent::Ended => {
                    self.save(true);
                    if self
                        .detail
                        .as_ref()
                        .is_some_and(|d| self.episode + 1 < d.episodes.len())
                    {
                        self.enter_player(self.episode + 1);
                    } else {
                        self.status("Серия просмотрена");
                    }
                }
            }
        }
        let Some(mpv) = &self.mpv else {
            return;
        };
        if mpv.loading && self.loaded_since.elapsed() >= Duration::from_secs(12) {
            self.retry_mirror();
            return;
        }
        if !mpv.ready {
            return;
        }
        let checkpoint = mpv.checkpoint(self.checkpoint);
        let duration = mpv.double("duration").unwrap_or(0.0);
        let position = checkpoint.seconds;
        self.checkpoint = checkpoint;
        self.ui()
            .text(ID_PLAY, if checkpoint.paused { "▶" } else { "Ⅱ" });
        if !self.seek_preview && duration > 0.0 {
            self.ui().set_slider(
                ID_TIMELINE,
                (position / duration * 1000.0).clamp(0.0, 1000.0) as i32,
            );
            self.ui().text(
                ID_POSITION,
                &format!("{} / {}", clock(position), clock(duration)),
            );
        }
        let skip = self.resolved.as_ref().and_then(|choice| {
            choice
                .segments
                .iter()
                .find(|marker| position >= marker.from && position < marker.to - 1.0)
        });
        self.ui().enable(ID_SKIP, skip.is_some());
        if let Some(skip) = skip {
            self.ui().text(
                ID_SKIP,
                if skip.opening {
                    "Пропустить опенинг"
                } else {
                    "Пропустить эндинг"
                },
            );
        }
        if !checkpoint.paused && mpv.flag("paused-for-cache") {
            if self.buffering_since.get_or_insert(Instant::now()).elapsed() > Duration::from_secs(8)
            {
                self.retry_mirror();
                return;
            }
        } else {
            self.buffering_since = None;
        }
        if !checkpoint.paused && self.last_save.elapsed() >= Duration::from_secs(5) {
            self.save(false);
        }
    }
    fn command(&mut self, id: usize, notice: u16) {
        if self.view == View::Search && id == ID_SEARCH_TEXT && notice == EN_CHANGE as u16 {
            self.search_pending = Some(Instant::now());
            return;
        }
        if notice == CBN_SELCHANGE as u16 {
            match id {
                ID_SORT | ID_KIND => {
                    let index = self.ui().selected(id).unwrap_or(0);
                    if id == ID_SORT {
                        self.catalog_options.sort =
                            CatalogSort::ALL[index.min(CatalogSort::ALL.len() - 1)];
                    } else {
                        self.catalog_options.kind = KINDS[index.min(KINDS.len() - 1)];
                    }
                    self.load_catalog(String::new(), 1);
                }

                ID_SOURCE => {
                    if let Some(source) = self
                        .ui()
                        .selected(id)
                        .and_then(|i| Source::ALL.get(i))
                        .copied()
                    {
                        if self.view == View::Search {
                            self.search_source = source;
                        } else {
                            self.library.source = source;
                            let _ = self.library.save(&self.store.join("library.json"));
                        }
                        if self.view == View::Catalog {
                            self.catalog_options = CatalogOptions::default();
                            self.ui().select(ID_SORT, 0);
                            self.ui().select(ID_KIND, 0);
                        }
                        self.catalog.clear();
                        self.browse_row = 0;
                        self.hover = None;
                        self.selection = None;
                        self.render_catalog();
                        self.detail = None;
                        let query = if self.view == View::Search {
                            self.ui().input(ID_SEARCH_TEXT).trim().to_owned()
                        } else {
                            String::new()
                        };
                        if self.view != View::Search || query.chars().count() >= 2 {
                            self.load_catalog(query, 1);
                        }
                    }
                }
                ID_STREAM_SOURCE => {
                    if let Some(source) = self
                        .ui()
                        .selected(id)
                        .and_then(|i| self.available_sources().get(i).copied())
                    {
                        let name = self
                            .choices
                            .get(self.selected.unwrap_or(usize::MAX))
                            .map(|choice| choice.dub.as_str());
                        let index = self
                            .choices
                            .iter()
                            .position(|choice| {
                                choice.source == source && Some(choice.dub.as_str()) == name
                            })
                            .or_else(|| {
                                self.choices
                                    .iter()
                                    .position(|choice| choice.source == source)
                            });
                        if let Some(index) = index {
                            self.pick_choice(index, self.quality);
                        }
                    }
                }
                ID_BALANCER => {
                    let source = self.selected.map(|i| self.choices[i].source);
                    let balancers = self.available_balancers(source);
                    if let Some(name) = self.ui().selected(id).and_then(|i| balancers.get(i)) {
                        let list = self.available_dubs(source, Some(name));
                        let dub = self.selected.map(|i| &self.choices[i].dub);
                        if let Some(index) = list
                            .iter()
                            .copied()
                            .find(|i| Some(&self.choices[*i].dub) == dub)
                            .or_else(|| list.first().copied())
                        {
                            self.pick_choice(index, self.quality);
                        }
                    }
                }
                ID_DUB => {
                    if let Some(choice) = self.selected.map(|i| &self.choices[i]) {
                        let entries =
                            self.available_dubs(Some(choice.source), Some(&choice.balancer));
                        if let Some(index) =
                            self.ui().selected(id).and_then(|i| entries.get(i)).copied()
                        {
                            self.pick_choice(index, self.quality);
                        }
                    }
                }
                ID_QUALITY => {
                    if let (Some(index), Some(quality)) = (
                        self.selected,
                        self.ui()
                            .selected(id)
                            .and_then(|i| self.qualities().get(i).copied()),
                    ) {
                        self.library.quality = Some(quality.0);
                        let _ = self.library.save(&self.store.join("library.json"));
                        self.pick_choice(index, quality);
                    }
                }
                ID_SERVER => {
                    let at = self.current_checkpoint();
                    self.save(false);
                    if let (Some(index), Some(run)) = (self.ui().selected(id), &mut self.mirror) {
                        if index < run.items.len() && index != run.index {
                            run.index = index;
                            run.checkpoint = at;
                            self.connect_current();
                        }
                    }
                }
                ID_SPEED => {
                    if let Some(mpv) = &self.mpv {
                        let speed =
                            [0.75, 1.0, 1.25, 1.5, 2.0][self.ui().selected(id).unwrap_or(1).min(4)];
                        mpv.set("speed", &speed.to_string());
                    }
                }
                _ => {}
            }
            return;
        }
        if id == ID_EPISODES && notice == LBN_DBLCLK as u16 {
            if let Some(index) = self.ui().selected(id) {
                self.enter_player(index);
            }
            return;
        }
        if notice != BN_CLICKED as u16 {
            return;
        }
        match id {
            id if SEARCH_SOURCES.contains(&id) => {
                let index = SEARCH_SOURCES
                    .iter()
                    .position(|button| *button == id)
                    .unwrap();
                self.search_source = Source::ALL[index];
                self.catalog.clear();
                self.browse_row = 0;
                for button in SEARCH_SOURCES {
                    unsafe {
                        InvalidateRect(self.ui().get(button), std::ptr::null(), 0);
                    }
                }
                self.command(ID_SEARCH, BN_CLICKED as u16);
            }
            ID_HOME => self.navigate(View::Home),
            ID_CATALOG | ID_HOME_CATALOG => self.navigate(View::Catalog),
            ID_SEARCH_TAB => {
                self.navigate(View::Search);
                unsafe {
                    SetFocus(self.ui().get(ID_SEARCH_TEXT));
                }
            }
            ID_LIBRARY => self.navigate(View::History),
            ID_FEATURE => self.open_card(0),
            ID_HISTORY => self.navigate(View::History),
            ID_BOOKMARKS => self.navigate(View::Bookmarks),
            ID_PAIR => {
                self.previous_view = self.view;
                self.navigate(View::Pair);
            }
            ID_SYNC => self.sync(),
            ID_LOOK => self.choose_appearance(),
            ID_AIRING | ID_RELEASED | ID_ANNOUNCED => {
                let status = Some((id - ID_AIRING + 1) as u8);
                self.catalog_options.status = if self.catalog_options.status == status {
                    None
                } else {
                    status
                };
                for button in STATUSES {
                    unsafe {
                        InvalidateRect(self.ui().get(button), std::ptr::null(), 0);
                    }
                }
                self.load_catalog(String::new(), 1);
            }
            ID_SEARCH => {
                self.search_pending = None;
                let text = self.ui().input(ID_SEARCH_TEXT).trim().to_owned();
                if text.chars().count() >= 2 {
                    self.load_catalog(text, 1);
                } else {
                    self.catalog_generation += 1;
                    self.requested = false;
                    self.catalog.clear();
                    self.browse_row = 0;
                    self.search.clear();
                    self.status("");
                    self.render_catalog();
                }
            }
            ID_MORE => self.load_catalog(self.search.clone(), self.page + 1),
            ID_OPEN => {
                if let Some(index) = self.ui().selected(ID_EPISODES) {
                    self.enter_player(index);
                }
            }
            ID_BOOKMARK => self.bookmark(22),
            ID_MARK => self.bookmark(24),
            ID_BACK => match self.view {
                View::Player => self.finish_player(),
                View::Pair => self.navigate(self.previous_view),
                View::Title => self.return_to_grid(),
                _ => self.navigate(View::Catalog),
            },
            ID_PLAY => self.toggle(),
            ID_SEEK_BACK => self.relative_seek(-10.0),
            ID_SEEK_FORWARD => self.relative_seek(10.0),
            ID_PREVIOUS => {
                if self.episode > 0 {
                    self.enter_player(self.episode - 1);
                }
            }
            ID_NEXT => {
                if self
                    .detail
                    .as_ref()
                    .is_some_and(|d| self.episode + 1 < d.episodes.len())
                {
                    self.enter_player(self.episode + 1);
                }
            }
            ID_EPISODE_PAGE_BACK => self.change_episode_page(-1),
            ID_EPISODE_PAGE_NEXT => self.change_episode_page(1),
            ID_SCREEN => self.toggle_fullscreen(),
            ID_RETRY => {
                if let Some(index) = self.selected {
                    self.pick_choice(index, self.quality);
                } else {
                    self.enter_player(self.episode);
                }
            }
            ID_SKIP => {
                if let Some(mpv) = &self.mpv {
                    let at = mpv.double("time-pos").unwrap_or_default();
                    if let Some(marker) = self
                        .resolved
                        .as_ref()
                        .and_then(|c| c.segments.iter().find(|m| at >= m.from && at < m.to))
                    {
                        mpv.seek(marker.to);
                    }
                }
            }
            ID_SUB => {
                if let Some(mpv) = &self.mpv {
                    mpv.command(&["cycle", "sub-visibility"]);
                }
            }
            ID_REFRESH => self.start_pair(),
            ID_RESET_LOGINS => {
                if unsafe {
                    MessageBoxW(
                        self.hwnd,
                        wide("Отключить аккаунты на этом компьютере? История останется.").as_ptr(),
                        wide("AnixQ").as_ptr(),
                        MB_YESNO | MB_ICONQUESTION,
                    )
                } == IDYES
                {
                    self.stop_pair();
                    self.accounts = Accounts::default();
                    let _ = save_accounts(&self.paired_file, &self.accounts);
                    if let Ok(services) = Services::new(self.accounts.clone()) {
                        self.services = services;
                    }
                    self.refresh_pair_details();
                    self.status("Аккаунты отключены");
                    unsafe {
                        InvalidateRect(self.hwnd, std::ptr::null(), 1);
                    }
                }
            }
            _ => {}
        }
    }
    fn scroll(&mut self, id: usize, action: u16) {
        if id == ID_VOLUME {
            let at = self.ui().slider(id);
            if let Some(mpv) = &self.mpv {
                mpv.set("volume", &at.to_string());
            }
            self.library.volume = Some(at);
            if action == TB_ENDTRACK as u16 {
                let _ = self.library.save(&self.store.join("library.json"));
            }
        }
        if id == ID_TIMELINE {
            let Some(mpv) = &self.mpv else {
                return;
            };
            if !mpv.ready {
                return;
            }
            let end = mpv.double("duration").unwrap_or_default();
            if end <= 0.0 {
                return;
            }
            let position = end * self.ui().slider(id) / 1000.0;
            self.seek_preview = action == TB_THUMBTRACK as u16;
            if self.seek_preview {
                self.ui().text(
                    ID_POSITION,
                    &format!("{} / {}", clock(position), clock(end)),
                );
            } else {
                mpv.seek(position);
            }
        }
    }
    fn layout(&self) {
        let Some(ui) = self.ui.as_ref() else {
            return;
        };
        let rect = self.client_rect();
        let (w, h) = (rect.right, rect.bottom);
        if w < 100 || h < 100 {
            return;
        }
        let put = |id, x, y, w, h| ui.place(id, x, y, w, h);
        if self.fullscreen.is_some() {
            for id in ui.controls.keys().copied().filter(|id| *id != ID_VIDEO) {
                ui.hide(id);
            }
            put(ID_VIDEO, 0, 0, w, h);
            self.redraw();
            return;
        }
        let mut visible = vec![ID_STATUS];
        let navigation = self.grid_view() || self.view == View::Pair;
        if navigation {
            visible.extend([ID_HOME, ID_CATALOG, ID_SEARCH_TAB, ID_LIBRARY]);
        }
        if self.grid_view() {
            visible.extend([ID_LOOK, ID_PAIR, ID_SYNC]);
        }
        match self.view {
            View::Home => {
                visible.push(ID_HOME_CATALOG);
                if self.home_feature() {
                    visible.push(ID_FEATURE);
                }
            }
            View::Catalog => {
                visible.extend([ID_SOURCE, ID_MORE]);
                if self.library.source != Source::Libria {
                    visible.extend([ID_SORT, ID_KIND, ID_AIRING, ID_RELEASED, ID_ANNOUNCED]);
                }
            }
            View::Search => {
                visible.extend([ID_SEARCH_TEXT, ID_SEARCH, ID_MORE]);
                visible.extend(SEARCH_SOURCES);
            }
            View::History | View::Bookmarks => visible.extend([ID_HISTORY, ID_BOOKMARKS]),
            View::Title => visible.extend([ID_BACK, ID_SUMMARY, ID_OPEN, ID_BOOKMARK, ID_MARK]),
            View::Player => visible.extend([
                ID_BACK,
                ID_TITLE,
                ID_PLAYER_INFO,
                ID_VIDEO,
                ID_EPISODES,
                ID_TIMELINE,
                ID_POSITION,
                ID_PLAY,
                ID_SEEK_BACK,
                ID_SEEK_FORWARD,
                ID_PREVIOUS,
                ID_NEXT,
                ID_SPEED,
                ID_SCREEN,
                ID_SKIP,
                ID_SUB,
                ID_VOLUME,
                ID_STREAM_SOURCE,
                ID_BALANCER,
                ID_DUB,
                ID_QUALITY,
                ID_SERVER,
                ID_RETRY,
            ]),
            View::Pair => {
                visible.extend([ID_TITLE, ID_PAIR_TEXT, ID_REFRESH, ID_RESET_LOGINS, ID_BACK])
            }
        }
        for id in ui.controls.keys() {
            if !visible.contains(id) {
                ui.hide(*id);
            }
        }
        if navigation {
            let outer = self.nav_rect();
            let cell = (outer.right - outer.left - 10) / 4;
            for (index, id) in [ID_HOME, ID_CATALOG, ID_SEARCH_TAB, ID_LIBRARY]
                .into_iter()
                .enumerate()
            {
                put(
                    id,
                    outer.left + 5 + index as i32 * cell,
                    outer.top + 5,
                    cell - 3,
                    46,
                );
                unsafe {
                    InvalidateRect(ui.get(id), std::ptr::null(), 0);
                }
            }
        }
        if self.grid_view() {
            put(ID_LOOK, w - c::PAD - 403, 20, 121, 38);
            put(ID_PAIR, w - c::PAD - 273, 20, 132, 38);
            put(ID_SYNC, w - c::PAD - 133, 20, 133, 38);
        }
        put(
            ID_STATUS,
            c::PAD,
            h - if navigation { c::NAV_HEIGHT + 20 } else { 28 },
            w - c::PAD * 2 - 100,
            19,
        );
        match self.view {
            View::Home => {
                let grid = self.grid();
                put(ID_HOME_CATALOG, w - c::PAD - 125, grid.top - 51, 125, 35);
                if self.home_feature() {
                    let feature = self.home_hero();
                    put(ID_FEATURE, feature.left + 25, feature.bottom - 61, 171, 43);
                }
            }
            View::Catalog => {
                put(ID_SOURCE, c::PAD, 83, 171, 230);
                put(ID_MORE, w - c::PAD - 93, 83, 93, 39);
                if self.library.source != Source::Libria {
                    put(ID_SORT, c::PAD + 182, 83, 161, 190);
                    put(ID_KIND, c::PAD + 354, 83, 157, 250);
                    for (i, id) in STATUSES.into_iter().enumerate() {
                        put(id, c::PAD + i as i32 * 119, 134, 108, 38);
                    }
                }
            }
            View::Search => {
                put(ID_SEARCH_TEXT, c::PAD + 39, 93, w - c::PAD * 2 - 148, 22);
                put(ID_SEARCH, w - c::PAD - 89, 84, 89, 40);
                for (i, id) in SEARCH_SOURCES.into_iter().enumerate() {
                    put(id, c::PAD + i as i32 * 127, 136, 117, 38);
                }
                put(ID_MORE, w - c::PAD - 93, 140, 93, 37);
                ui.enable(ID_MORE, !self.search.is_empty() && !self.requested);
            }
            View::History | View::Bookmarks => {
                put(ID_HISTORY, c::PAD, 74, 113, 37);
                put(ID_BOOKMARKS, c::PAD + 122, 74, 122, 37);
                for id in [ID_HISTORY, ID_BOOKMARKS] {
                    unsafe {
                        InvalidateRect(ui.get(id), std::ptr::null(), 0);
                    }
                }
            }
            View::Title => {
                let poster = self.title_poster();
                let x = poster.right + 33;
                put(ID_BACK, c::PAD, 20, 118, 36);
                put(ID_OPEN, x, 198, 217, 41);
                put(ID_BOOKMARK, x + 228, 198, 127, 41);
                put(ID_MARK, x + 366, 198, 132, 41);
                let desc = self.description_height();
                put(ID_SUMMARY, x + 12, 277, w - x - c::PAD - 24, desc - 12);
                unsafe {
                    ShowScrollBar(ui.get(ID_SUMMARY), SB_VERT, i32::from(desc > 75));
                }
                if self.episode_page_count() > 1 {
                    put(ID_EPISODE_PAGE_BACK, w - c::PAD - 76, 281 + desc, 32, 29);
                    put(ID_EPISODE_PAGE_NEXT, w - c::PAD - 34, 281 + desc, 34, 29);
                    ui.enable(ID_EPISODE_PAGE_BACK, self.episode_page > 0);
                    ui.enable(
                        ID_EPISODE_PAGE_NEXT,
                        self.episode_page + 1 < self.episode_page_count(),
                    );
                }
            }
            View::Pair => {
                put(ID_TITLE, 392, 110, w - 431, 48);
                put(ID_PAIR_TEXT, 392, 176, (w - 428).min(630), 170);
                put(ID_REFRESH, 392, 359, 138, 39);
                put(ID_RESET_LOGINS, 542, 359, 194, 39);
                put(ID_BACK, 392, 416, 138, 37);
            }
            View::Player => {
                let video = self.video_rect();
                let tools = h - 137;
                put(ID_BACK, 22, 18, 110, 37);
                put(ID_TITLE, 153, 10, w - 330, 41);
                put(ID_PLAYER_INFO, 155, 48, w - 333, 22);
                put(ID_SCREEN, w - 151, 18, 129, 37);
                put(
                    ID_VIDEO,
                    video.left,
                    video.top,
                    video.right - video.left,
                    video.bottom - video.top,
                );
                let available = video.bottom - video.top - 45;
                let content = self
                    .detail
                    .as_ref()
                    .map(|detail| detail.episodes.len() as i32 * 40)
                    .unwrap_or(available);
                put(
                    ID_EPISODES,
                    video.right + 15,
                    video.top + 44,
                    w - video.right - 38,
                    available.min(content),
                );
                put(ID_TIMELINE, 24, h - 166, w - 187, 24);
                put(ID_POSITION, w - 147, h - 162, 125, 22);
                let center = (w / 2).max(447);
                put(ID_SEEK_BACK, center - 111, tools, 64, 37);
                put(ID_PLAY, center - 38, tools, 76, 37);
                put(ID_SEEK_FORWARD, center + 47, tools, 64, 37);
                put(ID_SPEED, 22, tools, 69, 225);
                put(ID_SUB, 100, tools, 101, 37);
                put(ID_VOLUME, 211, tools + 5, 116, 28);
                if w >= 1040 {
                    put(ID_SKIP, w - 371, tools, 121, 37);
                } else {
                    put(ID_SKIP, w - 279, 18, 117, 37);
                }
                put(ID_PREVIOUS, w - 235, tools, 42, 37);
                put(ID_NEXT, w - 186, tools, 42, 37);
                put(ID_RETRY, w - 134, tools, 112, 37);
                let choices = [ID_STREAM_SOURCE, ID_BALANCER, ID_DUB, ID_QUALITY, ID_SERVER];
                for (i, id) in choices.into_iter().enumerate() {
                    let step = (w - 44) / 5;
                    put(id, 22 + i as i32 * step, h - 70, step - 10, 260);
                }
                ui.enable(ID_PREVIOUS, self.episode > 0);
                ui.enable(
                    ID_NEXT,
                    self.detail
                        .as_ref()
                        .is_some_and(|d| self.episode + 1 < d.episodes.len()),
                );
            }
        }
        self.redraw();
    }

    fn video_rect(&self) -> RECT {
        let r = self.client_rect();
        let side = (r.right / 5).clamp(176, 274) + 14;
        c::bounds(22, 79, r.right - side - 44, (r.bottom - 251).max(130))
    }

    fn description_height(&self) -> i32 {
        match &self.detail {
            Some(detail) if detail.title.synopsis.trim().is_empty() && detail.issue.is_none() => 66,
            Some(_) => (self.client_rect().bottom / 7).clamp(81, 127),
            None => 58,
        }
    }

    fn episode_columns(&self) -> usize {
        ((self.client_rect().right - self.title_poster().right - 67) / 113).clamp(3, 8) as usize
    }

    fn episode_page_count(&self) -> usize {
        self.detail
            .as_ref()
            .map(|detail| detail.episodes.len().div_ceil(self.episode_columns() * 2))
            .unwrap_or(0)
    }

    fn change_episode_page(&mut self, step: i32) {
        self.episode_page = self
            .episode_page
            .saturating_add_signed(step as isize)
            .min(self.episode_page_count().saturating_sub(1));
        self.layout();
    }

    fn episode_card(&self, offset: usize) -> RECT {
        let w = self.client_rect().right;
        let x = self.title_poster().right + 33;
        let cols = self.episode_columns();
        let stride = (w - x - c::PAD + 10) / cols as i32;
        c::bounds(
            x + (offset % cols) as i32 * stride,
            319 + self.description_height() + (offset / cols) as i32 * 65,
            stride - 10,
            55,
        )
    }

    fn title_episode_at(&self, x: i32, y: i32) -> Option<usize> {
        let count = self.detail.as_ref()?.episodes.len();
        let page = self.episode_columns() * 2;
        (0..page)
            .find(|offset| c::contains(self.episode_card(*offset), x, y))
            .map(|offset| self.episode_page * page + offset)
            .filter(|index| *index < count)
    }

    fn title_poster(&self) -> RECT {
        let r = self.client_rect();
        let width = (r.right / 4).clamp(205, 278).min((r.bottom - 148) * 2 / 3);
        c::bounds(c::PAD, 103, width, width * 3 / 2)
    }

    fn paint(&self) {
        unsafe {
            let mut paint = PAINTSTRUCT::default();
            let dc = BeginPaint(self.hwnd, &mut paint);
            let area = self.client_rect();
            if self.fullscreen.is_some() {
                FillRect(dc, &paint.rcPaint, GetStockObject(BLACK_BRUSH).cast());
            } else {
                FillRect(dc, &paint.rcPaint, self.ui().brush);
                match self.view {
                    View::Home | View::Catalog | View::Search | View::History | View::Bookmarks => {
                        self.paint_grid(dc, area)
                    }
                    View::Title => self.paint_title(dc, area),
                    View::Player => self.paint_player(dc, area),
                    View::Pair => self.paint_pair(dc),
                }
            }
            EndPaint(self.hwnd, &paint);
        }
    }

    fn refresh_appearance_labels(&self) {
        self.ui().text(
            ID_HOME,
            if c::classic() {
                "Главная"
            } else {
                "Витрина"
            },
        );
        self.ui().text(
            ID_LIBRARY,
            if c::classic() {
                "Медиатека"
            } else {
                "Моё"
            },
        );
        self.ui().text(
            ID_FEATURE,
            if c::classic() {
                "▶   Смотреть"
            } else {
                "Открыть тайтл  ›"
            },
        );
    }

    fn choose_appearance(&mut self) {
        unsafe {
            let menu = CreatePopupMenu();
            if menu.is_null() {
                return;
            }
            for (id, label, theme) in [
                (1, "Классический", Appearance::Classic),
                (2, "Кинозал", Appearance::Cinema),
            ] {
                let flags = MF_STRING
                    | if self.library.appearance == theme {
                        MF_CHECKED
                    } else {
                        0
                    };
                AppendMenuW(menu, flags, id, wide(label).as_ptr());
            }
            let mut button = RECT::default();
            GetWindowRect(self.ui().get(ID_LOOK), &mut button);
            let selected = TrackPopupMenu(
                menu,
                TPM_RETURNCMD | TPM_NONOTIFY | TPM_RIGHTALIGN,
                button.right,
                button.bottom,
                0,
                self.hwnd,
                std::ptr::null(),
            );
            DestroyMenu(menu);
            let next = match selected {
                1 => Appearance::Classic,
                2 => Appearance::Cinema,
                _ => return,
            };
            if self.library.appearance == next {
                return;
            }
            self.library.appearance = next;
            c::use_appearance(next);
            if let Some(ui) = &mut self.ui {
                ui.change_appearance();
            }
            self.refresh_appearance_labels();
            if let Err(error) = self.library.save(&self.store.join("library.json")) {
                self.status(&format!("Не удалось сохранить оформление: {error}"));
            }
            self.layout();
            RedrawWindow(
                self.hwnd,
                std::ptr::null(),
                std::ptr::null_mut(),
                RDW_INVALIDATE | RDW_ALLCHILDREN | RDW_ERASE,
            );
        }
    }

    fn nav_rect(&self) -> RECT {
        let area = self.client_rect();
        let width = if c::classic() {
            area.right
        } else {
            (area.right - c::PAD * 2).min(620)
        };
        c::bounds(
            (area.right - width) / 2,
            area.bottom - c::NAV_HEIGHT + if c::classic() { 3 } else { 6 },
            width,
            if c::classic() { c::NAV_HEIGHT } else { 56 },
        )
    }

    fn paint_navigation(&self, dc: HDC) {
        let ui = self.ui();
        let header = match self.view {
            View::Home => "AnixQ",
            View::Catalog => "Каталог",
            View::Search => "Найти аниме",
            View::History | View::Bookmarks => {
                if c::classic() {
                    "Медиатека"
                } else {
                    "Моё"
                }
            }
            View::Pair => "AnixQ",
            _ => "",
        };
        c::label(
            dc,
            ui.heading,
            header,
            c::bounds(c::PAD, 14, 440, 51),
            c::ink(),
            DT_SINGLELINE | DT_VCENTER,
        );
        let nav = self.nav_rect();
        if c::classic() {
            c::fill(dc, nav, c::nav_surface());
            c::fill(
                dc,
                c::bounds(nav.left, nav.top, nav.right - nav.left, 1),
                c::stroke(),
            );
        } else {
            c::rounded(dc, nav, c::raised(), c::stroke(), 23);
        }
    }

    fn paint_grid(&self, dc: HDC, area: RECT) {
        self.paint_navigation(dc);
        let ui = self.ui();
        let grid = self.grid();
        if self.home_feature() {
            if let Some(title) = self.catalog.first() {
                self.paint_hero(dc, title);
            }
            if self.home_resume() {
                self.paint_continue(dc);
            }
        }
        if self.view == View::Home {
            c::label(
                dc,
                ui.heading,
                "Новые серии",
                c::bounds(c::PAD, grid.top - 54, area.right - 220, 39),
                c::ink(),
                DT_SINGLELINE | DT_VCENTER,
            );
        }
        if self.view == View::Search {
            c::rounded(
                dc,
                c::bounds(c::PAD, 84, area.right - c::PAD * 2 - 100, 40),
                c::surface(),
                c::stroke(),
                14,
            );
            draw_icon(dc, 2, c::PAD + 12, 95, c::ticket());
            if self.catalog.is_empty() && self.search.is_empty() {
                c::label(
                    dc,
                    ui.font,
                    "Введите название тайтла",
                    c::bounds(c::PAD, 224, 400, 30),
                    c::muted(),
                    DT_SINGLELINE,
                );
            }
        }
        let saved = unsafe { SaveDC(dc) };
        if saved == 0 {
            return;
        }
        unsafe {
            IntersectClipRect(
                dc,
                c::PAD - 2,
                grid.top - 2,
                area.right - c::PAD + 2,
                grid.end,
            );
        }
        let first = grid.first(self.browse_row);
        for (offset, title) in self
            .catalog
            .iter()
            .skip(first)
            .take(grid.cols * grid.rows())
            .enumerate()
        {
            let rect = grid.card(offset);
            let index = first + offset;
            let active =
                self.hover == Some(index) || (self.catalog_focus && self.selection == Some(index));
            if active {
                c::rounded(dc, rect, c::raised(), c::ticket(), 13);
            }
            let art = c::bounds(rect.left + 2, rect.top + 2, grid.width - 4, grid.art);
            c::art_panel(dc, self.poster(title), art, 11);
            if let Some(rating) = title.rating.filter(|score| *score > 0.0) {
                let badge = c::bounds(rect.right - 56, rect.top + 9, 45, 24);
                c::rounded(dc, badge, c::bg(), c::bg(), 9);
                c::label(
                    dc,
                    ui.small,
                    &format!("{:.1}", rating),
                    badge,
                    c::ticket(),
                    DT_SINGLELINE | DT_CENTER | DT_VCENTER,
                );
            }
            c::label(
                dc,
                ui.strong,
                &title.name,
                c::bounds(rect.left + 10, art.bottom + 6, grid.width - 20, 36),
                c::ink(),
                DT_WORDBREAK | DT_END_ELLIPSIS,
            );
            let year = title
                .year
                .map(|year| format!("{year}  ·  "))
                .unwrap_or_default();
            let meta = if self.view == View::History {
                self.library
                    .recent()
                    .into_iter()
                    .find(|row| row.title.key() == title.key())
                    .map(|row| format!("Серия {}  ·  {}", row.episode.number, clock(row.seconds)))
                    .unwrap_or_else(|| format!("{year}{}", title.source.label()))
            } else {
                format!("{year}{}", title.source.label())
            };
            c::label(
                dc,
                ui.small,
                &meta,
                c::bounds(rect.left + 10, art.bottom + 43, grid.width - 20, 19),
                c::muted(),
                DT_SINGLELINE | DT_END_ELLIPSIS | DT_VCENTER,
            );
        }
        unsafe {
            RestoreDC(dc, saved);
        }
    }

    fn paint_hero(&self, dc: HDC, title: &Title) {
        let ui = self.ui();
        let rect = self.home_hero();
        c::art_panel(dc, self.poster(title), rect, 26);
        let saved = unsafe { SaveDC(dc) };
        if saved == 0 {
            return;
        }
        unsafe {
            let region =
                CreateRoundRectRgn(rect.left, rect.top, rect.right + 1, rect.bottom + 1, 26, 26);
            ExtSelectClipRgn(dc, region, RGN_AND);
            DeleteObject(region);
        }
        if !c::classic() {
            c::shade(dc, rect, true, false);
        }
        c::shade(dc, rect, false, true);
        let x = rect.left + 25;
        let width = if c::classic() {
            rect.right - x - 25
        } else {
            (rect.right - x) * 2 / 3
        };
        let alignment = if c::classic() { DT_CENTER } else { DT_LEFT };
        let meta = match title.year.filter(|year| *year > 0) {
            Some(year) => format!("{}  ·  {year}", title.source.label()),
            None => title.source.label().into(),
        };
        c::label(
            dc,
            ui.strong,
            &meta,
            c::bounds(x, rect.bottom - 177, width, 25),
            c::ticket(),
            DT_SINGLELINE | alignment,
        );
        let name = c::bounds(x, rect.bottom - 150, width, 84);
        unsafe {
            IntersectClipRect(dc, name.left, name.top, name.right, name.bottom);
        }
        c::label(
            dc,
            ui.display,
            &title.name,
            name,
            c::ink(),
            DT_WORDBREAK | DT_END_ELLIPSIS,
        );
        unsafe {
            RestoreDC(dc, saved);
        }
    }

    fn paint_continue(&self, dc: HDC) {
        let ui = self.ui();
        let hero = self.home_hero();
        c::label(
            dc,
            ui.heading,
            if c::classic() {
                "Продолжить просмотр"
            } else {
                "Продолжить"
            },
            c::bounds(hero.left, hero.bottom + 9, 390, 40),
            c::ink(),
            DT_SINGLELINE,
        );
        for (i, row) in self.library.recent().into_iter().take(3).enumerate() {
            let r = self.resume_rect(i);
            c::rounded(dc, r, c::surface(), c::stroke(), 13);
            c::art_panel(
                dc,
                self.poster(&row.title),
                c::bounds(r.left + 8, r.top + 7, 42, 54),
                8,
            );
            let name = c::bounds(r.left + 62, r.top + 7, r.right - r.left - 105, 22);
            c::label(
                dc,
                ui.strong,
                &row.title.name,
                name,
                c::ink(),
                DT_SINGLELINE | DT_END_ELLIPSIS,
            );
            c::label(
                dc,
                ui.small,
                &format!("Серия {}  ·  {}", row.episode.number, clock(row.seconds)),
                c::bounds(name.left, r.top + 32, name.right - name.left, 18),
                c::muted(),
                DT_SINGLELINE | DT_END_ELLIPSIS,
            );
            let line = (name.right - name.left).max(1);
            let fraction = (row.seconds / row.duration.max(1.0)).clamp(0.0, 1.0);
            c::fill(
                dc,
                c::bounds(name.left, r.bottom - 11, line, 3),
                c::stroke(),
            );
            c::fill(
                dc,
                c::bounds(name.left, r.bottom - 11, (line as f64 * fraction) as i32, 3),
                c::ticket(),
            );
            triangle(dc, r.right - 27, r.top + 26, 17, c::ticket());
        }
    }

    fn paint_title(&self, dc: HDC, area: RECT) {
        let title = self
            .detail
            .as_ref()
            .map(|detail| &detail.title)
            .or(self.detail_seed.as_ref());
        let Some(title) = title else {
            return;
        };
        let ui = self.ui();
        let poster = self.title_poster();
        let hero = c::bounds(c::PAD, 74, area.right - c::PAD * 2, 184);
        let artwork = c::bounds(
            hero.left,
            hero.top,
            hero.right - hero.left,
            hero.bottom - hero.top,
        );
        c::art_panel(dc, self.poster(title), artwork, 22);
        let clipped = unsafe { SaveDC(dc) };
        if clipped != 0 {
            unsafe {
                let region = CreateRoundRectRgn(
                    artwork.left,
                    artwork.top,
                    artwork.right + 1,
                    artwork.bottom + 1,
                    22,
                    22,
                );
                ExtSelectClipRgn(dc, region, RGN_AND);
                DeleteObject(region);
            }
            c::shade(dc, artwork, true, true);
            c::shade(dc, artwork, false, true);
            unsafe {
                RestoreDC(dc, clipped);
            }
        }
        c::art_panel(dc, self.poster(title), poster, 19);
        let x = poster.right + 33;
        let width = area.right - x - c::PAD;
        let meta = [
            Some(title.source.label().to_string()),
            title.year.map(|n| n.to_string()),
            title.rating.map(|n| format!("{:.1}", n)),
            (!title.kind.is_empty()).then_some(title.kind.clone()),
        ]
        .into_iter()
        .flatten()
        .collect::<Vec<_>>()
        .join("  ·  ");
        c::label(
            dc,
            ui.strong,
            &meta,
            c::bounds(x, 83, width, 22),
            c::ticket(),
            DT_SINGLELINE | DT_END_ELLIPSIS,
        );
        c::label(
            dc,
            ui.heading,
            &title.name,
            c::bounds(x, 116, width, 67),
            c::ink(),
            DT_WORDBREAK | DT_END_ELLIPSIS,
        );
        let desc = self.description_height();
        c::rounded(
            dc,
            c::bounds(x, 269, width, desc),
            c::surface(),
            c::stroke(),
            12,
        );
        if let Some(detail) = &self.detail {
            if detail.episodes.is_empty() {
                return;
            }
            let heading = format!("Эпизоды  ·  {}", detail.episodes.len());
            c::label(
                dc,
                ui.strong,
                &heading,
                c::bounds(x, 284 + desc, width, 24),
                c::ink(),
                DT_SINGLELINE,
            );
            let per_page = self.episode_columns() * 2;
            let first = self.episode_page * per_page;
            for (offset, episode) in detail
                .episodes
                .iter()
                .skip(first)
                .take(per_page)
                .enumerate()
            {
                let box_area = self.episode_card(offset);
                let selected = self.ui().selected(ID_EPISODES) == Some(first + offset);
                c::rounded(
                    dc,
                    box_area,
                    if selected {
                        c::selected()
                    } else {
                        c::surface()
                    },
                    if selected { c::ticket() } else { c::stroke() },
                    13,
                );
                c::label(
                    dc,
                    ui.strong,
                    &format!("Серия {}", episode.number),
                    c::bounds(
                        box_area.left + 12,
                        box_area.top + 6,
                        box_area.right - box_area.left - 23,
                        24,
                    ),
                    c::ink(),
                    DT_SINGLELINE | DT_END_ELLIPSIS,
                );
                let progress = self.library.position(title, episode);
                let sub = progress.map(|p| {
                    if p.completed {
                        "Просмотрено".to_owned()
                    } else {
                        clock(p.seconds)
                    }
                });
                if let Some(sub) = sub {
                    c::label(
                        dc,
                        ui.small,
                        &sub,
                        c::bounds(
                            box_area.left + 12,
                            box_area.top + 31,
                            box_area.right - box_area.left - 23,
                            18,
                        ),
                        c::ticket(),
                        DT_SINGLELINE | DT_END_ELLIPSIS,
                    );
                }
            }
        }
    }

    fn paint_player(&self, dc: HDC, area: RECT) {
        let ui = self.ui();
        let video = self.video_rect();
        c::rounded(
            dc,
            c::bounds(12, area.bottom - 172, area.right - 24, 142),
            c::surface(),
            c::stroke(),
            16,
        );
        let panel = c::bounds(
            video.right + 14,
            video.top,
            area.right - video.right - 36,
            video.bottom - video.top,
        );
        c::rounded(dc, panel, c::surface(), c::stroke(), 13);
        let label = if let Some(detail) = &self.detail {
            format!("Эпизоды  ·  {}", detail.episodes.len())
        } else {
            "Эпизоды".into()
        };
        c::label(
            dc,
            ui.strong,
            &label,
            c::bounds(
                panel.left + 14,
                panel.top + 7,
                panel.right - panel.left - 27,
                30,
            ),
            c::ink(),
            DT_SINGLELINE | DT_VCENTER,
        );
        for (i, label) in ["Источник", "Балансер", "Озвучка", "Качество", "Видеосервер"]
            .into_iter()
            .enumerate()
        {
            let x = 25 + i as i32 * (area.right - 44) / 5;
            c::label(
                dc,
                ui.small,
                label,
                c::bounds(x, area.bottom - 91, 150, 19),
                c::muted(),
                DT_SINGLELINE,
            );
        }
    }

    fn paint_pair(&self, dc: HDC) {
        self.paint_navigation(dc);
        let Some(qr) = &self.qr else {
            return;
        };
        let size = qr.width() as i32;
        let scale = (296 / (size + 8)).max(1);
        let extent = (size + 8) * scale;
        let x = c::PAD + (300 - extent) / 2;
        let y = 110;
        c::rounded(
            dc,
            c::bounds(x - 8, y - 8, extent + 16, extent + 16),
            c::ink(),
            c::ink(),
            17,
        );
        c::fill(dc, c::bounds(x, y, extent, extent), c::rgb(255, 255, 255));
        unsafe {
            let black = GetStockObject(BLACK_BRUSH).cast();
            for row in 0..size {
                for col in 0..size {
                    if qr[(col as usize, row as usize)] == Color::Dark {
                        FillRect(
                            dc,
                            &c::bounds(x + (col + 4) * scale, y + (row + 4) * scale, scale, scale),
                            black,
                        );
                    }
                }
            }
        }
    }

    fn draw_control(&self, item: &DRAWITEMSTRUCT) {
        let Some(ui) = &self.ui else {
            return;
        };
        let id = item.CtlID as usize;
        let state = item.itemState;
        let selected = state & ODS_SELECTED != 0;
        let focus = state & ODS_FOCUS != 0;
        let disabled = state & (ODS_DISABLED | ODS_GRAYED) != 0;
        let r = item.rcItem;
        let window_text = || ui.input(id);
        let entry_text = |len, get| unsafe {
            if item.itemID == u32::MAX {
                return String::new();
            }
            let length = SendMessageW(item.hwndItem, len, item.itemID as usize, 0).clamp(0, 2048);
            let mut buf = vec![0u16; length as usize + 1];
            if length > 0 {
                SendMessageW(
                    item.hwndItem,
                    get,
                    item.itemID as usize,
                    buf.as_mut_ptr() as isize,
                );
            }
            String::from_utf16_lossy(&buf[..length as usize])
        };
        let dc = item.hDC;
        let one = DT_SINGLELINE | DT_VCENTER | DT_END_ELLIPSIS;
        match item.CtlType {
            ODT_BUTTON => {
                let active = matches!(
                    (self.view, id),
                    (View::Home, ID_HOME)
                        | (View::Catalog, ID_CATALOG)
                        | (View::Search, ID_SEARCH_TAB)
                        | (View::History | View::Bookmarks, ID_LIBRARY)
                        | (View::History, ID_HISTORY)
                        | (View::Bookmarks, ID_BOOKMARKS)
                );
                if let Some(icon) = [ID_HOME, ID_CATALOG, ID_SEARCH_TAB, ID_LIBRARY]
                    .iter()
                    .position(|tab| *tab == id)
                {
                    if c::classic() {
                        c::fill(dc, r, c::nav_surface());
                        if focus {
                            c::rounded(dc, r, c::nav_surface(), c::stroke(), 12);
                        }
                    } else {
                        let bg = if active { c::ticket() } else { c::raised() };
                        c::fill(dc, r, c::raised());
                        c::rounded(dc, r, bg, if focus { c::ticket() } else { bg }, 18);
                    }
                    let foreground = if c::classic() {
                        if active { c::ticket() } else { c::muted() }
                    } else if active {
                        c::on_ticket()
                    } else {
                        c::ink()
                    };
                    draw_icon(dc, icon, (r.left + r.right) / 2 - 8, r.top + 6, foreground);
                    c::label(
                        dc,
                        ui.small,
                        &window_text(),
                        c::bounds(r.left, r.top + 23, r.right - r.left, r.bottom - r.top - 23),
                        foreground,
                        DT_CENTER | DT_SINGLELINE | DT_VCENTER,
                    );
                    return;
                }
                let status_active = STATUSES
                    .iter()
                    .position(|button| *button == id)
                    .is_some_and(|index| self.catalog_options.status == Some((index + 1) as u8));
                let source_active = SEARCH_SOURCES
                    .iter()
                    .position(|button| *button == id)
                    .is_some_and(|index| self.search_source == Source::ALL[index]);
                let primary = !disabled
                    && (status_active
                        || source_active
                        || matches!(id, ID_OPEN | ID_PLAY | ID_SEARCH | ID_FEATURE));
                let background = if primary {
                    c::ticket()
                } else if active || selected {
                    c::selected()
                } else {
                    c::raised()
                };
                c::fill(dc, r, c::bg());
                let gradient = c::classic() && primary && matches!(id, ID_OPEN | ID_FEATURE);
                if gradient {
                    c::accent(dc, r, 22, focus);
                } else {
                    c::rounded(
                        dc,
                        r,
                        background,
                        if focus || primary {
                            c::ticket()
                        } else {
                            c::stroke()
                        },
                        if c::classic() { 19 } else { 12 },
                    );
                }
                let text_color = if gradient {
                    c::ink()
                } else if primary {
                    c::on_ticket()
                } else if disabled {
                    c::muted()
                } else {
                    c::ink()
                };
                let value = window_text();
                if id == ID_PLAY {
                    let x = (r.left + r.right) / 2;
                    let y = (r.top + r.bottom) / 2;
                    if value == "▶" {
                        triangle(dc, x - 5, y - 7, 14, text_color);
                    } else {
                        c::fill(dc, c::bounds(x - 6, y - 6, 4, 13), text_color);
                        c::fill(dc, c::bounds(x + 2, y - 6, 4, 13), text_color);
                    }
                } else {
                    c::label(dc, ui.strong, &value, r, text_color, one | DT_CENTER);
                }
            }
            ODT_LISTBOX | ODT_COMBOBOX => {
                let combo = item.CtlType == ODT_COMBOBOX;
                let value = if combo {
                    entry_text(CB_GETLBTEXTLEN, CB_GETLBTEXT)
                } else {
                    entry_text(LB_GETTEXTLEN, LB_GETTEXT)
                };
                let field = combo && state & ODS_COMBOBOXEDIT != 0;
                let fill = if selected {
                    c::selected()
                } else if field {
                    c::raised()
                } else {
                    c::surface()
                };
                c::fill(dc, r, fill);
                if !combo && selected {
                    c::rounded(
                        dc,
                        c::bounds(
                            r.left + 7,
                            r.top + 4,
                            (r.right - r.left - 14).max(1),
                            r.bottom - r.top - 8,
                        ),
                        c::selected(),
                        c::stroke(),
                        9,
                    );
                }
                if focus && !combo {
                    c::fill(
                        dc,
                        c::bounds(r.left + 7, r.top + 10, 2, r.bottom - r.top - 20),
                        c::ticket(),
                    );
                }
                let mut label = r;
                label.left += if combo { 10 } else { 17 };
                label.right -= 7;
                c::label(
                    dc,
                    ui.font,
                    &value,
                    label,
                    if disabled { c::muted() } else { c::ink() },
                    one,
                );
            }
            _ => {}
        }
    }

    fn draw_slider(&self, id: usize, draw: &NMCUSTOMDRAW) -> LRESULT {
        if draw.dwDrawStage != CDDS_PREPAINT {
            return CDRF_DODEFAULT as isize;
        }
        let hwnd = self.ui().get(id);
        let mut rect = RECT::default();
        let mut channel = RECT::default();
        let mut thumb = RECT::default();
        unsafe {
            GetClientRect(hwnd, &mut rect);
            SendMessageW(
                hwnd,
                TBM_GETCHANNELRECT,
                0,
                (&mut channel as *mut RECT) as isize,
            );
            SendMessageW(
                hwnd,
                TBM_GETTHUMBRECT,
                0,
                (&mut thumb as *mut RECT) as isize,
            );
        }
        let dc = draw.hdc;
        let center = (thumb.left + thumb.right) / 2;
        let y = rect.bottom / 2;
        c::fill(dc, rect, c::surface());
        c::rounded(
            dc,
            c::bounds(
                channel.left,
                y - 2,
                (channel.right - channel.left).max(1),
                4,
            ),
            c::stroke(),
            c::stroke(),
            4,
        );
        c::rounded(
            dc,
            c::bounds(channel.left, y - 2, (center - channel.left).max(1), 4),
            c::ticket(),
            c::ticket(),
            4,
        );
        c::rounded(
            dc,
            c::bounds(center - 5, y - 5, 11, 11),
            c::ink(),
            c::ink(),
            11,
        );
        CDRF_SKIPDEFAULT as isize
    }
    fn toggle_fullscreen(&mut self) {
        if self.view != View::Player {
            return;
        }
        unsafe {
            let hwnd = self.hwnd;
            if let Some(window) = self.fullscreen.take() {
                SetWindowLongW(hwnd, GWL_STYLE, window.style as i32);
                SetWindowPlacement(hwnd, &window.placement);
                SetWindowPos(
                    hwnd,
                    std::ptr::null_mut(),
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_FRAMECHANGED,
                );
            } else {
                let mut placement = WINDOWPLACEMENT {
                    length: std::mem::size_of::<WINDOWPLACEMENT>() as u32,
                    ..Default::default()
                };
                let monitor = MonitorFromWindow(hwnd, MONITOR_DEFAULTTONEAREST);
                let mut info = MONITORINFO {
                    cbSize: std::mem::size_of::<MONITORINFO>() as u32,
                    ..Default::default()
                };
                if GetWindowPlacement(hwnd, &mut placement) == 0
                    || GetMonitorInfoW(monitor, &mut info) == 0
                {
                    self.status("Не удалось определить размер экрана.");
                    return;
                }
                let style = GetWindowLongW(hwnd, GWL_STYLE) as u32;
                self.fullscreen = Some(Fullscreen { placement, style });
                let borderless =
                    (style & !(WS_OVERLAPPEDWINDOW | WS_MAXIMIZE | WS_MINIMIZE)) | WS_POPUP;
                SetWindowLongW(hwnd, GWL_STYLE, borderless as i32);
                let target = info.rcMonitor;
                if SetWindowPos(
                    hwnd,
                    HWND_TOP,
                    target.left,
                    target.top,
                    target.right - target.left,
                    target.bottom - target.top,
                    SWP_FRAMECHANGED,
                ) == 0
                {
                    self.toggle_fullscreen();
                    self.status("Не удалось развернуть видео на весь экран.");
                    return;
                }
            }
            // The video renderer is a child HWND with a separate message loop.
            SetFocus(hwnd);
        }
        self.layout();
    }
}

fn draw_icon(dc: HDC, icon: usize, x: i32, y: i32, color: u32) {
    unsafe {
        let pen = CreatePen(PS_SOLID, 2, color);
        let old = SelectObject(dc, pen);
        let old_brush = SelectObject(dc, GetStockObject(NULL_BRUSH));
        match icon {
            0 => {
                RoundRect(dc, x, y + 2, x + 17, y + 15, 5, 5);
                MoveToEx(dc, x + 1, y + 6, std::ptr::null_mut());
                LineTo(dc, x + 17, y + 6);
                triangle(dc, x + 7, y + 8, 5, color);
            }
            1 => {
                for (dx, dy) in [(0, 0), (10, 0), (0, 10), (10, 10)] {
                    Rectangle(dc, x + dx, y + dy, x + dx + 7, y + dy + 7);
                }
            }
            2 => {
                Ellipse(dc, x, y, x + 13, y + 13);
                MoveToEx(dc, x + 11, y + 11, std::ptr::null_mut());
                LineTo(dc, x + 17, y + 17);
            }
            _ => {
                let points = [
                    POINT { x: x + 3, y },
                    POINT { x: x + 14, y },
                    POINT {
                        x: x + 14,
                        y: y + 16,
                    },
                    POINT {
                        x: x + 8,
                        y: y + 12,
                    },
                    POINT {
                        x: x + 3,
                        y: y + 16,
                    },
                    POINT { x: x + 3, y },
                ];
                Polyline(dc, points.as_ptr(), points.len() as i32);
            }
        }
        SelectObject(dc, old_brush);
        SelectObject(dc, old);
        DeleteObject(pen);
    }
}

fn triangle(dc: HDC, x: i32, y: i32, size: i32, color: u32) {
    unsafe {
        let brush = CreateSolidBrush(color);
        let pen = CreatePen(PS_SOLID, 1, color);
        let old_brush = SelectObject(dc, brush);
        let old_pen = SelectObject(dc, pen);
        Polygon(
            dc,
            [
                POINT { x, y },
                POINT { x, y: y + size },
                POINT {
                    x: x + size * 3 / 4,
                    y: y + size / 2,
                },
            ]
            .as_ptr(),
            3,
        );
        SelectObject(dc, old_brush);
        SelectObject(dc, old_pen);
        DeleteObject(brush);
        DeleteObject(pen);
    }
}

unsafe extern "system" fn combo_skin(
    hwnd: HWND,
    message: u32,
    w: WPARAM,
    l: LPARAM,
    _: usize,
    font: usize,
) -> LRESULT {
    unsafe {
        if message == WM_PAINT {
            let mut paint = PAINTSTRUCT::default();
            let dc = BeginPaint(hwnd, &mut paint);
            let mut rect = RECT::default();
            GetClientRect(hwnd, &mut rect);
            c::fill(dc, rect, c::bg());
            c::rounded(
                dc,
                rect,
                c::raised(),
                if GetFocus() == hwnd {
                    c::ticket()
                } else {
                    c::stroke()
                },
                10,
            );
            let current = SendMessageW(hwnd, CB_GETCURSEL, 0, 0);
            let enabled = IsWindowEnabled(hwnd) != 0;
            let value = if current >= 0 {
                let length =
                    SendMessageW(hwnd, CB_GETLBTEXTLEN, current as usize, 0).clamp(0, 2048);
                let mut value = vec![0u16; length as usize + 1];
                SendMessageW(
                    hwnd,
                    CB_GETLBTEXT,
                    current as usize,
                    value.as_mut_ptr() as isize,
                );
                String::from_utf16_lossy(&value[..length as usize])
            } else {
                "—".into()
            };
            c::label(
                dc,
                font as HFONT,
                &value,
                c::bounds(11, 0, (rect.right - 38).max(1), rect.bottom),
                if enabled { c::ink() } else { c::muted() },
                DT_SINGLELINE | DT_END_ELLIPSIS | DT_VCENTER,
            );
            let pen = CreatePen(PS_SOLID, 2, c::muted());
            let old = SelectObject(dc, pen);
            let x = rect.right - 19;
            let y = rect.bottom / 2;
            MoveToEx(dc, x - 4, y - 2, std::ptr::null_mut());
            LineTo(dc, x, y + 2);
            LineTo(dc, x + 5, y - 3);
            SelectObject(dc, old);
            DeleteObject(pen);
            EndPaint(hwnd, &paint);
            return 0;
        }
        let result = DefSubclassProc(hwnd, message, w, l);
        if matches!(
            message,
            WM_SETFOCUS
                | WM_KILLFOCUS
                | WM_ENABLE
                | CB_SETCURSEL
                | CB_RESETCONTENT
                | WM_LBUTTONUP
                | WM_KEYUP
        ) {
            InvalidateRect(hwnd, std::ptr::null(), 0);
        }
        result
    }
}

unsafe extern "system" fn search_skin(
    hwnd: HWND,
    message: u32,
    w: WPARAM,
    l: LPARAM,
    _: usize,
    font: usize,
) -> LRESULT {
    unsafe {
        let result = DefSubclassProc(hwnd, message, w, l);
        if message == WM_PAINT && GetWindowTextLengthW(hwnd) == 0 && GetFocus() != hwnd {
            let dc = GetDC(hwnd);
            let mut rect = RECT::default();
            GetClientRect(hwnd, &mut rect);
            rect.left += 11;
            c::label(
                dc,
                font as HFONT,
                "Название аниме",
                rect,
                c::muted(),
                DT_SINGLELINE | DT_VCENTER,
            );
            ReleaseDC(hwnd, dc);
        } else if matches!(message, WM_SETFOCUS | WM_KILLFOCUS) {
            InvalidateRect(hwnd, std::ptr::null(), 1);
        }
        result
    }
}

fn mouse_position(value: LPARAM) -> (i32, i32) {
    (value as i16 as i32, (value >> 16) as i16 as i32)
}

fn wide(text: &str) -> Vec<u16> {
    text.encode_utf16().filter(|x| *x != 0).chain([0]).collect()
}
fn clock(seconds: f64) -> String {
    let seconds = seconds.max(0.0) as u64;
    if seconds >= 3600 {
        format!(
            "{}:{:02}:{:02}",
            seconds / 3600,
            seconds / 60 % 60,
            seconds % 60
        )
    } else {
        format!("{}:{:02}", seconds / 60, seconds % 60)
    }
}
fn alert(hwnd: HWND, message: &str) {
    unsafe {
        MessageBoxW(
            hwnd,
            wide(message).as_ptr(),
            wide("AnixQ").as_ptr(),
            MB_OK | MB_ICONERROR,
        );
    }
}
unsafe extern "system" fn wnd(hwnd: HWND, msg: u32, w: WPARAM, l: LPARAM) -> LRESULT {
    unsafe {
        if msg == WM_NCCREATE {
            let create = &*(l as *const CREATESTRUCTW);
            SetWindowLongPtrW(hwnd, GWLP_USERDATA, create.lpCreateParams as isize);
            return 1;
        }
        let state = GetWindowLongPtrW(hwnd, GWLP_USERDATA) as *mut State;
        if state.is_null() {
            return DefWindowProcW(hwnd, msg, w, l);
        }
        let state = &mut *state;
        match msg {
            WM_CREATE => {
                state.hwnd = hwnd;
                state.ui = Some(Ui::create(hwnd));
                state.refresh_appearance_labels();
                state.ui().select(
                    ID_SOURCE,
                    Source::ALL
                        .iter()
                        .position(|v| *v == state.library.source)
                        .unwrap_or_default(),
                );
                state
                    .ui()
                    .set_slider(ID_VOLUME, state.library.volume.unwrap_or(78.0) as i32);
                SetTimer(hwnd, 1, 160, None);
                state.navigate(View::Home);
            }
            WM_SIZE => {
                if state.grid_view() {
                    state.render_catalog();
                } else {
                    state.layout();
                }
            }
            WM_LBUTTONUP if state.view == View::Title => {
                let (x, y) = mouse_position(l);
                if let Some(index) = state.title_episode_at(x, y) {
                    state.ui().select(ID_EPISODES, index);
                    state.enter_player(index);
                }
            }
            WM_LBUTTONUP if state.grid_view() => {
                let (x, y) = mouse_position(l);
                if state.home_resume() {
                    let recent = state
                        .library
                        .recent()
                        .into_iter()
                        .take(3)
                        .enumerate()
                        .find(|(i, _)| c::contains(state.resume_rect(*i), x, y))
                        .map(|(_, row)| row.title.clone());
                    if let Some(title) = recent {
                        state.resume_on_detail = (0..3).any(|i| {
                            let card = state.resume_rect(i);
                            c::contains(
                                c::bounds(card.right - 45, card.top, 45, card.bottom - card.top),
                                x,
                                y,
                            )
                        });
                        state.open_title(title, None);
                        return 0;
                    }
                }
                let index = if state.home_feature() && c::contains(state.home_hero(), x, y) {
                    Some(0)
                } else {
                    state.grid_hit(x, y)
                };
                if let Some(index) = index {
                    state.open_card(index);
                } else {
                    SetFocus(hwnd);
                    state.catalog_focus = true;
                }
            }
            WM_MOUSEMOVE if state.grid_view() => {
                let (x, y) = mouse_position(l);
                let hover = state
                    .grid()
                    .hit(x, y, state.browse_row, state.catalog.len());
                if hover != state.hover {
                    state.hover = hover;
                    state.redraw();
                    if hover.is_some() {
                        let mut tracking = TRACKMOUSEEVENT {
                            cbSize: std::mem::size_of::<TRACKMOUSEEVENT>() as u32,
                            dwFlags: TME_LEAVE,
                            hwndTrack: hwnd,
                            dwHoverTime: 0,
                        };
                        TrackMouseEvent(&mut tracking);
                    }
                }
            }
            WM_MOUSELEAVE if state.grid_view() => {
                if state.hover.take().is_some() {
                    state.redraw();
                }
            }
            WM_MOUSEWHEEL if state.grid_view() => {
                let delta = (w >> 16) as i16;
                if delta != 0 {
                    state.scroll_grid(if delta > 0 { -1 } else { 1 });
                }
            }
            WM_DRAWITEM => {
                if let Some(item) = (l as *const DRAWITEMSTRUCT).as_ref() {
                    state.draw_control(item);
                    return 1;
                }
            }
            WM_NOTIFY => {
                if let Some(header) = (l as *const NMHDR).as_ref() {
                    if header.code == NM_CUSTOMDRAW
                        && matches!(header.idFrom, ID_TIMELINE | ID_VOLUME)
                    {
                        return state.draw_slider(header.idFrom, &*(l as *const NMCUSTOMDRAW));
                    }
                }
                return DefWindowProcW(hwnd, msg, w, l);
            }
            WM_GETMINMAXINFO => {
                let info = &mut *(l as *mut MINMAXINFO);
                info.ptMinTrackSize.x = 900;
                info.ptMinTrackSize.y = 625;
            }
            WM_PAINT => {
                if state.ui.is_some() {
                    state.paint();
                } else {
                    return DefWindowProcW(hwnd, msg, w, l);
                }
            }
            WM_ERASEBKGND => return 1,
            WM_CTLCOLORSTATIC | WM_CTLCOLOREDIT | WM_CTLCOLORLISTBOX => {
                let Some(ui) = state.ui.as_ref() else {
                    return DefWindowProcW(hwnd, msg, w, l);
                };
                let dc = w as HDC;
                // The video host stays black while waiting for the first frame.
                if l as HWND == ui.get(ID_VIDEO) {
                    return GetStockObject(BLACK_BRUSH) as isize;
                }
                let color = if msg == WM_CTLCOLORSTATIC && l as HWND != ui.get(ID_SUMMARY) {
                    c::bg()
                } else {
                    c::surface()
                };
                SetBkColor(dc, color);
                SetTextColor(
                    dc,
                    if l as HWND == ui.get(ID_STATUS) {
                        c::muted()
                    } else {
                        c::ink()
                    },
                );
                return if color == c::bg() {
                    ui.brush as isize
                } else {
                    ui.panel as isize
                };
            }
            WM_COMMAND => state.command(w & 0xffff, ((w >> 16) & 0xffff) as u16),
            WM_HSCROLL => state.scroll(GetDlgCtrlID(l as HWND) as usize, (w & 0xffff) as u16),
            WM_TIMER => state.tick(),
            WM_CLOSE => {
                state.stop_pair();
                if state.view == View::Player {
                    state.save(false);
                }
                DestroyWindow(hwnd);
            }
            WM_DESTROY => {
                KillTimer(hwnd, 1);
                PostQuitMessage(0);
            }
            _ => return DefWindowProcW(hwnd, msg, w, l),
        }
        0
    }
}
pub fn run() {
    let result = data_dir().and_then(|store| {
        let bin = std::env::current_exe()?
            .parent()
            .ok_or_else(|| anyhow::anyhow!("Папка приложения недоступна"))?
            .to_path_buf();
        State::new(store, bin)
    });
    let mut state = match result {
        Ok(state) => Box::new(state),
        Err(err) => {
            alert(std::ptr::null_mut(), &err.to_string());
            return;
        }
    };
    unsafe {
        SetProcessDPIAware();
        let init = INITCOMMONCONTROLSEX {
            dwSize: std::mem::size_of::<INITCOMMONCONTROLSEX>() as u32,
            dwICC: ICC_BAR_CLASSES | ICC_STANDARD_CLASSES,
        };
        InitCommonControlsEx(&init);
        let class = wide("AnixQ.Native");
        let instance = GetModuleHandleW(std::ptr::null());
        let registration = WNDCLASSW {
            style: CS_HREDRAW | CS_VREDRAW,
            lpfnWndProc: Some(wnd),
            hInstance: instance,
            hCursor: LoadCursorW(std::ptr::null_mut(), IDC_ARROW),
            lpszClassName: class.as_ptr(),
            ..Default::default()
        };
        if RegisterClassW(&registration) == 0 {
            alert(std::ptr::null_mut(), "Не удалось открыть окно AnixQ.");
            return;
        }
        let hwnd = CreateWindowExW(
            0,
            class.as_ptr(),
            wide("AnixQ").as_ptr(),
            WS_OVERLAPPEDWINDOW | WS_CLIPCHILDREN,
            CW_USEDEFAULT,
            CW_USEDEFAULT,
            1280,
            820,
            std::ptr::null_mut(),
            std::ptr::null_mut(),
            instance,
            (&mut *state as *mut State).cast(),
        );
        if hwnd.is_null() {
            alert(std::ptr::null_mut(), "Не удалось создать окно AnixQ.");
            return;
        }
        let dark: i32 = 1;
        DwmSetWindowAttribute(hwnd, 20, (&dark as *const i32).cast(), 4);
        ShowWindow(hwnd, SW_SHOW);
        let mut msg = MSG::default();
        while GetMessageW(&mut msg, std::ptr::null_mut(), 0, 0) > 0 {
            if msg.message == WM_KEYDOWN
                && state.grid_view()
                && msg.hwnd == hwnd
                && state.grid_key(msg.wParam as u16)
            {
                continue;
            }
            if msg.message == WM_KEYDOWN
                && msg.wParam == VK_ESCAPE as usize
                && state.view == View::Title
            {
                state.return_to_grid();
                continue;
            }
            if msg.message == WM_KEYDOWN && state.view == View::Player {
                let focus = GetFocus();
                let combo = [
                    ID_SPEED,
                    ID_STREAM_SOURCE,
                    ID_BALANCER,
                    ID_DUB,
                    ID_QUALITY,
                    ID_SERVER,
                ]
                .into_iter()
                .any(|id| state.ui().get(id) == focus);
                let episode_list = state.ui().get(ID_EPISODES) == focus;
                let key = msg.wParam as u16;
                let dropdown_open = combo && SendMessageW(focus, CB_GETDROPPEDSTATE, 0, 0) != 0;
                let first_press = msg.lParam & (1 << 30) == 0;
                if !dropdown_open && (key == VK_F11 || key == 0x46 && !combo) {
                    if first_press {
                        state.toggle_fullscreen();
                    }
                    continue;
                }
                if key == VK_ESCAPE && !dropdown_open {
                    if first_press {
                        if state.fullscreen.is_some() {
                            state.toggle_fullscreen();
                        } else {
                            state.finish_player();
                        }
                    }
                    continue;
                }
                if episode_list && key == VK_RETURN {
                    if let Some(index) = state.ui().selected(ID_EPISODES) {
                        state.enter_player(index);
                    }
                    continue;
                }
                if !combo && !episode_list {
                    match key {
                        VK_SPACE => {
                            state.toggle();
                            continue;
                        }
                        VK_LEFT => {
                            state.relative_seek(-10.0);
                            continue;
                        }
                        VK_RIGHT => {
                            state.relative_seek(10.0);
                            continue;
                        }
                        _ => {}
                    }
                }
            }
            if msg.message == WM_KEYDOWN
                && msg.wParam == VK_RETURN as usize
                && state.view == View::Search
                && msg.hwnd == state.ui().get(ID_SEARCH_TEXT)
            {
                state.command(ID_SEARCH, 0);
                continue;
            }
            if IsDialogMessageW(hwnd, &msg) == 0 {
                TranslateMessage(&msg);
                DispatchMessageW(&msg);
            }
        }
    }
}

unsafe extern "system" fn video_background(
    hwnd: HWND,
    message: u32,
    w: WPARAM,
    l: LPARAM,
    _: usize,
    _: usize,
) -> LRESULT {
    unsafe {
        if message == WM_PAINT {
            let mut paint = PAINTSTRUCT::default();
            let dc = BeginPaint(hwnd, &mut paint);
            FillRect(dc, &paint.rcPaint, GetStockObject(BLACK_BRUSH).cast());
            EndPaint(hwnd, &paint);
            return 0;
        }
        DefSubclassProc(hwnd, message, w, l)
    }
}
