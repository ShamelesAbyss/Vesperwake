// SPDX-License-Identifier: Apache-2.0
//! Shared deterministic EIDOLITH replay model and host instrumentation.
use eidolith::{
    chunk::{self, Chunk, Viewport as ChunkViewport, MAX_RESIDENT},
    frame::{Frame, FrameBuilder, FrameError, Material, Viewport},
    render_cache::{Admission, Cache, CacheError, RenderChunk},
    visibility::Visibility,
};
use std::{
    alloc::{GlobalAlloc, Layout, System},
    collections::BTreeMap,
    fs,
    path::Path,
    sync::atomic::{AtomicI64, AtomicU64, Ordering},
    time::Instant,
};

const CHUNK_SIDE: i32 = chunk::CHUNK_SIDE;
const MAX_WARM_REPS: usize = 1_024;
pub const MAX_SOAK_ROUNDS: usize = 64;
const FRAME_HEADER: usize = 16;

struct CountingAllocator;
static ALLOCATIONS: AtomicU64 = AtomicU64::new(0);
static ALLOCATED_BYTES: AtomicU64 = AtomicU64::new(0);
static LIVE_BYTES: AtomicI64 = AtomicI64::new(0);

#[global_allocator]
static GLOBAL: CountingAllocator = CountingAllocator;

unsafe impl GlobalAlloc for CountingAllocator {
    unsafe fn alloc(&self, layout: Layout) -> *mut u8 {
        let pointer = unsafe { System.alloc(layout) };
        if !pointer.is_null() {
            ALLOCATIONS.fetch_add(1, Ordering::Relaxed);
            ALLOCATED_BYTES.fetch_add(layout.size() as u64, Ordering::Relaxed);
            LIVE_BYTES.fetch_add(layout.size() as i64, Ordering::Relaxed);
        }
        pointer
    }

    unsafe fn alloc_zeroed(&self, layout: Layout) -> *mut u8 {
        let pointer = unsafe { System.alloc_zeroed(layout) };
        if !pointer.is_null() {
            ALLOCATIONS.fetch_add(1, Ordering::Relaxed);
            ALLOCATED_BYTES.fetch_add(layout.size() as u64, Ordering::Relaxed);
            LIVE_BYTES.fetch_add(layout.size() as i64, Ordering::Relaxed);
        }
        pointer
    }

    unsafe fn dealloc(&self, pointer: *mut u8, layout: Layout) {
        if !pointer.is_null() {
            LIVE_BYTES.fetch_sub(layout.size() as i64, Ordering::Relaxed);
        }
        unsafe { System.dealloc(pointer, layout) };
    }

    unsafe fn realloc(&self, pointer: *mut u8, layout: Layout, new_size: usize) -> *mut u8 {
        let replacement = unsafe { System.realloc(pointer, layout, new_size) };
        if !replacement.is_null() {
            ALLOCATIONS.fetch_add(1, Ordering::Relaxed);
            ALLOCATED_BYTES.fetch_add(new_size as u64, Ordering::Relaxed);
            LIVE_BYTES.fetch_add(new_size as i64 - layout.size() as i64, Ordering::Relaxed);
        }
        replacement
    }
}

#[derive(Clone, Copy, Debug)]
pub struct AllocSnapshot {
    pub allocations: u64,
    pub allocated_bytes: u64,
    pub live_bytes: i64,
}

pub fn alloc_snapshot() -> AllocSnapshot {
    AllocSnapshot {
        allocations: ALLOCATIONS.load(Ordering::Relaxed),
        allocated_bytes: ALLOCATED_BYTES.load(Ordering::Relaxed),
        live_bytes: LIVE_BYTES.load(Ordering::Relaxed),
    }
}

