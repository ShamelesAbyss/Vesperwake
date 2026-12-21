//! Horizon view v1. The owner copies the requested rectangle synchronously.
//! Pages are disposable natural tiles. Edits always win at read time.
use crate::{vesper_world::VesperWorld, worldforge::WorldKey};
use eidolith_horizon_stream::{BoundedCache, EvictionPolicy};
use std::sync::Mutex;

const SIDE: usize = 8;
const LIMIT: usize = 256;
#[derive(Default)]
struct Page {
    valid: u64,
    rows: [[u8; SIDE]; SIDE],
}
struct Resident {
    identity: (WorldKey, u16, u64, bool),
    pages: BoundedCache<(i32, i32), Page>,
    frames: u64,
    reused: u64,
    generated: u64,
    invalidations: u64,
}
#[derive(Default)]
pub(crate) struct HorizonView(Mutex<Option<Resident>>);

impl Clone for HorizonView {
    fn clone(&self) -> Self {
        Self::default()
    }
}
impl std::fmt::Debug for HorizonView {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.write_str("HorizonView")
    }
}
impl HorizonView {
    fn sample(
        &self,
        world: &VesperWorld,
        left: i32,
        top: i32,
        cols: usize,
        rows: usize,
        out: &mut [u8],
    ) -> Option<()> {
        if world.terrain_version() != 3
            || cols.checked_mul(rows)? != out.len()
            || out.len() > 16_384
            || out.is_empty()
        {
            return None;
        }
        left.checked_add(cols as i32 - 1)?;
        top.checked_add(rows as i32 - 1)?;
        // A mining epoch changes the edit overlay, never the underlying
        // natural terrain. Resolve the current overlay on every cell below.
        // The sluice is the only live input to natural() in this profile.
        let identity = (
            world.continental_key()?,
            world.terrain_version(),
            world.world_session_id,
            world.aqueduct_sluice_open(),
        );
        let mut slot = self.0.lock().ok()?;
        let state = slot.get_or_insert_with(|| Resident {
            identity,
            pages: BoundedCache::new(LIMIT, EvictionPolicy::SegmentedLru),
            frames: 0,
            reused: 0,
            generated: 0,
            invalidations: 0,
        });
        if state.identity != identity {
            state.pages.clear();
            state.invalidations += 1;
            state.identity = identity;
        }
        let mut r = 0;
        while r < rows {
            let y = top + r as i32;
            let dy = y.rem_euclid(SIDE as i32) as usize;
            let h = (SIDE - dy).min(rows - r);
            let mut c = 0;
            while c < cols {
                let x = left + c as i32;
                let dx = x.rem_euclid(SIDE as i32) as usize;
                let w = (SIDE - dx).min(cols - c);
                let key = (x.div_euclid(SIDE as i32), y.div_euclid(SIDE as i32));
                if !state.pages.contains_key(&key) {
                    if state.pages.len() >= LIMIT {
                        state.pages.evict_one(|_, _| true)?;
                    }
                    state.pages.insert(key, Page::default());
                }
                let page = state.pages.get_mut(&key)?;
                for j in 0..h {
                    for i in 0..w {
                        let bit = 1u64 << ((dy + j) * SIDE + dx + i);
                        let cell = &mut page.rows[dy + j][dx + i];
                        let pos = (x + i as i32, y + j as i32);
                        if page.valid & bit == 0 {
                            *cell = world.natural(pos.0, pos.1);
                            page.valid |= bit;
                            state.generated += 1;
                        } else {
                            state.reused += 1;
                        }
                        out[(r + j) * cols + c + i] = *world.edits.get(&pos).unwrap_or(cell);
                    }
                }
                c += w;
            }
            r += h;
        }
        state.frames += 1;
        Some(())
    }
}
impl VesperWorld {
    pub(crate) fn sample_horizon(
        &self,
        left: i32,
        top: i32,
        cols: usize,
        rows: usize,
        out: &mut [u8],
    ) -> bool {
        self.horizon
            .sample(self, left, top, cols, rows, out)
            .is_some()
    }
    pub fn horizon_view_stats(&self) -> Option<[u64; 6]> {
        let slot = self.horizon.0.lock().ok()?;
        let s = slot.as_ref()?;
        Some([
            s.frames,
            s.pages.len() as u64,
            s.generated,
            s.reused,
            s.pages.evictions(),
            s.invalidations,
        ])
    }
}
