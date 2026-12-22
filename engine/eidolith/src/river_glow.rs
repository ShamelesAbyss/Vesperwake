// SPDX-License-Identifier: Apache-2.0
//! Secondary light on the current C4 cut. Sunlit water and excavated shafts
//! scatter cool light. Reinstalled lamps cast amber. Neither grants sight.
use crate::{
    vesper_world::{VesperWorld, TILE_AIR, TILE_LUMEN},
    worldforge::overdrive::{LightEmitter, LightRgb, LightingField},
};
use std::sync::Mutex;

#[derive(Default, Debug)]
pub(crate) struct RiverGlow(Mutex<Window>);
impl Clone for RiverGlow {
    fn clone(&self) -> Self {
        Self::default()
    }
}

const WATER:crate::lumen_atmosphere::MaterialAppearance=crate::lumen_atmosphere::material_appearance(
    crate::worldforge::cosmogenesis::CosmoMatter::Water);
const WALL: u8 = 0;
const VOID: u8 = 1;
const WET: u8 = 2;
const LAMP: u8 = 3;
const OPEN: u8 = 4;
const GLASS: u8 = 5;
// 112 peak, loss >=16 per edge, hence at most six nonzero steps.
const REACH: usize = 6;
#[derive(Default, Debug)]
struct Window {
    area: (i32, i32, usize, usize),
    mask: Vec<u8>,
    previous: Vec<u8>,
    dye: Vec<u8>,
    stats: [u64; 4],
}
#[derive(Clone, Copy)]
struct Rect {
    left: usize,
    top: usize,
    right: usize,
    bottom: usize,
}
impl Rect {
    fn grow(self, w: usize, h: usize) -> Self {
        Self {
            left: self.left.saturating_sub(REACH),
            top: self.top.saturating_sub(REACH),
            right: (self.right + REACH).min(w),
            bottom: (self.bottom + REACH).min(h),
        }
    }
}
fn pigment(c: LightRgb) -> u8 {
    if c.max_chan() == 0 {
        0
    } else if c.r > c.b {
        1 + (c.r - 1) / 38
    } else {
        4 + c.b.saturating_sub(1) / 28
    }
}
impl Window {
    fn update(&mut self, area: (i32, i32, usize, usize)) {
        let (_, _, w, h) = area;
        let all = Rect {
            left: 0,
            top: 0,
            right: w,
            bottom: h,
        };
        let write = if self.area != area {
            self.dye.resize(w * h, 0);
            self.stats[0] += 1;
            all
        } else {
            let mut changes = Rect {
                left: w,
                top: h,
                right: 0,
                bottom: 0,
            };
            for (i, (a, b)) in self.previous.iter().zip(&self.mask).enumerate() {
                if a != b {
                    changes.left = changes.left.min(i % w);
                    changes.right = changes.right.max(i % w + 1);
                    changes.top = changes.top.min(i / w);
                    changes.bottom = changes.bottom.max(i / w + 1);
                }
            }
            if changes.right == 0 {
                self.stats[1] += 1;
                return;
            }
            self.stats[2] += 1;
            changes.grow(w, h)
        };
        // A second halo admits unchanged sources outside the invalidation.
        let read = write.grow(w, h);
        let mut field = LightingField::new(
            read.left as i32,
            read.top as i32,
            read.right - read.left,
            read.bottom - read.top,
            LightRgb::ZERO,
        );
        for y in read.top..read.bottom {
            for x in read.left..read.right {
                let i = y * w + x;
                let color = match self.mask[i] {
                    GLASS => LightRgb {
                        r: WATER.albedo[0]/2 + WATER.emission[0],
                        g: WATER.albedo[1]/5*4 + WATER.emission[1],
                        b: WATER.albedo[2]/2 + WATER.emission[2],
                    },
                    OPEN => LightRgb {
                        r: 23,
                        g: 49,
                        b: 65,
                    },
                    LAMP => LightRgb {
                        r: 112,
                        g: 60,
                        b: 20,
                    },
                    _ => continue,
                };
                field.add_emitter(LightEmitter {
                    id: i as u64,
                    x: x as i32,
                    y: y as i32,
                    color,
                });
            }
        }
        if !field.emitters.is_empty() {
            field.rebuild_reference(|x, y| match self.mask[y as usize * w + x as usize] {
                WALL | LAMP => 255,
                WET | GLASS => 16 + (255-WATER.transmittance)/4,
                _ => 16,
            });
        }
        for y in write.top..write.bottom {
            for x in write.left..write.right {
                self.dye[y * w + x] = pigment(field.get(x as i32, y as i32));
            }
        }
        self.stats[3] += field.stats.nodes_propagated;
        self.area = area;
        std::mem::swap(&mut self.previous, &mut self.mask);
    }
}
impl VesperWorld {
    /// Two adjacent planes of n cells each. Keep the original field byte
    /// intact. Only C4 contributes reflected light. No authoritative edits.
    pub fn sample_lit_field(
        &self,
        left: i32,
        top: i32,
        w: usize,
        h: usize,
        out: &mut [u8],
    ) -> usize {
        let n = w.saturating_mul(h);
        if !(1..=16384).contains(&n)
            || out.len() < 2 * n
            || left.checked_add(w as i32 - 1).is_none()
            || top.checked_add(h as i32 - 1).is_none()
        {
            return 0;
        }
        let (bed, colors) = out[..2 * n].split_at_mut(n);
        if self.sample_field(left, top, w, h, bed) != n {
            return 0;
        }
        colors.fill(0);
        if self.terrain_version() < crate::worldforge::watershed::COSMO_RIVER {
            return n;
        }
        let Ok(mut s) = self.river_glow.0.lock() else {
            return n;
        };
        s.mask.resize(n, 0);
        for x in 0..w {
            let wx = left + x as i32;
            let sky = self.surface(wx);
            // Never treat the clipped ceiling of a deep chamber as sky.
            let mut lit = top <= sky
                && self
                    .edits
                    .range((wx, i32::MIN)..(wx, top))
                    .rev()
                    .take(33)
                    .enumerate()
                    .all(|(idx, (_, t))| idx < 32 && *t == TILE_AIR);
            for y in 0..h {
                let i = y * w + x;
                let wy = top + y as i32;
                let v = bed[i];
                let kind = if v == TILE_LUMEN && self.is_placed_lumen(wx, wy) {
                    LAMP
                } else if v & 7 != TILE_AIR {
                    WALL
                } else if v == 8 {
                    if lit {
                        GLASS
                    } else {
                        WET
                    }
                } else if lit && wy >= sky {
                    OPEN
                } else {
                    VOID
                };
                s.mask[i] = kind;
                lit &= matches!(kind, OPEN | VOID);
            }
        }
        s.update((left, top, w, h));
        colors.copy_from_slice(&s.dye);
        n
    }
    /// Internal presentation extension. Bits 3..6 hold the fractional
    /// depth in fifteenths for disturbed water only. Preserve v1 callers.
    pub fn sample_basin_field(
        &self,
        left: i32,
        top: i32,
        w: usize,
        h: usize,
        out: &mut [u8],
    ) -> usize {
        let n = self.sample_lit_field(left, top, w, h, out);
        if n == 0 || self.roots.drift.pools.empty() {
            return n;
        }
        let (tiles, light) = out[..2 * n].split_at_mut(n);
        for (i, &tile) in tiles.iter().enumerate() {
            if tile != 8 {
                continue;
            }
            if let Some(amount) = self.pool_depth(left + (i % w) as i32, top + (i / w) as i32) {
                let fill = (u32::from(amount) * 15 + 500) / 1000;
                light[i] |= (fill.clamp(1, 15) as u8) << 3;
            }
        }
        n
    }