#[derive(Clone, Debug)]
enum Operation {
    Frame { name: String, viewport: Viewport },
    Mine { x: i32, y: i32 },
    Place { x: i32, y: i32, tile: u8 },
    Reveal { x: i32, y: i32 },
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
struct Cell {
    tile: u8,
    ore: u8,
}

struct World {
    seed: u64,
    generation: u64,
    edits: BTreeMap<(i32, i32), Cell>,
}

#[derive(Clone, Debug)]
pub struct FrameSnapshot {
    pub name: String,
    pub viewport: Viewport,
    pub generation: u64,
    pub packet: Vec<u8>,
    expected: Vec<Material>,
    chunk_payloads: Vec<RenderChunk>,
}

#[derive(Clone, Copy, Debug)]
pub struct RunReport {
    pub frames: usize,
    pub cold_prepare_ns: u128,
    pub cold_allocations: u64,
    pub cold_allocated_bytes: u64,
    pub cold_retained_bytes: i64,
    pub warm_prepare_ns: [u128; MAX_WARM_REPS],
    pub warm_samples: usize,
    pub warm_allocations: u64,
    pub warm_allocated_bytes: u64,
    pub retained_high_water_bytes: i64,
    pub route_prepare_ns: u128,
    pub soak_rounds: usize,
    pub soak_ns: u128,
}

impl Default for RunReport {
    fn default() -> Self {
        Self {
            frames: 0,
            cold_prepare_ns: 0,
            cold_allocations: 0,
            cold_allocated_bytes: 0,
            cold_retained_bytes: 0,
            warm_prepare_ns: [0; MAX_WARM_REPS],
            warm_samples: 0,
            warm_allocations: 0,
            warm_allocated_bytes: 0,
            retained_high_water_bytes: 0,
            route_prepare_ns: 0,
            soak_rounds: 0,
            soak_ns: 0,
        }
    }
}

impl World {
    fn new(seed: u64) -> Self {
        Self {
            seed,
            generation: 1,
            edits: BTreeMap::new(),
        }
    }

    fn cell(&self, x: i32, y: i32) -> Cell {
        self.edits
            .get(&(x, y))
            .copied()
            .unwrap_or_else(|| terrain_cell(self.seed, x, y))
    }

    fn mine(&mut self, x: i32, y: i32) -> Result<(), String> {
        if self.cell(x, y).tile == 0 {
            return Err(format!("fixture mines air at ({x},{y})"));
        }
        self.edits.insert((x, y), Cell { tile: 0, ore: 0 });
        self.bump_generation()?;
        Ok(())
    }

    fn place(&mut self, x: i32, y: i32, tile: u8) -> Result<(), String> {
        if !(1..=5).contains(&tile) {
            return Err(format!("fixture places invalid tile {tile}"));
        }
        self.edits.insert((x, y), Cell { tile, ore: 0 });
        self.bump_generation()?;
        Ok(())
    }

    fn reveal(&mut self, x: i32, y: i32) -> Result<(), String> {
        let cell = self.cell(x, y);
        if cell.tile != 4 || cell.ore != 0 {
            return Err(format!(
                "fixture expected hidden Lumen at ({x},{y}), got tile={} ore={}",
                cell.tile, cell.ore
            ));
        }
        self.edits.insert((x, y), Cell { tile: 4, ore: 1 });
        self.bump_generation()?;
        Ok(())
    }

