//! Deterministic pure-Rust RGBA8/RGB8 PNG encoder (zero external dependencies)
//! using stored DEFLATE blocks, Adler-32, and IEEE CRC-32, plus a compact
//! RGBA image buffer and crisp 5x7 bitmap font for labeled showcase sheets.

use std::fs;
use std::io;
use std::path::Path;

/// Straight-alpha RGBA8 image buffer with top-left origin `(0, 0)`.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ImageRgba {
    pub width: usize,
    pub height: usize,
    pub data: Vec<u8>,
}

impl ImageRgba {
    pub fn new(width: usize, height: usize, fill: [u8; 4]) -> Self {
        let mut data = Vec::with_capacity(width * height * 4);
        for _ in 0..(width * height) {
            data.extend_from_slice(&fill);
        }
        Self { width, height, data }
    }

    #[inline]
    pub fn get(&self, x: usize, y: usize) -> [u8; 4] {
        let o = (y * self.width + x) * 4;
        [self.data[o], self.data[o + 1], self.data[o + 2], self.data[o + 3]]
    }

    #[inline]
    pub fn set(&mut self, x: usize, y: usize, px: [u8; 4]) {
        if x < self.width && y < self.height {
            let o = (y * self.width + x) * 4;
            self.data[o..o + 4].copy_from_slice(&px);
        }
    }

    /// Straight-alpha source-over blend.
    pub fn blend(&mut self, x: usize, y: usize, src: [u8; 4]) {
        if x >= self.width || y >= self.height {
            return;
        }
        let sa = f32::from(src[3]) / 255.0;
        if sa <= 0.0 {
            return;
        }
        if sa >= 0.999 {
            self.set(x, y, src);
            return;
        }
        let dst = self.get(x, y);
        let da = f32::from(dst[3]) / 255.0;
        let out_a = sa + da * (1.0 - sa);
        if out_a <= 1e-5 {
            self.set(x, y, [0, 0, 0, 0]);
            return;
        }
        let r = (f32::from(src[0]) * sa + f32::from(dst[0]) * da * (1.0 - sa)) / out_a;
        let g = (f32::from(src[1]) * sa + f32::from(dst[1]) * da * (1.0 - sa)) / out_a;
        let b = (f32::from(src[2]) * sa + f32::from(dst[2]) * da * (1.0 - sa)) / out_a;
        self.set(
            x,
            y,
            [
                r.clamp(0.0, 255.0).round() as u8,
                g.clamp(0.0, 255.0).round() as u8,
                b.clamp(0.0, 255.0).round() as u8,
                (out_a * 255.0).clamp(0.0, 255.0).round() as u8,
            ],
        );
    }

    pub fn fill_rect(&mut self, x: usize, y: usize, w: usize, h: usize, color: [u8; 4]) {
        let x1 = (x + w).min(self.width);
        let y1 = (y + h).min(self.height);
        for py in y..y1 {
            for px in x..x1 {
                self.blend(px, py, color);
            }
        }
    }

    pub fn stroke_rect(&mut self, x: usize, y: usize, w: usize, h: usize, color: [u8; 4]) {
        if w == 0 || h == 0 {
            return;
        }
        for px in x..(x + w).min(self.width) {
            self.blend(px, y, color);
            self.blend(px, y + h - 1, color);
        }
        for py in y..(y + h).min(self.height) {
            self.blend(x, py, color);
            self.blend(x + w - 1, py, color);
        }
    }

    pub fn draw_line(&mut self, x0: i32, y0: i32, x1: i32, y1: i32, color: [u8; 4]) {
        let mut x = x0;
        let mut y = y0;
        let dx = (x1 - x0).abs();
        let dy = -(y1 - y0).abs();
        let sx = if x0 < x1 { 1 } else { -1 };
        let sy = if y0 < y1 { 1 } else { -1 };
        let mut err = dx + dy;
        loop {
            if x >= 0 && y >= 0 {
                self.blend(x as usize, y as usize, color);
            }
            if x == x1 && y == y1 {
                break;
            }
            let e2 = 2 * err;
            if e2 >= dy {
                err += dy;
                x += sx;
            }
            if e2 <= dx {
                err += dx;
                y += sy;
            }
        }
    }

