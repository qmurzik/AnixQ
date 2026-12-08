use std::io::{Cursor, Read};
use std::sync::{Arc, Mutex, mpsc};
use std::time::Duration;
use windows_sys::Win32::Foundation::RECT;
use windows_sys::Win32::Graphics::Gdi::*;

// COLORREF stores RGB in little-endian order.
pub const fn rgb(r: u32, g: u32, b: u32) -> u32 {
    r | (g << 8) | (b << 16)
}

use anixq::library::Appearance;
use std::cell::Cell;

thread_local! { static APPEARANCE: Cell<Appearance> = const { Cell::new(Appearance::Classic) }; }

pub fn use_appearance(appearance: Appearance) {
    APPEARANCE.set(appearance);
}

pub fn classic() -> bool {
    APPEARANCE.get() == Appearance::Classic
}

// Pal and Film from the Android client's Theme.kt and CinemaDesign.kt.
pub fn bg() -> u32 {
    if classic() {
        rgb(0, 0, 0)
    } else {
        rgb(20, 22, 20)
    }
}
pub fn surface() -> u32 {
    if classic() {
        rgb(28, 28, 30)
    } else {
        rgb(32, 36, 32)
    }
}
pub fn raised() -> u32 {
    if classic() {
        rgb(44, 44, 46)
    } else {
        rgb(43, 49, 42)
    }
}
pub fn stroke() -> u32 {
    if classic() {
        rgb(51, 51, 55)
    } else {
        rgb(66, 72, 62)
    }
}
pub fn ink() -> u32 {
    if classic() {
        rgb(255, 255, 255)
    } else {
        rgb(242, 235, 221)
    }
}
pub fn muted() -> u32 {
    if classic() {
        rgb(158, 158, 165)
    } else {
        rgb(184, 187, 174)
    }
}
pub fn ticket() -> u32 {
    if classic() {
        rgb(255, 77, 122)
    } else {
        rgb(241, 203, 142)
    }
}
pub fn accent_end() -> u32 {
    if classic() {
        rgb(140, 82, 255)
    } else {
        ticket()
    }
}
pub fn on_ticket() -> u32 {
    if classic() {
        rgb(17, 9, 13)
    } else {
        rgb(40, 35, 25)
    }
}
pub fn selected() -> u32 {
    if classic() {
        rgb(57, 30, 43)
    } else {
        rgb(60, 62, 46)
    }
}
pub fn nav_surface() -> u32 {
    if classic() { rgb(18, 18, 20) } else { raised() }
}
pub const PAD: i32 = 34;
pub const HEADER: i32 = 76;
pub const HERO: i32 = 290;
pub const NAV_HEIGHT: i32 = 68;
pub const GAP: i32 = 16;

pub fn bounds(x: i32, y: i32, w: i32, h: i32) -> RECT {
    RECT {
        left: x,
        top: y,
        right: x + w,
        bottom: y + h,
    }
}

pub fn contains(rect: RECT, x: i32, y: i32) -> bool {
    x >= rect.left && y >= rect.top && x < rect.right && y < rect.bottom
}

pub struct Grid {
    pub cols: usize,
    pub top: i32,
    pub width: i32,
    pub art: i32,
    pub pitch: i32,
    pub end: i32,
}

impl Grid {
    pub fn new(w: i32, h: i32, top: i32) -> Self {
        let cols = ((w - PAD * 2 + GAP) / 176).clamp(3, 8) as usize;
        let width = (w - PAD * 2 - (cols as i32 - 1) * GAP) / cols as i32;
        let art = width * 25 / 18;
        Self {
            cols,
            top,
            width,
            art,
            pitch: art + 83,
            end: h - NAV_HEIGHT - 19,
        }
    }

    pub fn first(&self, row: usize) -> usize {
        row * self.cols
    }

    pub fn rows(&self) -> usize {
        ((self.end - self.top).max(1) as usize).div_ceil(self.pitch as usize)
    }

    pub fn card(&self, offset: usize) -> RECT {
        bounds(
            PAD + (offset % self.cols) as i32 * (self.width + GAP),
            self.top + (offset / self.cols) as i32 * self.pitch,
            self.width,
            self.pitch - 12,
        )
    }