    fn bump_generation(&mut self) -> Result<(), String> {
        self.generation = self
            .generation
            .checked_add(1)
            .ok_or_else(|| "fixture generation overflow".to_string())?;
        Ok(())
    }
}

/// Deterministic terrain source for the fixture only; the engine under test
/// receives the resulting EDL1 snapshot and does not call this generator.
fn terrain_cell(seed: u64, x: i32, y: i32) -> Cell {
    let surface = -3 + (coordinate_hash(seed, x, 0) % 7) as i32;
    if y < surface {
        Cell { tile: 0, ore: 0 }
    } else if y == surface {
        Cell { tile: 1, ore: 0 }
    } else if y < surface + 4 {
        Cell { tile: 2, ore: 0 }
    } else if y > surface + 80 {
        Cell { tile: 5, ore: 0 }
    } else if coordinate_hash(seed, x, y) % 37 == 0 {
        Cell { tile: 4, ore: 0 }
    } else {
        Cell { tile: 3, ore: 0 }
    }
}

fn coordinate_hash(seed: u64, x: i32, y: i32) -> u64 {
    let coords = (u64::from(x as u32) << 32) | u64::from(y as u32);
    let mut value = seed ^ coords;
    value = value.wrapping_add(0x9e37_79b9_7f4a_7c15);
    value = (value ^ (value >> 30)).wrapping_mul(0xbf58_476d_1ce4_e5b9);
    value = (value ^ (value >> 27)).wrapping_mul(0x94d0_49bb_1331_11eb);
    value ^ (value >> 31)
}

/// Independent scalar oracle. Keep this separate from FrameBuilder's resolver.
pub fn reference_material(tile: u8, ore: u8) -> Result<Material, String> {
    match (tile, ore) {
        (0, 0) => Ok(Material::Air),
        (1, 0) => Ok(Material::Moss),
        (2, 0) => Ok(Material::Earth),
        (3, 0) | (4, 0) => Ok(Material::Stone),
        (4, 1) => Ok(Material::NaturalLumen),
        (4, 2) => Ok(Material::InstalledLumen),
        (5, 0) => Ok(Material::Bedrock),
        _ => Err(format!("invalid fixture tile/ore pair {tile}/{ore}")),
    }
}

fn parse_fixture(fixture: &str) -> Result<(u64, Vec<Operation>), String> {
    let mut seed = None;
    let mut operations = Vec::new();
    for (line_index, line) in fixture.lines().enumerate() {
        let fields: Vec<_> = line.split_ascii_whitespace().collect();
        if fields.is_empty() || fields[0].starts_with('#') {
            continue;
        }
        let parse_error = || format!("fixture line {} is malformed: {line}", line_index + 1);
        match fields.as_slice() {
            ["seed", value] if seed.is_none() && operations.is_empty() => {
                let digits = value.strip_prefix("0x").unwrap_or(value);
                seed = Some(u64::from_str_radix(digits, 16).map_err(|_| parse_error())?);
            }
            ["frame", name, left, top, width, height] => {
                if name.is_empty()
                    || !name
                        .bytes()
                        .all(|byte| byte.is_ascii_alphanumeric() || byte == b'_' || byte == b'-')
                {
                    return Err(parse_error());
                }
                let viewport = Viewport {
                    left: left.parse().map_err(|_| parse_error())?,
                    top: top.parse().map_err(|_| parse_error())?,
                    width: width.parse().map_err(|_| parse_error())?,
                    height: height.parse().map_err(|_| parse_error())?,
                };
                operations.push(Operation::Frame {
                    name: (*name).to_string(),
                    viewport,
                });
            }
            ["mine", x, y] => operations.push(Operation::Mine {
                x: x.parse().map_err(|_| parse_error())?,
                y: y.parse().map_err(|_| parse_error())?,
            }),
            ["place", x, y, tile] => operations.push(Operation::Place {
                x: x.parse().map_err(|_| parse_error())?,
                y: y.parse().map_err(|_| parse_error())?,
                tile: tile.parse().map_err(|_| parse_error())?,
            }),
            ["reveal", x, y] => operations.push(Operation::Reveal {
                x: x.parse().map_err(|_| parse_error())?,
                y: y.parse().map_err(|_| parse_error())?,
            }),
            _ => return Err(parse_error()),
        }
    }
    let seed = seed.ok_or_else(|| "fixture has no seed".to_string())?;
    if operations.is_empty() || !matches!(operations.first(), Some(Operation::Frame { .. })) {
        return Err("fixture must start with a cold-entry frame".to_string());
    }
    Ok((seed, operations))
}

pub fn build_snapshots(fixture: &str) -> Result<Vec<FrameSnapshot>, String> {
    let (seed, operations) = parse_fixture(fixture)?;
    let mut world = World::new(seed);
    let mut snapshots = Vec::new();
    for operation in operations {
        match operation {
            Operation::Mine { x, y } => world.mine(x, y)?,
            Operation::Place { x, y, tile } => world.place(x, y, tile)?,
            Operation::Reveal { x, y } => world.reveal(x, y)?,
            Operation::Frame { name, viewport } => {
                let area = checked_viewport_area(viewport)?;
                let mut packet = Vec::with_capacity(FRAME_HEADER + area * 2);
                packet.extend_from_slice(b"EDL1");
                packet.extend_from_slice(&viewport.width.to_le_bytes());
                packet.extend_from_slice(&viewport.height.to_le_bytes());
                packet.extend_from_slice(&viewport.left.to_le_bytes());
                packet.extend_from_slice(&viewport.top.to_le_bytes());
                let mut expected = Vec::with_capacity(area);
                for row in 0..viewport.height {
                    for column in 0..viewport.width {
                        let x = viewport.left + i32::from(column);
                        let y = viewport.top + i32::from(row);
                        let cell = world.cell(x, y);
                        packet.extend_from_slice(&[cell.tile, cell.ore]);
                        expected.push(reference_material(cell.tile, cell.ore)?);
                    }
                }
                if name == "wide_dense"
                    && (viewport.width != 128
                        || viewport.height != 128
                        || expected
                            .iter()
                            .filter(|&&material| material != Material::Air)
                            .count()
                            <= area / 2)
                {
                    return Err("wide_dense must be a dense 128x128 terrain frame".to_string());
                }
                let chunk_payloads = visible_chunk_payloads(&world, viewport)?;
                snapshots.push(FrameSnapshot {
                    name,
                    viewport,
                    generation: world.generation,
                    packet,
                    expected,
                    chunk_payloads,
                });
            }
        }
    }
    if snapshots.len() < 8 || snapshots.len() > 64 {
        return Err(format!(
            "fixture frame count {} outside 8..=64",
            snapshots.len()
        ));
    }
    let hidden = snapshots.iter().any(|frame| {
        frame
            .packet
            .get(FRAME_HEADER..)
            .is_some_and(|pairs| pairs.chunks_exact(2).any(|pair| pair == [4, 0]))
    });
    let revealed = snapshots.iter().any(|frame| {
        frame
            .packet
            .get(FRAME_HEADER..)
            .is_some_and(|pairs| pairs.chunks_exact(2).any(|pair| pair == [4, 1]))
    });
    if !hidden || !revealed {
        return Err("fixture must contain hidden and revealed Lumen".to_string());
    }
    Ok(snapshots)
}

fn checked_viewport_area(viewport: Viewport) -> Result<usize, String> {
    if !(1..=128).contains(&viewport.width) || !(1..=128).contains(&viewport.height) {
        return Err(format!(
            "invalid replay viewport {}x{}",
            viewport.width, viewport.height
        ));
    }
    viewport
        .left
        .checked_add(i32::from(viewport.width))
        .ok_or_else(|| "replay viewport exceeds signed x bounds".to_string())?;
    viewport
        .top
        .checked_add(i32::from(viewport.height))
        .ok_or_else(|| "replay viewport exceeds signed y bounds".to_string())?;
    Ok(usize::from(viewport.width) * usize::from(viewport.height))
}

fn visible_chunk_payloads(world: &World, viewport: Viewport) -> Result<Vec<RenderChunk>, String> {
    let _ = checked_viewport_area(viewport)?;
    let last_x = viewport.left + i32::from(viewport.width) - 1;
    let last_y = viewport.top + i32::from(viewport.height) - 1;
    let min_x = viewport.left.div_euclid(CHUNK_SIDE);
    let max_x = last_x.div_euclid(CHUNK_SIDE);
    let min_y = viewport.top.div_euclid(CHUNK_SIDE);
    let max_y = last_y.div_euclid(CHUNK_SIDE);
    let mut chunks = Vec::new();
    for cy in min_y..=max_y {
        for cx in min_x..=max_x {
            let key = Chunk { x: cx, y: cy };
            chunks.push(chunk_payload(world, key)?);
        }
    }
    Ok(chunks)
}

fn chunk_materials(world: &World, key: Chunk) -> Result<[Material; 1_024], String> {
    let origin_x = i64::from(key.x) * i64::from(CHUNK_SIDE);
    let origin_y = i64::from(key.y) * i64::from(CHUNK_SIDE);
    let mut materials = [Material::Air; 1_024];
    for row in 0..32usize {
        for column in 0..32usize {
            let x = i32::try_from(origin_x + column as i64)
                .map_err(|_| "chunk exceeds signed x bounds".to_string())?;
            let y = i32::try_from(origin_y + row as i64)
                .map_err(|_| "chunk exceeds signed y bounds".to_string())?;
            let cell = world.cell(x, y);
            materials[row * 32 + column] = reference_material(cell.tile, cell.ore)?;
        }
    }
    Ok(materials)
}

fn chunk_payload(world: &World, key: Chunk) -> Result<RenderChunk, String> {
    let materials = chunk_materials(world, key)?;
    let mut fingerprint = 0xcbf2_9ce4_8422_2325u64;
    let mut drawable = 0u16;
    let mut emissive = 0u16;
    for material in materials {
        let id = material as u8;
        fingerprint = (fingerprint ^ u64::from(id)).wrapping_mul(0x0000_0100_0000_01b3);
        drawable += u16::from(material != Material::Air);
        emissive += u16::from(material.is_emissive());
    }
    Ok(RenderChunk {
        key,
        material_fingerprint: fingerprint,
        drawable,
        emissive,
    })
}

#[allow(dead_code)]
pub fn write_frame_fixtures(frames: &[FrameSnapshot], directory: &Path) -> Result<(), String> {
    fs::create_dir_all(directory).map_err(|error| format!("create replay output: {error}"))?;
    let mut names = String::new();
    for frame in frames {
        fs::write(
            directory.join(format!("{}.edl1", frame.name)),
            &frame.packet,
        )
        .map_err(|error| format!("write {} packet: {error}", frame.name))?;
        names.push_str(&frame.name);
        names.push('\n');
    }
    fs::write(directory.join("frames.lst"), names)
        .map_err(|error| format!("write replay frame list: {error}"))
}

pub fn execute_route(
    frames: &[FrameSnapshot],
    warm_reps: usize,
    soak_rounds: usize,
) -> Result<RunReport, String> {
    if warm_reps > MAX_WARM_REPS {
        return Err(format!("warm repetitions exceed {MAX_WARM_REPS}"));
    }
    if soak_rounds > MAX_SOAK_ROUNDS {
        return Err(format!(
            "soak rounds exceed bounded maximum {MAX_SOAK_ROUNDS}"
        ));
    }
    if frames.is_empty() {
        return Err("replay has no frames".to_string());
    }
    let mut report = RunReport {
        frames: frames.len(),
        ..RunReport::default()
    };
    let route_start = Instant::now();
    let mut builder = FrameBuilder::default();
    let mut cache = Cache::new(MAX_RESIDENT, frames[0].generation)
        .map_err(|error| format!("create render cache: {error:?}"))?;
    let mut cache_generation = frames[0].generation;
    let mut prior_keys = [Chunk::default(); 25];
    let mut prior_count = 0usize;
    let mut prior_admission = None;
    let allocator_baseline = alloc_snapshot().live_bytes;

    for (frame_index, snapshot) in frames.iter().enumerate() {
        if snapshot.generation < cache_generation {
            return Err(format!(
                "non-monotonic generation at frame {}",
                snapshot.name
            ));
        }
        if snapshot.generation > cache_generation {
            let old_admission = prior_admission.take();
            cache
                .invalidate(snapshot.generation)
                .map_err(|error| format!("invalidate before {}: {error:?}", snapshot.name))?;
            for key in prior_keys[..prior_count].iter().copied() {
                if cache.get(key).is_some() {
                    return Err(format!(
                        "stale chunk retained after edit at frame {} chunk=({}, {})",
                        snapshot.name, key.x, key.y
                    ));
                }
            }
            if let Some(old_admission) = old_admission {
                if cache.apply(&old_admission, cache_generation, &[])
                    != Err(CacheError::StaleAdmission)
                {
                    return Err(format!(
                        "old admission survived edit generation at frame {}",
                        snapshot.name
                    ));
                }
            }
            cache_generation = snapshot.generation;
        }

        let before = alloc_snapshot();
        let started = Instant::now();
        let prepared = builder.prepare_packet(&snapshot.packet);
        let elapsed = started.elapsed().as_nanos();
        let after = alloc_snapshot();
        let frame = prepared.map_err(|error| match error {
            FrameError::Allocation => format!("frame {} allocation failure", snapshot.name),
            other => format!("frame {} packet rejected: {other}", snapshot.name),
        })?;
        if frame_index == 0 {
            report.cold_prepare_ns = elapsed;
            report.cold_allocations = after.allocations.saturating_sub(before.allocations);
            report.cold_allocated_bytes =
                after.allocated_bytes.saturating_sub(before.allocated_bytes);
            report.cold_retained_bytes = after.live_bytes - before.live_bytes;
        }
        report.route_prepare_ns += elapsed;
        report.retained_high_water_bytes = report
            .retained_high_water_bytes
            .max(after.live_bytes - allocator_baseline);
        verify_frame(frame, snapshot)?;
        verify_visibility_and_cache(
            frame,
            snapshot,
            &mut cache,
            &mut prior_keys,
            &mut prior_count,
            &mut prior_admission,
        )?;

        if frame_index == 0 && warm_reps != 0 {
            for sample in report.warm_prepare_ns.iter_mut().take(warm_reps) {
                let warm_before = alloc_snapshot();
                let warm_start = Instant::now();
                let warmed = builder.prepare_packet(&snapshot.packet);
                *sample = warm_start.elapsed().as_nanos();
                let warm_after = alloc_snapshot();
                let warmed = warmed
                    .map_err(|error| format!("warm frame {} rejected: {error}", snapshot.name))?;
                if warmed.materials().len() != snapshot.expected.len() {
                    return Err(format!("warm frame {} changed dimensions", snapshot.name));
                }
                report.warm_allocations += warm_after
                    .allocations
                    .saturating_sub(warm_before.allocations);
                report.warm_allocated_bytes += warm_after
                    .allocated_bytes
                    .saturating_sub(warm_before.allocated_bytes);
                report.retained_high_water_bytes = report
                    .retained_high_water_bytes
                    .max(warm_after.live_bytes - allocator_baseline);
            }
            report.warm_samples = warm_reps;
        }
    }
    report.route_prepare_ns = route_start.elapsed().as_nanos();

    let soak_start = Instant::now();
    for _ in 0..soak_rounds {
        execute_route_once(frames)?;
    }
    report.soak_ns = soak_start.elapsed().as_nanos();
    report.soak_rounds = soak_rounds;
    Ok(report)
}

fn execute_route_once(frames: &[FrameSnapshot]) -> Result<(), String> {
    let mut builder = FrameBuilder::default();
    let mut cache = Cache::new(MAX_RESIDENT, frames[0].generation)
        .map_err(|error| format!("soak cache init: {error:?}"))?;
    let mut cache_generation = frames[0].generation;
    let mut prior_keys = [Chunk::default(); 25];
    let mut prior_count = 0usize;
    let mut prior_admission = None;
    for snapshot in frames {
        if snapshot.generation > cache_generation {
            let old_admission = prior_admission.take();
            cache
                .invalidate(snapshot.generation)
                .map_err(|error| format!("soak invalidate: {error:?}"))?;
            for key in prior_keys[..prior_count].iter().copied() {
                if cache.get(key).is_some() {
                    return Err(format!("soak retained stale chunk at {}", snapshot.name));
                }
            }
            if let Some(old_admission) = old_admission {
                if cache.apply(&old_admission, cache_generation, &[])
                    != Err(CacheError::StaleAdmission)
                {
                    return Err(format!("soak stale admission at {}", snapshot.name));
                }
            }
            cache_generation = snapshot.generation;
        }
        let frame = builder
            .prepare_packet(&snapshot.packet)
            .map_err(|error| format!("soak frame {} rejected: {error}", snapshot.name))?;
        verify_frame(frame, snapshot)?;
        verify_visibility_and_cache(
            frame,
            snapshot,
            &mut cache,
            &mut prior_keys,
            &mut prior_count,
            &mut prior_admission,
        )?;
    }
    Ok(())
}

fn verify_frame(frame: &Frame, snapshot: &FrameSnapshot) -> Result<(), String> {
    if frame.viewport() != snapshot.viewport || frame.materials().len() != snapshot.expected.len() {
        return Err(format!("frame {} header/extent mismatch", snapshot.name));
    }
    for (index, (&actual, &expected)) in frame
        .materials()
        .iter()
        .zip(snapshot.expected.iter())
        .enumerate()
    {
        if actual != expected {
            return Err(material_mismatch(snapshot, index, expected, actual));
        }
    }
    for material in Material::DRAW_ORDER {
        let mut expected_index = 0usize;
        for (index, &value) in snapshot.expected.iter().enumerate() {
            if value == material {
                let Some(&actual_index) = frame.batch(material).get(expected_index) else {
                    return Err(material_mismatch(snapshot, index, material, Material::Air));
                };
                if usize::from(actual_index) != index {
                    return Err(material_mismatch(
                        snapshot,
                        index,
                        material,
                        frame.materials()[usize::from(actual_index)],
                    ));
                }
                expected_index += 1;
            }
        }
        if frame.batch(material).len() != expected_index {
            let index = frame
                .batch(material)
                .get(expected_index)
                .copied()
                .map(usize::from)
                .unwrap_or(0);
            return Err(material_mismatch(
                snapshot,
                index,
                snapshot
                    .expected
                    .get(index)
                    .copied()
                    .unwrap_or(Material::Air),
                frame
                    .materials()
                    .get(index)
                    .copied()
                    .unwrap_or(Material::Air),
            ));
        }
    }
    let hidden = snapshot.packet[FRAME_HEADER..]
        .chunks_exact(2)
        .filter(|pair| pair[0] == 4 && pair[1] == 0)
        .count();
    let revealed = snapshot.packet[FRAME_HEADER..]
        .chunks_exact(2)
        .filter(|pair| pair[0] == 4 && pair[1] != 0)
        .count();
    if hidden > 0 {
        for (index, pair) in snapshot.packet[FRAME_HEADER..].chunks_exact(2).enumerate() {
            if pair[0] == 4 && pair[1] == 0 && frame.materials()[index] != Material::Stone {
                return Err(material_mismatch(
                    snapshot,
                    index,
                    Material::Stone,
                    frame.materials()[index],
                ));
            }
        }
    }
    if snapshot.name == "ore_hidden" && hidden == 0 {
        return Err("hidden-ore frame contains no masked Lumen".to_string());
    }
    if snapshot.name == "ore_revealed" && revealed == 0 {
        return Err("revealed-ore frame contains no visible Lumen".to_string());
    }
    Ok(())
}

fn verify_visibility_and_cache(
    frame: &Frame,
    snapshot: &FrameSnapshot,
    cache: &mut Cache,
    prior_keys: &mut [Chunk; 25],
    prior_count: &mut usize,
    prior_admission: &mut Option<Admission>,
) -> Result<(), String> {
    let visibility = Visibility::from_frame(frame)
        .ok_or_else(|| format!("frame {} has no visibility", snapshot.name))?;
    let visible = visibility.chunks();
    if visible.len() != snapshot.chunk_payloads.len() {
        return Err(format!(
            "frame {} visible chunk count mismatch",
            snapshot.name
        ));
    }
    for (span, expected_chunk) in visible.iter().zip(snapshot.chunk_payloads.iter()) {
        if span.key != expected_chunk.key {
            return Err(format!(
                "frame {} first chunk mismatch expected=({}, {}) actual=({}, {})",
                snapshot.name, expected_chunk.key.x, expected_chunk.key.y, span.key.x, span.key.y
            ));
        }
        let mut drawable = 0u16;
        let mut emissive = 0u16;
        for row in usize::from(span.top)..usize::from(span.bottom) {
            for column in usize::from(span.left)..usize::from(span.right) {
                let material =
                    snapshot.expected[row * usize::from(snapshot.viewport.width) + column];
                drawable += u16::from(material != Material::Air);
                emissive += u16::from(material.is_emissive());
            }
        }
        if span.drawable != drawable || span.emissive != emissive {
            let index = usize::from(span.top) * usize::from(snapshot.viewport.width)
                + usize::from(span.left);
            return Err(material_mismatch(
                snapshot,
                index,
                snapshot.expected[index],
                frame.materials()[index],
            ));
        }
    }
    let last_x = snapshot.viewport.left + i32::from(snapshot.viewport.width) - 1;
    let last_y = snapshot.viewport.top + i32::from(snapshot.viewport.height) - 1;
    let admission = cache
        .plan(
            ChunkViewport {
                left: snapshot.viewport.left,
                top: snapshot.viewport.top,
                right: last_x,
                bottom: last_y,
            },
            0,
            MAX_RESIDENT,
            MAX_RESIDENT,
        )
        .map_err(|error| format!("frame {} chunk plan: {error:?}", snapshot.name))?;
    let mut payloads = [RenderChunk::default(); MAX_RESIDENT];
    for (index, key) in admission.loads().iter().copied().enumerate() {
        let Some(payload) = snapshot
            .chunk_payloads
            .iter()
            .find(|payload| payload.key == key)
        else {
            return Err(format!(
                "frame {} planned non-visible chunk=({}, {})",
                snapshot.name, key.x, key.y
            ));
        };
        payloads[index] = *payload;
    }
    cache
        .apply(
            &admission,
            snapshot.generation,
            &payloads[..admission.loads().len()],
        )
        .map_err(|error| format!("frame {} cache apply: {error:?}", snapshot.name))?;
    for payload in snapshot.chunk_payloads.iter().copied() {
        if cache.get(payload.key) != Some(payload) {
            let key = payload.key;
            return Err(format!(
                "stale chunk frame={} chunk=({}, {}) expected fingerprint={:016x} actual={:?}",
                snapshot.name,
                key.x,
                key.y,
                payload.material_fingerprint,
                cache.get(key).map(|entry| entry.material_fingerprint)
            ));
        }
    }
    *prior_count = visible.len();
    for (slot, span) in prior_keys.iter_mut().zip(visible.iter()) {
        *slot = span.key;
    }
    *prior_admission = Some(admission);
    Ok(())
}

fn material_mismatch(
    snapshot: &FrameSnapshot,
    index: usize,
    expected: Material,
    actual: Material,
) -> String {
    let width = usize::from(snapshot.viewport.width);
    let x = snapshot.viewport.left + (index % width) as i32;
    let y = snapshot.viewport.top + (index / width) as i32;
    format!(
        "EIDOLITH_REPLAY_MISMATCH frame={} world=({}, {}) chunk=({}, {}) material expected={} actual={}",
        snapshot.name,
        x,
        y,
        x.div_euclid(CHUNK_SIDE),
        y.div_euclid(CHUNK_SIDE),
        material_name(expected),
        material_name(actual)
    )
}

pub fn material_name(material: Material) -> &'static str {
    match material {
        Material::Air => "Air",
        Material::Moss => "Moss",
        Material::Earth => "Earth",
        Material::Stone => "Stone",
        Material::Bedrock => "Bedrock",
        Material::NaturalLumen => "NaturalLumen",
        Material::InstalledLumen => "InstalledLumen",
    }
}