    /// Full window fills, hits, patches and upstream frontier visits.
    pub fn river_glow_stats(&self) -> [u64; 4] {
        self.river_glow
            .0
            .lock()
            .map(|s| s.stats)
            .unwrap_or_default()
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn patch_matches_full_on_lamp_motion_wall_water_and_removal() {
        let a = (-23, -11, 49, 27);
        let mut input = vec![VOID; 49 * 27];
        let mut s = Window::default();
        for (x, y, t) in [
            (25, 10, LAMP),
            (32, 10, GLASS),
            (28, 10, WALL),
            (28, 10, WET),
            (25, 10, VOID),
            (0, 0, LAMP),
            (32, 10, VOID),
            (0, 0, VOID),
        ] {
            input[y * 49 + x] = t;
            s.mask.clone_from(&input);
            s.update(a);
            let mut fresh = Window {
                mask: input.clone(),
                ..Window::default()
            };
            fresh.update(a);
            assert_eq!(s.dye, fresh.dye);
            assert!(s.dye.iter().all(|&i| i <= 7));
            if x == 28 && t == WALL {
                assert_eq!(s.dye[y * 49 + x], 0)
            }
            if t == LAMP {
                assert_eq!(s.dye[y * 49 + x], 3)
            }
            if t == GLASS {
                assert_eq!(s.dye[y * 49 + x], 7)
            }
        }
        assert!(s.dye.iter().all(|&i| i == 0));
        s.mask.clone_from(&input);
        s.update(a);
        assert_eq!(&s.stats[..3], &[1, 1, 7]);
        assert!(s.stats[3] > 0);
    }
}
