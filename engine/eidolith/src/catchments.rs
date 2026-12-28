// SPDX-License-Identifier: Apache-2.0
//! Finite catchments below inland water. The window exists only after a
//! support is removed. A closed control volume never creates replacement rain
//! or pumps from an infinite sea. Tile edits still belong to VesperWorld.
use crate::{
    fluid::{FluidCell, FluidGrid, FluidKind, LIQUID_MAX},
    vesper_world::{VesperWorld, TILE_AIR},
    worldforge::watershed::COSMO_RIVER,
};

const W: usize = 17;
const H: usize = 18;
const N: usize = W * H;
const LIMIT: usize = 4;
const _: () = assert!(17 + 26 * 4096 + 1 + LIMIT * (14 + 28 + N * 19) <= 131072);

#[derive(Debug, Clone, Default)]
pub(crate) struct Catchments(Vec<Pool>);
#[derive(Debug, Clone)]
struct Pool {
    x: i32,
    y: i32,
    sources: u16,
    water: FluidGrid,
}

impl Pool {
    fn local(&self, x: i32, y: i32) -> Option<(usize, usize)> {
        let i = x.checked_sub(self.x)? as usize;
        let j = y.checked_sub(self.y)? as usize;
        (i < W && j < H).then_some((i, j))
    }
    fn overlaps(&self, x: i32, y: i32) -> bool {
        self.x.abs_diff(x) < W as u32 && self.y.abs_diff(y) < H as u32
    }
    fn amount(&self, x: i32, y: i32) -> Option<u16> {
        let (i, j) = self.local(x, y)?;
        Some(self.water.cell(i, j).amount)
    }
    fn eligible(w: &VesperWorld, x: i32, y: i32) -> bool {
        let Some(p) = w.world_plan() else {
            return false;
        };
        w.terrain_version() >= COSMO_RIVER
            && x > p.west_ocean_end
            && x < p.east_ocean_start - W as i32
            && w.editable(x, y)
            && w.editable(x + W as i32 - 1, y.saturating_add(H as i32 - 1))
            && w.generated_water(x + 8, y + 4)
            && w.natural(x + 8, y + 5) != TILE_AIR
    }
}