    pub fn draw_thick_line(&mut self, x0: i32, y0: i32, x1: i32, y1: i32, radius: i32, color: [u8; 4]) {
        if radius <= 0 {
            self.draw_line(x0, y0, x1, y1, color);
            return;
        }
        let steps = ((x1 - x0).abs().max((y1 - y0).abs())).max(1);
        for s in 0..=steps {
            let t = s as f32 / steps as f32;
            let cx = (x0 as f32 + (x1 - x0) as f32 * t).round() as i32;
            let cy = (y0 as f32 + (y1 - y0) as f32 * t).round() as i32;
            self.fill_circle(cx, cy, radius, color);
        }
    }

    pub fn fill_circle(&mut self, cx: i32, cy: i32, r: i32, color: [u8; 4]) {
        let r2 = r * r;
        for dy in -r..=r {
            for dx in -r..=r {
                if dx * dx + dy * dy <= r2 {
                    let px = cx + dx;
                    let py = cy + dy;
                    if px >= 0 && py >= 0 {
                        self.blend(px as usize, py as usize, color);
                    }
                }
            }
        }
    }

    pub fn blit(&mut self, dst_x: i32, dst_y: i32, src: &ImageRgba) {
        for sy in 0..src.height {
            let dy = dst_y + sy as i32;
            if dy < 0 || dy >= self.height as i32 {
                continue;
            }
            for sx in 0..src.width {
                let dx = dst_x + sx as i32;
                if dx < 0 || dx >= self.width as i32 {
                    continue;
                }
                self.blend(dx as usize, dy as usize, src.get(sx, sy));
            }
        }
    }

    pub fn blit_scaled(&mut self, dst_x: i32, dst_y: i32, src: &ImageRgba, scale: usize) {
        let s = scale.max(1);
        for sy in 0..src.height {
            for sx in 0..src.width {
                let px = src.get(sx, sy);
                if px[3] == 0 {
                    continue;
                }
                for oy in 0..s {
                    let dy = dst_y + (sy * s + oy) as i32;
                    if dy < 0 || dy >= self.height as i32 {
                        continue;
                    }
                    for ox in 0..s {
                        let dx = dst_x + (sx * s + ox) as i32;
                        if dx >= 0 && dx < self.width as i32 {
                            self.blend(dx as usize, dy as usize, px);
                        }
                    }
                }
            }
        }
    }

    pub fn upscale_nearest(&self, factor: usize) -> ImageRgba {
        let f = factor.max(1);
        let mut out = ImageRgba::new(self.width * f, self.height * f, [0, 0, 0, 0]);
        for y in 0..self.height {
            for x in 0..self.width {
                let px = self.get(x, y);
                for oy in 0..f {
                    for ox in 0..f {
                        out.set(x * f + ox, y * f + oy, px);
                    }
                }
            }
        }
        out
    }

    pub fn draw_text(&mut self, x: usize, y: usize, text: &str, scale: usize, color: [u8; 4]) {
        let s = scale.max(1);
        let mut cx = x;
        for ch in text.chars() {
            let glyph = glyph_5x7(ch.to_ascii_uppercase());
            for (row_idx, &row) in glyph.iter().enumerate() {
                for col in 0..5 {
                    if (row >> (4 - col)) & 1 == 1 {
                        self.fill_rect(cx + col * s, y + row_idx * s, s, s, color);
                    }
                }
            }
            cx += 6 * s;
        }
    }

    pub fn encode_png(&self) -> Vec<u8> {
        encode_rgba_png(self.width as u32, self.height as u32, &self.data)
    }

    pub fn write_png(&self, path: &Path) -> io::Result<()> {
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent)?;
        }
        fs::write(path, self.encode_png())
    }
}

/// IEEE 802.3 CRC-32 checksum.
pub fn crc32(bytes: &[u8]) -> u32 {
    let mut crc: u32 = 0xFFFF_FFFF;
    for &b in bytes {
        crc ^= u32::from(b);
        for _ in 0..8 {
            if (crc & 1) != 0 {
                crc = (crc >> 1) ^ 0xEDB8_8320;
            } else {
                crc >>= 1;
            }
        }
    }
    !crc
}

/// RFC 1950 Adler-32 checksum.
pub fn adler32(bytes: &[u8]) -> u32 {
    const MOD: u32 = 65_521;
    let mut a: u32 = 1;
    let mut b: u32 = 0;
    for &byte in bytes {
        a = (a + u32::from(byte)) % MOD;
        b = (b + a) % MOD;
    }
    (b << 16) | a
}