pub fn first_chunk_material_difference(
    expected: &[Material; 1_024],
    actual: &[Material; 1_024],
    key: Chunk,
) -> Option<(i32, i32, Material, Material)> {
    for index in 0..1_024 {
        if expected[index] != actual[index] {
            let x = key.x * CHUNK_SIDE + (index % 32) as i32;
            let y = key.y * CHUNK_SIDE + (index / 32) as i32;
            return Some((x, y, expected[index], actual[index]));
        }
    }
    None
}

/// Simulate an omitted caller invalidation and prove the same oracle catches
/// the stale generation, then prove the real Cache API clears and reloads it.
pub fn stale_chunk_injection_detected() -> Result<(), String> {
    let mut world = World::new(0x0e1d_0117);
    let key = Chunk::from_world(40, 9);
    let old_materials = chunk_materials(&world, key)?;
    let old_payload = chunk_payload(&world, key)?;
    let mut cache = Cache::new(4, world.generation).map_err(|error| format!("{error:?}"))?;
    let one_cell = ChunkViewport {
        left: 40,
        top: 9,
        right: 40,
        bottom: 9,
    };
    let initial = cache
        .plan(one_cell, 0, 4, 4)
        .map_err(|error| format!("{error:?}"))?;
    if initial.loads() != [key] {
        return Err("injected stale test did not admit the target chunk".to_string());
    }
    cache
        .apply(&initial, world.generation, &[old_payload])
        .map_err(|error| format!("seed stale cache: {error:?}"))?;
    world.reveal(40, 9)?;
    let expected_materials = chunk_materials(&world, key)?;
    let expected_payload = chunk_payload(&world, key)?;
    let stale_payload = cache
        .get(key)
        .ok_or_else(|| "injected stale chunk unexpectedly vanished".to_string())?;
    let difference = first_chunk_material_difference(&expected_materials, &old_materials, key)
        .ok_or_else(|| "injected stale material oracle failed to detect edit".to_string())?;
    if stale_payload.material_fingerprint == expected_payload.material_fingerprint
        || difference != (40, 9, Material::NaturalLumen, Material::Stone)
    {
        return Err(format!(
            "stale injection produced unexpected first difference at ({}, {}) expected={} stale={}",
            difference.0,
            difference.1,
            material_name(difference.2),
            material_name(difference.3)
        ));
    }
    cache
        .invalidate(world.generation)
        .map_err(|error| format!("correct stale invalidation failed: {error:?}"))?;
    if cache.get(key).is_some() {
        return Err("real cache retained the edited chunk after invalidate".to_string());
    }
    let reload = cache
        .plan(one_cell, 0, 4, 4)
        .map_err(|error| format!("reload plan: {error:?}"))?;
    if reload.loads() != [key] {
        return Err("invalidated cache did not request edited chunk again".to_string());
    }
    cache
        .apply(&reload, world.generation, &[expected_payload])
        .map_err(|error| format!("reload edited chunk: {error:?}"))?;
    if cache.get(key) != Some(expected_payload) {
        return Err("reloaded chunk differs from current world fingerprint".to_string());
    }
    Ok(())
}

