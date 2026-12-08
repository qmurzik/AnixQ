use anixq::playback::{Checkpoint, Stream};
use anyhow::{Context, Result, ensure};
use libloading::Library;
use std::ffi::{CString, c_char, c_int, c_void};
use std::path::Path;

#[repr(C)]
struct Event {
    id: c_int,
    error: c_int,
    reply: u64,
    data: *mut c_void,
}
#[repr(C)]
struct EndFile {
    reason: c_int,
    error: c_int,
}
type Handle = *mut c_void;
type SetString = unsafe extern "C" fn(Handle, *const c_char, *const c_char) -> c_int;
type Get = unsafe extern "C" fn(Handle, *const c_char, c_int, *mut c_void) -> c_int;
type Command = unsafe extern "C" fn(Handle, *const *const c_char) -> c_int;
type Wait = unsafe extern "C" fn(Handle, f64) -> *const Event;
type Destroy = unsafe extern "C" fn(Handle);
pub enum PlayerEvent {
    Loaded,
    Error,
    Ended,
}

pub struct Mpv {
    _library: Library,
    handle: Handle,
    set: SetString,
    get: Get,
    command: Command,
    wait: Wait,
    destroy: Destroy,
    pub loading: bool,
    pub ready: bool,
}

impl Mpv {
    pub fn open(parent: usize, binary_dir: &Path) -> Result<Self> {
        let path = binary_dir.join("libmpv-2.dll");
        ensure!(
            path.is_file(),
            "Рядом с AnixQ.exe нет libmpv-2.dll. Распакуйте весь архив приложения."
        );
        unsafe {
            let library = Library::new(&path).context("Не удалось загрузить libmpv-2.dll")?;
            let create = *library.get::<unsafe extern "C" fn() -> Handle>(b"mpv_create")?;
            let init = *library.get::<unsafe extern "C" fn(Handle) -> c_int>(b"mpv_initialize")?;
            let option = *library.get::<SetString>(b"mpv_set_option_string")?;
            let handle = create();
            ensure!(!handle.is_null(), "libmpv не создал плеер");
            let player = Self {
                set: *library.get::<SetString>(b"mpv_set_property_string")?,
                get: *library.get::<Get>(b"mpv_get_property")?,
                command: *library.get::<Command>(b"mpv_command")?,
                wait: *library.get::<Wait>(b"mpv_wait_event")?,
                destroy: *library.get::<Destroy>(b"mpv_terminate_destroy")?,
                _library: library,
                handle,
                loading: false,
                ready: false,
            };
            let options = [
                ("wid", parent.to_string()),
                ("vo", "gpu".into()),
                ("gpu-api", "d3d11".into()),
                ("hwdec", "auto-safe".into()),
                ("idle", "yes".into()),
                ("keep-open", "yes".into()),
                ("config", "no".into()),
                ("osc", "no".into()),
                ("input-default-bindings", "no".into()),
                ("input-vo-keyboard", "no".into()),
                ("input-cursor", "no".into()),
                ("load-scripts", "no".into()),
                ("force-window", "yes".into()),
                ("network-timeout", "6".into()),
                ("cache", "yes".into()),
                ("demuxer-readahead-secs", "18".into()),
                ("volume-max", "100".into()),
                ("osd-level", "0".into()),
                (
                    "user-agent",
                    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AnixQ".into(),
                ),
                ("ytdl", "no".into()),
            ];
            for (key, value) in options {
                let key = CString::new(key)?;
                let value = CString::new(value)?;
                let _ = option(handle, key.as_ptr(), value.as_ptr());
            }
            ensure!(
                init(handle) >= 0,
                "libmpv не смог инициализировать вывод видео"
            );
            Ok(player)
        }
    }
    pub fn set(&self, name: &str, value: &str) {
        if let (Ok(name), Ok(value)) = (CString::new(name), CString::new(value)) {
            unsafe {
                (self.set)(self.handle, name.as_ptr(), value.as_ptr());
            }
        }
    }
    pub fn command(&self, args: &[&str]) -> bool {
        let Ok(values) = args
            .iter()
            .map(|arg| CString::new(*arg))
            .collect::<Result<Vec<_>, _>>()
        else {
            return false;
        };
        let ptrs = values
            .iter()
            .map(|x| x.as_ptr())
            .chain([std::ptr::null()])
            .collect::<Vec<_>>();
        unsafe { (self.command)(self.handle, ptrs.as_ptr()) >= 0 }
    }
    fn value<T: Default>(&self, name: &str, format: c_int) -> Option<T> {
        let name = CString::new(name).ok()?;
        let mut value = T::default();
        (unsafe {
            (self.get)(
                self.handle,
                name.as_ptr(),
                format,
                (&mut value as *mut T).cast(),
            )
        } >= 0)
            .then_some(value)
    }
    pub fn double(&self, name: &str) -> Option<f64> {
        self.value(name, 5)
    }
    pub fn flag(&self, name: &str) -> bool {
        self.value::<c_int>(name, 3).unwrap_or_default() != 0
    }
    pub fn load(&mut self, stream: &Stream) -> Result<()> {
        self.loading = true;
        self.ready = false;
        self.set("pause", "yes");
        self.set("options/referrer", stream.referer.as_deref().unwrap_or(""));
        if !self.command(&["loadfile", stream.url.as_str(), "replace"]) {
            self.loading = false;
            anyhow::bail!("libmpv отклонил ссылку.");
        }
        Ok(())
    }
    pub fn checkpoint(&self, fallback: Checkpoint) -> Checkpoint {
        if !self.ready {
            return fallback;
        }
        Checkpoint::new(
            self.double("time-pos").unwrap_or(fallback.seconds),
            self.flag("pause"),
        )
    }
    pub fn restore(&self, checkpoint: Checkpoint) {
        if checkpoint.seconds > 0.0 {
            self.seek(checkpoint.seconds);
        }
        self.set("pause", if checkpoint.paused { "yes" } else { "no" });
    }
    pub fn seek(&self, seconds: f64) {
        self.command(&[
            "seek",
            &format!("{:.3}", seconds.max(0.0)),
            "absolute+exact",
        ]);
    }
    pub fn stop(&mut self) {
        self.loading = false;
        self.ready = false;
        self.command(&["stop"]);
    }
    pub fn event(&mut self) -> Option<PlayerEvent> {
        unsafe {
            for _ in 0..64 {
                let event = (self.wait)(self.handle, 0.0).as_ref()?;
                match event.id {
                    0 => return None,
                    8 if self.loading => {
                        self.loading = false;
                        self.ready = true;
                        return Some(PlayerEvent::Loaded);
                    }
                    7 => {
                        if let Some(end) = event.data.cast::<EndFile>().as_ref() {
                            if end.reason == 4 && (self.loading || self.ready) {
                                self.loading = false;
                                self.ready = false;
                                return Some(PlayerEvent::Error);
                            }
                            if end.reason == 0 && self.ready {
                                return Some(PlayerEvent::Ended);
                            }
                        }
                    }
                    _ => {}
                }
            }
        }
        None
    }
}
impl Drop for Mpv {
    fn drop(&mut self) {
        unsafe { (self.destroy)(self.handle) }
    }
}