fn push_chunk(out: &mut Vec<u8>, chunk_type: &[u8; 4], data: &[u8]) {
    out.extend_from_slice(&(data.len() as u32).to_be_bytes());
    let crc_start = out.len();
    out.extend_from_slice(chunk_type);
    out.extend_from_slice(data);
    let c = crc32(&out[crc_start..]);
    out.extend_from_slice(&c.to_be_bytes());
}

fn encode_zlib_stored(raw: &[u8]) -> Vec<u8> {
    let mut z = Vec::with_capacity(raw.len() + (raw.len() / 65_535 + 1) * 5 + 6);
    // CMF = 0x78 (deflate, 32K window), FLG = 0x01 (check bits valid, no dict, fastest)
    z.push(0x78);
    z.push(0x01);

    let mut pos = 0usize;
    if raw.is_empty() {
        z.push(0x01); // BFINAL=1, BTYPE=00 (stored)
        z.extend_from_slice(&0u16.to_le_bytes());
        z.extend_from_slice(&0xFFFFu16.to_le_bytes());
    } else {
        while pos < raw.len() {
            let chunk_len = (raw.len() - pos).min(65_535);
            let is_last = pos + chunk_len == raw.len();
            z.push(if is_last { 0x01 } else { 0x00 });
            let len_u16 = chunk_len as u16;
            z.extend_from_slice(&len_u16.to_le_bytes());
            z.extend_from_slice(&(!len_u16).to_le_bytes());
            z.extend_from_slice(&raw[pos..pos + chunk_len]);
            pos += chunk_len;
        }
    }
    z.extend_from_slice(&adler32(raw).to_be_bytes());
    z
}

/// Encode straight-alpha RGBA8 pixels into a deterministic, standards-compliant PNG.
pub fn encode_rgba_png(width: u32, height: u32, rgba: &[u8]) -> Vec<u8> {
    assert_eq!(rgba.len(), width as usize * height as usize * 4);
    let stride = width as usize * 4;
    let mut filtered = Vec::with_capacity((stride + 1) * height as usize);
    for y in 0..height as usize {
        filtered.push(0); // filter type 0 (None)
        filtered.extend_from_slice(&rgba[y * stride..(y + 1) * stride]);
    }
    let idat = encode_zlib_stored(&filtered);

    let mut out = Vec::with_capacity(idat.len() + 64);
    out.extend_from_slice(&[0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A]);
    let mut ihdr = Vec::with_capacity(13);
    ihdr.extend_from_slice(&width.to_be_bytes());
    ihdr.extend_from_slice(&height.to_be_bytes());
    ihdr.push(8); // bit depth
    ihdr.push(6); // color type RGBA
    ihdr.push(0); // compression
    ihdr.push(0); // filter
    ihdr.push(0); // interlace
    push_chunk(&mut out, b"IHDR", &ihdr);
    push_chunk(&mut out, b"IDAT", &idat);
    push_chunk(&mut out, b"IEND", &[]);
    out
}