#[allow(dead_code)]
pub fn report_text(report: &RunReport) -> String {
    let mut sorted = report.warm_prepare_ns;
    sorted[..report.warm_samples].sort_unstable();
    let p50 = if report.warm_samples == 0 {
        0
    } else {
        sorted[(report.warm_samples - 1) / 2]
    };
    let p95 = if report.warm_samples == 0 {
        0
    } else {
        sorted[((report.warm_samples - 1) * 95) / 100]
    };
    format!(
        "backend=CPU_HOST frames={} cold_prepare_us={:.3} cold_allocations={} cold_allocated_bytes={} cold_retained_bytes={} warm_samples={} warm_mean_us={:.3} warm_p50_us={:.3} warm_p95_us={:.3} warm_allocations={} warm_allocated_bytes={} retained_high_water_bytes={} route_elapsed_ms={:.3} soak_rounds={} soak_elapsed_ms={:.3} software_vulkan=not_run real_gpu=not_measured fold_fps=not_measured",
        report.frames,
        report.cold_prepare_ns as f64 / 1_000.0,
        report.cold_allocations,
        report.cold_allocated_bytes,
        report.cold_retained_bytes,
        report.warm_samples,
        if report.warm_samples == 0 { 0.0 } else { report.warm_prepare_ns[..report.warm_samples].iter().sum::<u128>() as f64 / report.warm_samples as f64 / 1_000.0 },
        p50 as f64 / 1_000.0,
        p95 as f64 / 1_000.0,
        report.warm_allocations,
        report.warm_allocated_bytes,
        report.retained_high_water_bytes,
        report.route_prepare_ns as f64 / 1_000_000.0,
        report.soak_rounds,
        report.soak_ns as f64 / 1_000_000.0,
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    const FIXTURE: &str = include_str!("../../fixtures/replay-lab-v1.txt");

    #[test]
    fn stale_chunk_injection_is_detected_then_real_cache_reloads() {
        stale_chunk_injection_detected().unwrap();
    }

    #[test]
    fn fixed_seed_route_drives_frame_visibility_and_chunk_cache() {
        let snapshots = build_snapshots(FIXTURE).unwrap();
        assert_eq!(snapshots.len(), 12);
        assert_eq!(snapshots.last().unwrap().viewport.width, 128);
        assert_eq!(snapshots.last().unwrap().viewport.height, 128);
        let report = execute_route(&snapshots, 4, 0).unwrap();
        assert_eq!(report.frames, snapshots.len());
    }
}