    pub fn hit(&self, x: i32, y: i32, row: usize, total: usize) -> Option<usize> {
        if y >= self.end {
            return None;
        }
        let max = self.cols * self.rows();
        (0..max)
            .find(|&offset| contains(self.card(offset), x, y))
            .map(|offset| self.first(row) + offset)
            .filter(|&index| index < total)
    }
}

pub struct Art {
    pub w: i32,
    pub h: i32,
    pixels: Vec<u8>,
}

impl Art {
    fn load(client: &reqwest::blocking::Client, url: &str) -> Option<Self> {
        let url = url::Url::parse(url).ok()?;
        if url.scheme() != "https"
            || url.host_str().is_none()
            || !url.username().is_empty()
            || url.password().is_some()
            || url.host_str()?.parse::<std::net::IpAddr>().is_ok()
        {
            return None;
        }
        let hosts = [
            "cover.cdnlibs.org",
            "cover.imglib.info",
            "cover.mangalib.me",
        ];
        let own = url.host_str()?;
        let library = [
            "cdnlibs.org",
            "imglib.info",
            "mangalib.me",
            "lib.social",
            "anilib.me",
        ]
        .iter()
        .any(|name| own == *name || own.strip_suffix(name).is_some_and(|p| p.ends_with('.')));
        let alternates = hosts
            .iter()
            .copied()
            .filter(|host| *host != own)
            .filter(|_| hosts.contains(&own) && url.path().starts_with("/uploads/anime/"));
        let encoded = std::iter::once(own).chain(alternates).find_map(|host| {
            let mut candidate = url.clone();
            candidate.set_host(Some(host)).ok()?;
            let mut request = client
                .get(candidate)
                .header("Accept", "image/webp,image/png,image/jpeg,image/*;q=0.8");
            if library {
                request = request.header("Referer", "https://anilib.me/");
            }
            let response = request.send().ok()?.error_for_status().ok()?;
            if !response.status().is_success()
                || response
                    .headers()
                    .get("Content-Type")
                    .is_some_and(|value| value.as_bytes().starts_with(b"text/"))
            {
                return None;
            }
            let mut encoded = Vec::new();
            response.take(4_000_001).read_to_end(&mut encoded).ok()?;
            (encoded.len() <= 4_000_000).then_some(encoded)
        })?;
        let mut reader = image::ImageReader::new(Cursor::new(encoded))
            .with_guessed_format()
            .ok()?;
        let mut limits = image::Limits::default();
        limits.max_image_width = Some(4096);
        limits.max_image_height = Some(4096);
        limits.max_alloc = Some(48_000_000);
        reader.limits(limits);
        let rgba = reader.decode().ok()?.thumbnail(600, 800).into_rgba8();
        let (w, h) = rgba.dimensions();
        if w == 0 || h == 0 {
            return None;
        }
        let mut pixels = rgba.into_raw();
        for pixel in pixels.chunks_exact_mut(4) {
            pixel.swap(0, 2);
        }
        Some(Self {
            w: w as i32,
            h: h as i32,
            pixels,
        })
    }

    pub fn draw(&self, dc: HDC, area: RECT) {
        let w = area.right - area.left;
        let h = area.bottom - area.top;
        if w < 1 || h < 1 {
            return;
        }
        let src_w = ((self.h * w / h).min(self.w)).max(1);
        let src_h = ((self.w * h / w).min(self.h)).max(1);
        let bitmap = BITMAPINFO {
            bmiHeader: BITMAPINFOHEADER {
                biSize: std::mem::size_of::<BITMAPINFOHEADER>() as u32,
                biWidth: self.w,
                biHeight: -self.h,
                biPlanes: 1,
                biBitCount: 32,
                biCompression: BI_RGB,
                ..Default::default()
            },
            ..Default::default()
        };
        unsafe {
            SetStretchBltMode(dc, HALFTONE);
            StretchDIBits(
                dc,
                area.left,
                area.top,
                w,
                h,
                (self.w - src_w) / 2,
                (self.h - src_h) / 3,
                src_w,
                src_h,
                self.pixels.as_ptr().cast(),
                &bitmap,
                DIB_RGB_COLORS,
                SRCCOPY,
            );
        }
    }
}