impl Catchments {
    pub(crate) fn empty(&self) -> bool {
        self.0.is_empty()
    }
    pub(crate) fn append(&self, b: &mut Vec<u8>) {
        if self.empty() {
            return;
        }
        b.push(self.0.len() as u8);
        for p in &self.0 {
            let page = p.water.encode();
            b.extend(p.x.to_be_bytes());
            b.extend(p.y.to_be_bytes());
            b.extend(p.sources.to_be_bytes());
            b.extend((page.len() as u32).to_be_bytes());
            b.extend(page);
        }
    }
    pub(crate) fn read(bytes: &[u8]) -> Result<Self, &'static str> {
        let Some((&n, mut tail)) = bytes.split_first() else {
            return Err("missing catchment count");
        };
        if !(1..=LIMIT).contains(&(n as usize)) {
            return Err("catchment count");
        }
        let mut pools = Self::default();
        for _ in 0..n {
            let header = tail.get(..14).ok_or("short catchment")?;
            let x = i32::from_be_bytes(header[..4].try_into().unwrap());
            let y = i32::from_be_bytes(header[4..8].try_into().unwrap());
            let sources = u16::from_be_bytes(header[8..10].try_into().unwrap());
            let size = u32::from_be_bytes(header[10..14].try_into().unwrap()) as usize;
            if !(28..=28 + N * 19).contains(&size)
                || !(1..=N).contains(&(sources as usize))
                || x.unsigned_abs() > 100_000_000
                || y.unsigned_abs() > 1_000_000
                || pools.0.iter().any(|p| p.overlaps(x, y))
            {
                return Err("invalid catchment header");
            }
            let page = tail.get(14..14 + size).ok_or("short catchment page")?;
            tail = &tail[14 + size..];
            if page[4..8] != (W as u32).to_le_bytes() || page[8..12] != (H as u32).to_le_bytes() {
                return Err("invalid catchment dimensions");
            }
            let water = FluidGrid::decode(page, vec![false; N])?;
            // The generic decoder is forgiving. Here aliases, duplicates,
            // truncation, excess liquid and trailing bytes must fail closed.
            if water.encode() != page
                || water.total_mass(FluidKind::Water) != u64::from(sources) * u64::from(LIQUID_MAX)
                || water.total_mass(FluidKind::Lava) != 0
            {
                return Err("invalid catchment volume");
            }
            pools.0.push(Pool {
                x,
                y,
                sources,
                water,
            });
        }
        if !tail.is_empty() {
            return Err("catchment trailing bytes");
        }
        Ok(pools)
    }
    pub(crate) fn restore(&mut self, w: &VesperWorld) -> Result<(), &'static str> {
        for p in &mut self.0 {
            if !Pool::eligible(w, p.x, p.y) || p.water.tick() > (w.clock_ticks.max(0) as u64) / 6 {
                return Err("invalid catchment site");
            }
            let mut natural = 0;
            let mut solid = Vec::with_capacity(N);
            for j in 0..H {
                for i in 0..W {
                    let x = p.x + i as i32;
                    let y = p.y + j as i32;
                    natural += u16::from(w.generated_water(x, y));
                    solid.push(w.pool_barrier(x, y));
                }
            }
            if natural < p.sources {
                return Err("unbacked reservoir");
            }
            let page = p.water.encode();
            p.water = FluidGrid::decode(&page, solid)?;
            if p.water.encode() != page {
                return Err("water inside a solid");
            }
        }
        Ok(())
    }
    pub(crate) fn draw(&self, left: i32, top: i32, width: usize, height: usize, out: &mut [u8]) {
        for p in &self.0 {
            let Some((ox, oy)) = p.x.checked_sub(left).zip(p.y.checked_sub(top)) else {
                continue;
            };
            for j in 0..H {
                let row = oy.wrapping_add(j as i32) as usize;
                if row >= height {
                    continue;
                }
                for i in 0..W {
                    let col = ox.wrapping_add(i as i32) as usize;
                    if col >= width {
                        continue;
                    }
                    let cell = &mut out[row * width + col];
                    if *cell == 0 || *cell == 8 {
                        *cell = if p.water.cell(i, j).amount > 0 { 8 } else { 0 };
                    }
                }
            }
        }
    }
}

impl VesperWorld {
    pub(crate) fn generated_water(&self, x: i32, y: i32) -> bool {
        let mut material = 0;
        self.natural_classified(x, y, &mut material) == TILE_AIR && material == 1
    }
    fn pool_barrier(&self, x: i32, y: i32) -> bool {
        let mut m = 0;
        let tile = self.natural_classified(x, y, &mut m);
        self.edits
            .get(&(x, y))
            .map_or(tile != TILE_AIR || m > 1, |&edit| edit != TILE_AIR)
    }
    /// None outside a disturbed basin. Zero means a previously wet site
    /// can now support a dry camp or a falling grain.
    pub fn pool_depth(&self, x: i32, y: i32) -> Option<u16> {
        self.roots.drift.pools.0.iter().find_map(|p| p.amount(x, y))
    }
    pub(crate) fn flowing(&self, x: i32, y: i32) -> bool {
        self.pool_depth(x, y).is_some_and(|v| v > 0)
    }
    // Stone facing displaces liquid, up to the solver's bounded search.
    // The live grid is touched only after stock, overlap and edit admission.
    pub(crate) fn can_face_pool(&self, x: i32, y: i32) -> bool {
        self.roots.drift.pools.0.iter().any(|p| {
            p.local(x, y)
                .is_some_and(|(i, j)| p.water.clone().try_place_solid(i, j).is_ok())
        })
    }
    pub(crate) fn face_pool(&mut self, x: i32, y: i32) -> bool {
        self.roots.drift.pools.0.iter_mut().any(|p| {
            p.local(x, y)
                .is_some_and(|(i, j)| p.water.try_place_solid(i, j).is_ok())
        })
    }
    // The original breach stays identifiable even if the player closes it.
    pub(crate) fn catchment_origin(&self, x: i32, y: i32) -> bool {
        self.roots.drift.pools.0.iter().any(|p| (p.x + 8, p.y + 5) == (x, y))
    }
    // Shared by the dry-bank preview and the actual edit. Do not advertise
    // another pool when the finite budget is exhausted or a window overlaps.
    pub(crate) fn can_open_catchment(&self, x: i32, y: i32) -> bool {
        let pools = &self.roots.drift.pools.0;
        let (left, top) = (x - 8, y - 5);
        if pools.len() >= LIMIT
            || pools.iter().any(|p| p.overlaps(left, top))
            || !Pool::eligible(self, left, top)
            || self.tile(x, y - 1) != TILE_AIR
        {
            return false;
        }
        // Do not put a dynamic sluice or a scripted mill inside a closed
        // watershed. It has its own irreversible water-road transaction.
        !self.world_plan().is_some_and(|plan| {
            plan.reservations.iter().any(|q| {
                q.anchor_x.abs_diff(x) <= 10 && (q.anchor_y - plan.y_offset).abs_diff(y) <= 15
            })
        })
    }
    pub(crate) fn catchment_edit(&mut self, x: i32, y: i32, solid: bool) {
        if self.terrain_version() < COSMO_RIVER {
            return;
        }
        for p in &mut self.roots.drift.pools.0 {
            if let Some((i, j)) = p.local(x, y) {
                debug_assert!(!solid || p.water.cell(i, j).amount == 0);
                p.water.set_solid(i, j, solid);
                return;
            }
        }
        if solid || !self.can_open_catchment(x, y) {
            return;
        }
        let (left, top) = (x - 8, y - 5);
        let mut water = FluidGrid::new(W, H);
        let mut sources = 0;
        for j in 0..H {
            for i in 0..W {
                let u = left + i as i32;
                let v = top + j as i32;
                if self.pool_barrier(u, v) {
                    water.set_solid(i, j, true);
                } else if self.generated_water(u, v) {
                    water.set_fluid(i, j, FluidCell::water(LIQUID_MAX));
                    sources += 1;
                }
            }
        }
        if sources == 0 {
            return;
        }
        self.roots.drift.pools.0.push(Pool {
            x: left,
            y: top,
            sources,
            water,
        });
        self.roots.active = true;
    }

