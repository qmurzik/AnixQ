use crate::catalog::{Accounts, Episode, Source, Title, same_number};
use anyhow::{Context, Result};
use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;
use std::fs;
use std::path::{Path, PathBuf};

#[derive(Clone, Serialize, Deserialize)]
pub struct Progress {
    pub title: Title,
    pub episode: Episode,
    pub seconds: f64,
    pub duration: f64,
    pub at: f64,
    pub team_id: Option<i64>,
    pub dub: String,
    pub completed: bool,
}
#[derive(Clone, Serialize, Deserialize)]
pub struct Bookmark {
    pub title: Title,
    pub status: Option<i64>,
    pub at: f64,
}
#[derive(Clone, Serialize, Deserialize)]
pub struct PinnedTitle {
    pub title: Title,
    pub at: f64,
}

#[derive(Clone, Copy, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum Appearance {
    #[default]
    Classic,
    Cinema,
}

#[derive(Clone, Debug, PartialEq, Eq, Serialize, Deserialize)]
pub struct PlaybackPreference {
    pub source: Source,
    pub balancer: String,
    pub dub: String,
}

#[derive(Clone, Serialize, Deserialize, Default)]
#[serde(default)]
pub struct Library {
    pub progress: BTreeMap<String, Progress>,
    pub bookmarks: BTreeMap<String, Bookmark>,
    pub hidden: BTreeMap<String, f64>,
    pub restored_history: BTreeMap<String, f64>,
    pub pinned_titles: BTreeMap<String, PinnedTitle>,
    pub source: Source,
    pub appearance: Appearance,
    pub volume: Option<f64>,
    pub quality: Option<u16>,
    pub playback_preferences: BTreeMap<String, PlaybackPreference>,
    pub auto_skip_opening: bool,
}
impl Library {
    pub fn load(path: &Path) -> Self {
        fs::read(path)
            .ok()
            .and_then(|bytes| serde_json::from_slice(&bytes).ok())
            .unwrap_or_default()
    }
    pub fn save(&self, path: &Path) -> Result<()> {
        write_atomic(path, &serde_json::to_vec(self)?)
    }
    pub fn key(title: &Title, number: &str) -> String {
        let normalized = number
            .parse::<f64>()
            .ok()
            .filter(|n| n.is_finite())
            .map(|n| n.to_string())
            .unwrap_or_else(|| number.to_string());
        format!("{}:{normalized}", title.key())
    }
    pub fn save_position(&mut self, mut progress: Progress) {
        if progress.seconds < 3.0
            || !progress.seconds.is_finite()
            || !progress.duration.is_finite()
            || progress.duration <= 0.0
        {
            return;
        }
        let key = Self::key(&progress.title, &progress.episode.number);
        if let Some(old) = self.progress.get(&key) {
            if old.at > progress.at {
                return;
            }
            progress.completed |= old.completed;
        }
        self.progress.insert(key, progress);
    }
    pub fn position(&self, title: &Title, episode: &Episode) -> Option<&Progress> {
        self.progress
            .get(&Self::key(title, &episode.number))
            .or_else(|| {
                self.progress
                    .values()
                    .filter(|entry| {
                        entry.title.key() == title.key()
                            && same_number(&episode.number, &entry.episode.number)
                    })
                    .max_by(|a, b| a.at.total_cmp(&b.at))
            })
    }
    pub fn is_history_hidden(&self, entry: &Progress) -> bool {
        let key = entry.title.key();
        self.hidden.get(&key).is_some_and(|hidden_at| {
            *hidden_at >= entry.at
                && self
                    .restored_history
                    .get(&key)
                    .is_none_or(|restored_at| restored_at <= hidden_at)
        })
    }

    fn latest_by_title(&self, filter: impl Fn(&Progress) -> bool) -> Vec<&Progress> {
        let mut seen = std::collections::BTreeSet::new();
        let mut entries: Vec<_> = self
            .progress
            .values()
            .filter(|entry| filter(entry))
            .collect();
        entries.sort_by(|a, b| b.at.total_cmp(&a.at));
        entries
            .into_iter()
            .filter(|entry| seen.insert(entry.title.key()))
            .collect()
    }