pub fn posters(
    done: impl Fn(String, Option<Art>) + Clone + Send + 'static,
) -> mpsc::SyncSender<String> {
    let (tx, rx) = mpsc::sync_channel::<String>(36);
    let rx = Arc::new(Mutex::new(rx));
    let client = reqwest::blocking::Client::builder()
        .user_agent("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AnixQ")
        .connect_timeout(Duration::from_secs(3))
        .timeout(Duration::from_secs(7))
        .redirect(reqwest::redirect::Policy::none())
        .build()
        .ok();
    for _ in 0..4 {
        let rx = rx.clone();
        let client = client.clone();
        let done = done.clone();
        std::thread::spawn(move || {
            loop {
                let next = rx.lock().unwrap().recv();
                let Ok(url) = next else {
                    break;
                };
                let result = client.as_ref().and_then(|client| Art::load(client, &url));
                done(url, result);
            }
        });
    }
    tx
}

pub fn fill(dc: HDC, rect: RECT, color: u32) {
    unsafe {
        let brush = CreateSolidBrush(color);
        FillRect(dc, &rect, brush);
        DeleteObject(brush);
    }
}

pub fn rounded(dc: HDC, rect: RECT, color: u32, border: u32, radius: i32) {
    unsafe {
        let brush = CreateSolidBrush(color);
        let pen = CreatePen(PS_SOLID, 1, border);
        let old_brush = SelectObject(dc, brush);
        let old_pen = SelectObject(dc, pen);
        RoundRect(
            dc,
            rect.left,
            rect.top,
            rect.right,
            rect.bottom,
            radius,
            radius,
        );
        SelectObject(dc, old_brush);
        SelectObject(dc, old_pen);
        DeleteObject(brush);
        DeleteObject(pen);
    }
}

pub fn label(dc: HDC, font: HFONT, value: &str, mut rect: RECT, color: u32, flags: u32) {
    let chars: Vec<_> = value.encode_utf16().collect();
    unsafe {
        let old = SelectObject(dc, font);
        SetBkMode(dc, TRANSPARENT as i32);
        SetTextColor(dc, color);
        DrawTextW(
            dc,
            chars.as_ptr(),
            chars.len() as i32,
            &mut rect,
            flags | DT_NOPREFIX,
        );
        SelectObject(dc, old);
    }
}

pub fn font(height: i32, weight: i32) -> HFONT {
    let family: Vec<_> = "Segoe UI".encode_utf16().chain([0]).collect();
    unsafe {
        CreateFontW(
            -height,
            0,
            0,
            0,
            weight,
            0,
            0,
            0,
            1,
            0,
            0,
            5,
            0,
            family.as_ptr(),
        )
    }
}

pub fn gradient(dc: HDC, area: RECT, start: u32, end: u32, direction: u32) {
    let point = |x, y, color: u32| TRIVERTEX {
        x,
        y,
        Red: ((color & 255) << 8) as u16,
        Green: (color & 0xFF00) as u16,
        Blue: ((color >> 8) & 0xFF00) as u16,
        Alpha: 0,
    };
    let vertices = [
        point(area.left, area.top, start),
        point(area.right, area.bottom, end),
    ];
    let mesh = GRADIENT_RECT {
        UpperLeft: 0,
        LowerRight: 1,
    };
    unsafe {
        GradientFill(
            dc,
            vertices.as_ptr(),
            2,
            (&mesh as *const GRADIENT_RECT).cast(),
            1,
            direction,
        );
    }
}

pub fn art_panel(dc: HDC, art: Option<&Art>, area: RECT, radius: i32) {
    unsafe {
        let saved = SaveDC(dc);
        if saved == 0 {
            return;
        }
        let clip = CreateRoundRectRgn(
            area.left,
            area.top,
            area.right + 1,
            area.bottom + 1,
            radius,
            radius,
        );
        ExtSelectClipRgn(dc, clip, RGN_AND);
        DeleteObject(clip);
        if let Some(art) = art {
            art.draw(dc, area);
        } else {
            gradient(dc, area, raised(), surface(), GRADIENT_FILL_RECT_V);
        }
        RestoreDC(dc, saved);
    }
}