    pub(crate) fn flow_tick(&mut self) {
        if self.clock_ticks % 6 != 0 {
            return;
        }
        for p in &mut self.roots.drift.pools.0 {
            if p.water.active_count() == 0
                || (self.x - f64::from(p.x + 8)).abs() > 48.
                || (self.y - f64::from(p.y + 5)).abs() > 48.
            {
                continue;
            }
            let stats = p.water.step();
            if stats.cells_changed != 0 {
                self.terrain_epoch = self.terrain_epoch.saturating_add(1)
            }
        }
    }
    pub(crate) fn reconnect_beds(&mut self) -> Result<(), &'static str> {
        let mut pools = std::mem::take(&mut self.roots.drift.pools);
        pools.restore(self)?;
        self.roots.drift.pools = pools;
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{
        genesis::Size,
        vesper_world::{PLACE_OCCUPIED, PLACE_READY, TILE_EARTH},
        worldforge::WorldKey,
    };

    fn journey(seed: i64, x: i32) -> VesperWorld {
        let key = WorldKey {
            seed,
            size: Size::Tiny,
            id: [12; 16],
        };
        let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
        for _ in 0..280 {
            if w.x.floor() as i32 == x {
                break;
            }
            w.step_tick((x as f64 + 0.5 - w.x).signum(), false)
        }
        for _ in 0..45 {
            w.step_tick(0., false)
        }
        assert_eq!(w.x.floor() as i32, x);
        assert_eq!(w.inventory, [0; 6]);
        assert!(w.generated_water(x, w.surface(x) - 1));
        w
    }
    fn below(w: &VesperWorld) -> u64 {
        let p = &w.roots.drift.pools.0[0];
        (9..H)
            .flat_map(|j| (0..W).map(move |i| u64::from(p.water.cell(i, j).amount)))
            .sum()
    }
    #[test]
    fn sky_reaches_the_cut_and_reopens_from_the_same_beds() {
        let x = -103;
        let mut world = journey(22001, x);
        let y = world.surface(x);
        const N_VIEW: usize = 41 * 37;
        let mut scan = [199; N_VIEW * 2 + 1];
        let mut natural = [0; N_VIEW];
        let at = N_VIEW + 16 * 41 + 20;
        assert_eq!(
            world.sample_lit_field(x - 20, y - 16, 41, 37, &mut scan[..N_VIEW]),
            0
        );
        for j in 0..=4 {
            if j > 0 {
                assert!(world.mine(1, j, x, y + j as i32 - 1));
            }
            assert_eq!(
                world.sample_lit_field(x - 20, y - 16, 41, 37, &mut scan),
                N_VIEW
            );
            assert_eq!(
                world.sample_field(x - 20, y - 16, 41, 37, &mut natural),
                N_VIEW
            );
            assert_eq!(&scan[..N_VIEW], &natural);
            assert_eq!(scan[N_VIEW * 2], 199);
            assert!(scan[N_VIEW..N_VIEW * 2].iter().all(|&c| c <= 7));
            if j == 0 {
                assert_eq!(scan[at], 0);
                assert!(scan[at - 41] >= 4);
            } else {
                assert!(scan[at] > 0);
            }
            let mut full = [199; N_VIEW * 2 + 1];
            let restored = VesperWorld::decode_save(&world.encode_save(), 4).unwrap();
            assert_eq!(
                restored.sample_lit_field(x - 20, y - 16, 41, 37, &mut full),
                N_VIEW
            );
            assert_eq!(scan, full);
        }
        assert_eq!(world.river_glow_stats()[2], 4);
        assert!(world.river_glow_stats()[3] > 0);
        world.sample_lit_field(x - 19, y - 16, 41, 37, &mut scan);
        assert_eq!(world.river_glow_stats()[0], 2);
    }
    #[test]
    fn seal_or_breach_and_reopen_in_motion() {
        for (seed, x) in [(22001, -103), (22236, -219), (22285, 98), (22772, -213)] {
            let clean = journey(seed, x);
            let y = clean.surface(x);
            let mut open = clean.clone();
            assert_eq!(open.tile(x, y + 4), TILE_AIR);
            for j in 0..4 {
                assert!(open.mine(1, j + 1, x, y + j as i32));
            }
            let mut sealed = open.clone();
            assert_eq!(sealed.place(1, 5, x, y + 2, TILE_EARTH), PLACE_READY);
            assert_eq!(sealed.inventory[2] + 1, open.inventory[2]);
            let mut idle = clean.clone();
            let original = open.roots.drift.pools.0[0]
                .water
                .total_mass(FluidKind::Water);
            for _ in 0..13 {
                open.step_tick(0., false)
            }
            assert!(open.roots.drift.pools.0[0].water.active_count() > 0);
            let bytes = open.encode_save();
            let mut resumed = VesperWorld::decode_save(&bytes, 2).unwrap();
            assert_eq!(resumed.encode_save(), bytes);
            for _ in 0..140 {
                open.step_tick(0., false);
                resumed.step_tick(0., false);
                sealed.step_tick(0., false);
                idle.step_tick(0., false);
            }
            assert_eq!(open.encode_save(), resumed.encode_save());
            assert!(idle.roots.drift.pools.empty());
            for w in [&open, &sealed, &resumed] {
                let p = &w.roots.drift.pools.0[0];
                assert_eq!(p.water.total_mass(FluidKind::Water), original);
                let mut layer = [0; N];
                assert_eq!(w.sample_field(p.x, p.y, W, H, &mut layer), N);
                for (i, b) in layer.iter().enumerate() {
                    let (a, c) = (i % W, i / W);
                    assert_eq!(*b == 8, p.water.cell(a, c).amount > 0);
                    assert_eq!(b & 7, w.tile(p.x + a as i32, p.y + c as i32));
                }
                let data = w.encode_save();
                assert_eq!(
                    VesperWorld::decode_save(&data, 3).unwrap().encode_save(),
                    data
                );
            }
            eprintln!(
                "seed={seed} pool=({x},{y}) volume={original} lower direct={} plugged={}",
                below(&open),
                below(&sealed)
            );
            assert!(below(&open) > below(&sealed));
            if seed == 22001 {
                let mut faced = clean.clone();
                for j in 0..3 {
                    assert!(faced.mine(1, j + 1, x, y + j as i32));
                }
                assert!(faced.craft(crate::vesper_world::RECIPE_PRESS_STONE, 1));
                for _ in 0..16 {
                    faced.step_tick(0., false)
                }
                let target = (y..y + 3)
                    .find(|&ty| {
                        faced.flowing(x, ty)
                            && faced.placement_check(x, ty, crate::vesper_world::TILE_STONE)
                                == PLACE_READY
                    })
                    .unwrap();
                assert_eq!(
                    faced.place(1, 5, x, target, crate::vesper_world::TILE_STONE),
                    PLACE_READY
                );
                assert_eq!(faced.pool_depth(x, target), Some(0));
                assert_eq!(faced.inventory[3], 0);
                assert_eq!(
                    faced.roots.drift.pools.0[0]
                        .water
                        .total_mass(FluidKind::Water),
                    original
                );
                let data = faced.encode_save();
                assert_eq!(
                    VesperWorld::decode_save(&data, 4).unwrap().encode_save(),
                    data
                );
            }
        }
    }
    #[test]
    fn draining_a_pool_moves_the_swimming_boundary() {
        let (x, y) = (-103, -19);
        let mut w = journey(22001, x);
        assert!(w.visitor_cell(14, x, y - 1));
        assert!(!w.visitor_cell(14, x, y + 4));
        for j in 0..4 {
            assert!(w.mine(1, j + 1, x, y + j as i32));
        }
        for _ in 0..153 {
            w.step_tick(0., false);
        }
        let restored = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
        let mut gained = 0;
        let mut lost = 0;
        for dx in -8..=8 {
            for dy in -5..=12 {
                let (u, v) = (x + dx, y + dy);
                let amount = w.pool_depth(u, v).unwrap();
                assert_eq!(w.visitor_cell(14, u, v), amount >= 250);
                assert_eq!(restored.visitor_cell(14, u, v), amount >= 250);
                if amount > 0 {
                    assert!(!restored.visitor_cell(20, u, v));
                }
                if amount >= 250 && dy >= 4 {
                    gained += 1;
                }
                if amount == 0 && w.generated_water(u, v) {
                    lost += 1;
                }
            }
        }
        assert!(gained > 0 && lost > 0, "lower {gained}, dry {lost}");
        let mut first = [0; N * 2];
        let mut second = [0; N * 2];
        assert_eq!(w.sample_basin_field(x - 8, y - 5, W, H, &mut first), N);
        assert_eq!(
            restored.sample_basin_field(x - 8, y - 5, W, H, &mut second),
            N
        );
        assert_eq!(first, second);
        let mut partial = 0;
        for i in 0..N {
            let q = first[N + i] >> 3;
            let amount = w
                .pool_depth(x - 8 + (i % W) as i32, y - 5 + (i / W) as i32)
                .unwrap();
            assert_eq!(q > 0, amount > 0);
            if q > 0 {
                assert_eq!(first[i], 8);
            }
            if (1..15).contains(&q) {
                partial += 1
            }
        }
        assert!(partial > 0);
    }
    #[test]
    fn prevent_flood_loss_and_reject_corruption() {
        let (x, y) = (-103, -19);
        let mut w = journey(22001, x);
        assert!(w.mine(1, 1, x, y));
        assert!(w.mine(1, 2, x, y + 1));
        for _ in 0..36 {
            w.step_tick(0., false)
        }
        assert!(w.flowing(x, y + 1));
        let before = w.encode_save();
        assert_eq!(w.place(1, 3, x, y + 1, TILE_EARTH), PLACE_OCCUPIED);
        assert_eq!(before, w.encode_save());
        let mut page = Vec::new();
        w.roots.drift.pools.append(&mut page);
        for n in 0..page.len() {
            assert!(Catchments::read(&page[..n]).is_err())
        }
        let mut bad = page.clone();
        bad[10] ^= 1;
        assert!(Catchments::read(&bad).is_err());
        let mut bad = page.clone();
        bad[19] = 255;
        assert!(Catchments::read(&bad).is_err());
        let mut bad = page.clone();
        bad[1..5].copy_from_slice(&1000000i32.to_be_bytes());
        assert!(Catchments::read(&bad).unwrap().restore(&w).is_err());
        let old =
            VesperWorld::begin_continental_versioned(w.continental_key().unwrap(), 3, 5).unwrap();
        assert!(Catchments::read(&page).unwrap().restore(&old).is_err());
        page.push(0);
        assert!(Catchments::read(&page).is_err());
    }
}