    pub fn recent(&self) -> Vec<&Progress> {
        self.latest_by_title(|entry| {
            self.bookmarks
                .get(&entry.title.key())
                .is_none_or(|v| v.status != Some(24))
        })
        .into_iter()
        .filter(|entry| !self.is_history_hidden(entry))
        .collect()
    }

    pub fn hidden_history(&self) -> Vec<&Progress> {
        self.latest_by_title(|_| true)
            .into_iter()
            .filter(|entry| self.is_history_hidden(entry))
            .collect()
    }
}

pub fn now() -> f64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .unwrap_or_default()
        .as_secs_f64()
}
pub fn data_dir() -> Result<PathBuf> {
    let dir = std::env::var_os("LOCALAPPDATA")
        .map(PathBuf::from)
        .context("Не найден каталог LOCALAPPDATA")?
        .join("AnixQ");
    fs::create_dir_all(&dir)?;
    Ok(dir)
}
fn write_atomic(path: &Path, bytes: &[u8]) -> Result<()> {
    let temp = path.with_extension("tmp");
    fs::write(&temp, bytes)?;
    #[cfg(windows)]
    {
        use std::os::windows::ffi::OsStrExt;
        use windows_sys::Win32::Storage::FileSystem::{
            MOVEFILE_REPLACE_EXISTING, MOVEFILE_WRITE_THROUGH, MoveFileExW,
        };
        let utf16 = |path: &Path| {
            path.as_os_str()
                .encode_wide()
                .chain([0])
                .collect::<Vec<_>>()
        };
        let source = utf16(&temp);
        let destination = utf16(path);
        if unsafe {
            MoveFileExW(
                source.as_ptr(),
                destination.as_ptr(),
                MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH,
            )
        } == 0
        {
            return Err(std::io::Error::last_os_error().into());
        }
    }
    #[cfg(not(windows))]
    fs::rename(&temp, path)?;
    Ok(())
}

pub fn load_accounts(path: &Path) -> Result<Accounts> {
    if !path.exists() {
        return Ok(Accounts::default());
    }
    let bytes = fs::read(path)?;
    Ok(serde_json::from_slice(&protect(&bytes, false)?)?)
}
pub fn save_accounts(path: &Path, value: &Accounts) -> Result<()> {
    write_atomic(path, &protect(&serde_json::to_vec(value)?, true)?)
}

#[cfg(windows)]
fn protect(bytes: &[u8], encrypt: bool) -> Result<Vec<u8>> {
    use windows_sys::Win32::Foundation::LocalFree;
    use windows_sys::Win32::Security::Cryptography::{
        CRYPT_INTEGER_BLOB, CRYPTPROTECT_UI_FORBIDDEN, CryptProtectData, CryptUnprotectData,
    };
    let input = CRYPT_INTEGER_BLOB {
        cbData: bytes.len().try_into()?,
        pbData: bytes.as_ptr() as *mut u8,
    };
    let mut output = CRYPT_INTEGER_BLOB {
        cbData: 0,
        pbData: std::ptr::null_mut(),
    };
    unsafe {
        let ok = if encrypt {
            CryptProtectData(
                &input,
                std::ptr::null(),
                std::ptr::null(),
                std::ptr::null(),
                std::ptr::null(),
                CRYPTPROTECT_UI_FORBIDDEN,
                &mut output,
            )
        } else {
            CryptUnprotectData(
                &input,
                std::ptr::null_mut(),
                std::ptr::null(),
                std::ptr::null(),
                std::ptr::null(),
                CRYPTPROTECT_UI_FORBIDDEN,
                &mut output,
            )
        };
        if ok == 0 {
            return Err(std::io::Error::last_os_error().into());
        }
        let result = std::slice::from_raw_parts(output.pbData, output.cbData as usize).to_vec();
        LocalFree(output.pbData.cast());
        Ok(result)
    }
}
#[cfg(not(windows))]
fn protect(_: &[u8], _: bool) -> Result<Vec<u8>> {
    anyhow::bail!("Аккаунты используют системное шифрование Windows")
}