pub fn serif(height: i32) -> HFONT {
    let family: Vec<_> = "Georgia".encode_utf16().chain([0]).collect();
    unsafe {
        CreateFontW(
            -height,
            0,
            0,
            0,
            500,
            0,
            0,
            0,
            1,
            0,
            0,
            5,
            0,
            family.as_ptr(),
        )
    }
}

/// Shade the image beneath text without changing its aspect ratio.
pub fn shade(dc: HDC, area: RECT, horizontal: bool, toward_end: bool) {
    let width = area.right - area.left;
    let height = area.bottom - area.top;
    if width <= 0 || height <= 0 {
        return;
    }
    let length = if horizontal { width } else { height };
    let (w, h) = if horizontal { (length, 1) } else { (1, length) };
    unsafe {
        let surface = CreateCompatibleDC(dc);
        if surface.is_null() {
            return;
        }
        let info = BITMAPINFO {
            bmiHeader: BITMAPINFOHEADER {
                biSize: std::mem::size_of::<BITMAPINFOHEADER>() as u32,
                biWidth: w,
                biHeight: -h,
                biPlanes: 1,
                biBitCount: 32,
                biCompression: BI_RGB,
                ..Default::default()
            },
            ..Default::default()
        };
        let mut data = std::ptr::null_mut();
        let image = CreateDIBSection(
            surface,
            &info,
            DIB_RGB_COLORS,
            &mut data,
            std::ptr::null_mut(),
            0,
        );
        if !image.is_null() && !data.is_null() {
            let pixels = std::slice::from_raw_parts_mut(data.cast::<u32>(), length as usize);
            for (i, pixel) in pixels.iter_mut().enumerate() {
                let step = if toward_end {
                    i
                } else {
                    length as usize - 1 - i
                };
                let alpha = (242 * step / length as usize) as u32;
                let dark = alpha * 17 / 255;
                *pixel = (alpha << 24) | rgb(dark, dark, dark);
            }
            let previous = SelectObject(surface, image);
            AlphaBlend(
                dc,
                area.left,
                area.top,
                width,
                height,
                surface,
                0,
                0,
                w,
                h,
                BLENDFUNCTION {
                    BlendOp: AC_SRC_OVER as u8,
                    BlendFlags: 0,
                    SourceConstantAlpha: 255,
                    AlphaFormat: AC_SRC_ALPHA as u8,
                },
            );
            SelectObject(surface, previous);
        }
        if !image.is_null() {
            DeleteObject(image);
        }
        DeleteDC(surface);
    }
}

pub fn heading(height: i32) -> HFONT {
    if classic() {
        font(height, 750)
    } else {
        serif(height)
    }
}

pub fn accent(dc: HDC, area: RECT, radius: i32, focused: bool) {
    let saved = unsafe { SaveDC(dc) };
    if saved != 0 {
        unsafe {
            let region = CreateRoundRectRgn(
                area.left,
                area.top,
                area.right + 1,
                area.bottom + 1,
                radius,
                radius,
            );
            ExtSelectClipRgn(dc, region, RGN_AND);
            DeleteObject(region);
        }
        gradient(dc, area, ticket(), accent_end(), GRADIENT_FILL_RECT_H);
        unsafe {
            RestoreDC(dc, saved);
        }
    }
    if focused {
        unsafe {
            let pen = CreatePen(PS_SOLID, 2, ink());
            let old_pen = SelectObject(dc, pen);
            let old_brush = SelectObject(dc, GetStockObject(NULL_BRUSH));
            RoundRect(
                dc,
                area.left + 1,
                area.top + 1,
                area.right - 1,
                area.bottom - 1,
                radius,
                radius,
            );
            SelectObject(dc, old_brush);
            SelectObject(dc, old_pen);
            DeleteObject(pen);
        }
    }
}
