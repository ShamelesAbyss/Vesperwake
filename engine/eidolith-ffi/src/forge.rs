//! Detached World Forge creation and preview. Uses the same Unified world
//! factory as final generation, without a session, renderer or slot mutation.
use eidolith::{
    cataclysm::{Blight, Difficulty, History},
    genesis::Size,
    vesper_world::{forge_preview::WORDS, VesperWorld},
    worldforge::{watershed::ForgeConfig, WorldKey},
};
use std::panic::{catch_unwind, AssertUnwindSafe};

fn settings(words: &[i32]) -> Option<ForgeConfig> {
    if words.len() != 24 || !words.iter().all(|v| (-3..=3).contains(v)) {
        return None;
    }
    Some(ForgeConfig(std::array::from_fn(|i| words[i] as i8)))
}

/// # Safety
/// `values` names 24 readable signed words. `out` has exactly WORDS
/// writable elements. The two regions are disjoint for the call.
#[no_mangle]
pub unsafe extern "C" fn eidolith_forge_preview_v1(
    seed: i64,
    size: u32,
    values: *const i32,
    n: usize,
    out: *mut i32,
    cap: usize,
) -> i32 {
    if values.is_null() || n != 24 || out.is_null() || cap != WORDS {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let Some(&size) = Size::ALL.get(size as usize) else {
            return -1;
        };
        let Some(config) = settings(unsafe { std::slice::from_raw_parts(values, n) }) else {
            return -1;
        };
        // Identity never participates in geography. Tests compare this key to
        // independently created, persisted worlds with different UUIDs.
        let Some(page) = VesperWorld::begin_forged(
            WorldKey {
                id: [1; 16],
                seed,
                size,
            },
            1,
            config,
        )
        .and_then(|w| w.forge_preview()) else {
            return -2;
        };
        unsafe { std::ptr::copy_nonoverlapping(page.as_ptr(), out, WORDS) };
        WORDS as i32
    }))
    .unwrap_or(-8)
}

/// # Safety
/// The caller supplies a disjoint 24-word input and a writable destination of cap bytes.
#[no_mangle]
pub unsafe extern "C" fn eidolith_forge_create_v1(
    seed: i64,
    high: u64,
    low: u64,
    size: u32,
    difficulty: u32,
    sworn: u32,
    hero_high: u64,
    hero_low: u64,
    values: *const i32,
    n: usize,
    out: *mut u8,
    cap: usize,
) -> i32 {
    if values.is_null() || n != 24 || out.is_null() || cap == 0 {
        return -1;
    }
    catch_unwind(AssertUnwindSafe(|| {
        let Some(&size) = Size::ALL.get(size as usize) else {
            return -1;
        };
        let Some(&difficulty) =
            [Difficulty::Easy, Difficulty::Medium, Difficulty::Hard].get(difficulty as usize)
        else {
            return -1;
        };
        let Some(config) = settings(unsafe { std::slice::from_raw_parts(values, n) }) else {
            return -1;
        };
        let uuid = |a: u64, b: u64| ((u128::from(a) << 64) | u128::from(b)).to_be_bytes();
        let key = WorldKey {
            id: uuid(high, low),
            seed,
            size,
        };
        let hero = uuid(hero_high, hero_low);
        let Some(mut world) = (match sworn {
            0 if hero == [0; 16] => VesperWorld::begin_forged(key, 1, config),
            1 if hero != [0; 16] => VesperWorld::begin_forged_oath(key, hero, 1, config),
            _ => None,
        }) else {
            return -1;
        };
        if difficulty != Difficulty::Medium {
            world.wild.history = Some(History::new(
                eidolith::wild::identity(key),
                difficulty,
                Blight::Nullbloom,
            ));
        }
        let bytes = world.encode_save();
        if bytes.len() > cap {
            return -2;
        }
        unsafe { std::ptr::copy_nonoverlapping(bytes.as_ptr(), out, bytes.len()) };
        bytes.len() as i32
    }))
    .unwrap_or(-8)
}