/// Minimal crisp 5x7 uppercase bitmap font (zero external font files).
fn glyph_5x7(c: char) -> [u8; 7] {
    match c {
        'A' => [0b01110, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001],
        'B' => [0b11110, 0b10001, 0b10001, 0b11110, 0b10001, 0b10001, 0b11110],
        'C' => [0b01110, 0b10001, 0b10000, 0b10000, 0b10000, 0b10001, 0b01110],
        'D' => [0b11100, 0b10010, 0b10001, 0b10001, 0b10001, 0b10010, 0b11100],
        'E' => [0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b11111],
        'F' => [0b11111, 0b10000, 0b10000, 0b11110, 0b10000, 0b10000, 0b10000],
        'G' => [0b01110, 0b10001, 0b10000, 0b10111, 0b10001, 0b10001, 0b01111],
        'H' => [0b10001, 0b10001, 0b10001, 0b11111, 0b10001, 0b10001, 0b10001],
        'I' => [0b01110, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110],
        'J' => [0b00111, 0b00010, 0b00010, 0b00010, 0b10010, 0b10010, 0b01100],
        'K' => [0b10001, 0b10010, 0b10100, 0b11000, 0b10100, 0b10010, 0b10001],
        'L' => [0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b10000, 0b11111],
        'M' => [0b10001, 0b11011, 0b10101, 0b10101, 0b10001, 0b10001, 0b10001],
        'N' => [0b10001, 0b11001, 0b10101, 0b10011, 0b10001, 0b10001, 0b10001],
        'O' => [0b01110, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110],
        'P' => [0b11110, 0b10001, 0b10001, 0b11110, 0b10000, 0b10000, 0b10000],
        'Q' => [0b01110, 0b10001, 0b10001, 0b10001, 0b10101, 0b10010, 0b01101],
        'R' => [0b11110, 0b10001, 0b10001, 0b11110, 0b10100, 0b10010, 0b10001],
        'S' => [0b01111, 0b10000, 0b10000, 0b01110, 0b00001, 0b00001, 0b11110],
        'T' => [0b11111, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100],
        'U' => [0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01110],
        'V' => [0b10001, 0b10001, 0b10001, 0b10001, 0b10001, 0b01010, 0b00100],
        'W' => [0b10001, 0b10001, 0b10001, 0b10101, 0b10101, 0b11011, 0b10001],
        'X' => [0b10001, 0b10001, 0b01010, 0b00100, 0b01010, 0b10001, 0b10001],
        'Y' => [0b10001, 0b10001, 0b01010, 0b00100, 0b00100, 0b00100, 0b00100],
        'Z' => [0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b10000, 0b11111],
        '0' => [0b01110, 0b10001, 0b10011, 0b10101, 0b11001, 0b10001, 0b01110],
        '1' => [0b00100, 0b01100, 0b00100, 0b00100, 0b00100, 0b00100, 0b01110],
        '2' => [0b01110, 0b10001, 0b00001, 0b00110, 0b01000, 0b10000, 0b11111],
        '3' => [0b11110, 0b00001, 0b00001, 0b01110, 0b00001, 0b00001, 0b11110],
        '4' => [0b00010, 0b00110, 0b01010, 0b10010, 0b11111, 0b00010, 0b00010],
        '5' => [0b11111, 0b10000, 0b11110, 0b00001, 0b00001, 0b10001, 0b01110],
        '6' => [0b01110, 0b10000, 0b11110, 0b10001, 0b10001, 0b10001, 0b01110],
        '7' => [0b11111, 0b00001, 0b00010, 0b00100, 0b01000, 0b01000, 0b01000],
        '8' => [0b01110, 0b10001, 0b10001, 0b01110, 0b10001, 0b10001, 0b01110],
        '9' => [0b01110, 0b10001, 0b10001, 0b01111, 0b00001, 0b00010, 0b01100],
        '-' => [0b00000, 0b00000, 0b00000, 0b11111, 0b00000, 0b00000, 0b00000],
        '_' => [0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b11111],
        '.' => [0b00000, 0b00000, 0b00000, 0b00000, 0b00000, 0b01100, 0b01100],
        ':' => [0b00000, 0b01100, 0b01100, 0b00000, 0b01100, 0b01100, 0b00000],
        '/' => [0b00001, 0b00010, 0b00010, 0b00100, 0b01000, 0b01000, 0b10000],
        '+' => [0b00000, 0b00100, 0b00100, 0b11111, 0b00100, 0b00100, 0b00000],
        '=' => [0b00000, 0b00000, 0b11111, 0b00000, 0b11111, 0b00000, 0b00000],
        '|' => [0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00100],
        '(' => [0b00010, 0b00100, 0b01000, 0b01000, 0b01000, 0b00100, 0b00010],
        ')' => [0b01000, 0b00100, 0b00010, 0b00010, 0b00010, 0b00100, 0b01000],
        '>' => [0b01000, 0b00100, 0b00010, 0b00001, 0b00010, 0b00100, 0b01000],
        '<' => [0b00010, 0b00100, 0b01000, 0b10000, 0b01000, 0b00100, 0b00010],
        ',' => [0b00000, 0b00000, 0b00000, 0b00000, 0b00100, 0b00100, 0b01000],
        '%' => [0b11001, 0b11010, 0b00010, 0b00100, 0b01000, 0b01011, 0b10011],
        '#' => [0b01010, 0b11111, 0b01010, 0b01010, 0b11111, 0b01010, 0b00000],
        '!' => [0b00100, 0b00100, 0b00100, 0b00100, 0b00100, 0b00000, 0b00100],
        ' ' => [0, 0, 0, 0, 0, 0, 0],
        _ => [0, 0, 0, 0b00100, 0, 0, 0],
    }
}
