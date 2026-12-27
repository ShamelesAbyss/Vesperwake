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

// Fatebound generation version 1. An isolated NEXUS stream means that
// opening the preview, changing UUIDs or rolling a Hero cannot change fate.
fn affliction(seed: i64, choice: u32) -> Option<Blight> {
    let resolved = if choice == 0 {
        let mut fate =
            eidolith::nexus::DeterministicRng::new(seed as u64 ^ u64::from_be_bytes(*b"VWF/FAT1"));
        1 + fate.next_bounded(2) as u32
    } else {
        choice
    };
    match resolved {
        1 => Some(Blight::Nullbloom),
        2 => Some(Blight::GildedRot),
        3 => Some(Blight::Convergence),
        _ => None,
    }
}

/// Read-only. Zero denotes a rejected choice, never a generated world.
#[no_mangle]
pub extern "C" fn eidolith_forge_affliction_v1(seed: i64, choice: u32) -> i32 {
    affliction(seed, choice).map_or(0, |b| b as i32)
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
    unsafe {
        create(
            seed, high, low, size, difficulty, sworn, hero_high, hero_low, None, values, n, out,
            cap,
        )
    }
}

/// # Safety
/// The caller supplies a disjoint 24-word input and a writable destination of cap bytes.
#[no_mangle]
pub unsafe extern "C" fn eidolith_forge_create_v2(
    seed: i64,
    high: u64,
    low: u64,
    size: u32,
    difficulty: u32,
    sworn: u32,
    hero_high: u64,
    hero_low: u64,
    choice: u32,
    values: *const i32,
    n: usize,
    out: *mut u8,
    cap: usize,
) -> i32 {
    let Some(blight) = affliction(seed, choice) else {
        return -1;
    };
    unsafe {
        create(
            seed,
            high,
            low,
            size,
            difficulty,
            sworn,
            hero_high,
            hero_low,
            Some(blight),
            values,
            n,
            out,
            cap,
        )
    }
}

#[allow(clippy::too_many_arguments)]
unsafe fn create(
    seed: i64,
    high: u64,
    low: u64,
    size: u32,
    difficulty: u32,
    sworn: u32,
    hero_high: u64,
    hero_low: u64,
    blight: Option<Blight>,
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
        if let Some(b) = blight {
            world.wild.history = Some(History::native(
                eidolith::wild::identity(key),
                difficulty,
                b,
            ));
        } else if difficulty != Difficulty::Medium {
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

#[cfg(test)]
mod tests {
    use super::*;
    use std::ptr;

    #[test]
    fn no_partial_writes_or_loss_of_custom_hero_at_the_ffi() {
        let mut config = [0; 24];
        config[3] = 3;
        config[4] = 3;
        config[22] = -2;
        let mut page = [-111; WORDS];
        let mut save = vec![255; 8192];
        unsafe {
            for (size, count, cap) in [
                (7, 24, WORDS),
                (2, 25, WORDS),
                (2, 23, WORDS),
                (2, 24, WORDS - 1),
            ] {
                assert_eq!(
                    eidolith_forge_preview_v1(
                        142,
                        size,
                        config.as_ptr(),
                        count,
                        page.as_mut_ptr(),
                        cap
                    ),
                    -1
                );
            }
            assert_eq!(
                eidolith_forge_preview_v1(142, 2, ptr::null(), 24, page.as_mut_ptr(), WORDS),
                -1
            );
            assert_eq!(
                eidolith_forge_preview_v1(142, 2, [4; 24].as_ptr(), 24, page.as_mut_ptr(), WORDS),
                -1
            );
            assert!(page.iter().all(|&v| v == -111));
            assert_eq!(
                eidolith_forge_preview_v1(142, 2, config.as_ptr(), 24, page.as_mut_ptr(), WORDS),
                WORDS as i32
            );
            for (diff, sworn, hero) in [(3, 1, 23), (1, 1, 0), (0, 0, 8), (1, 2, 7)] {
                assert_eq!(
                    eidolith_forge_create_v1(
                        142,
                        0,
                        45,
                        2,
                        diff,
                        sworn,
                        0,
                        hero,
                        config.as_ptr(),
                        24,
                        save.as_mut_ptr(),
                        save.len()
                    ),
                    -1
                );
            }
            assert_eq!(
                eidolith_forge_create_v1(
                    142,
                    0,
                    45,
                    2,
                    2,
                    1,
                    0,
                    23,
                    config.as_ptr(),
                    24,
                    save.as_mut_ptr(),
                    80
                ),
                -2
            );
            assert!(save.iter().all(|&v| v == 255));
            let len = eidolith_forge_create_v1(
                142,
                0,
                45,
                2,
                2,
                1,
                0,
                23,
                config.as_ptr(),
                24,
                save.as_mut_ptr(),
                save.len(),
            );
            assert!(len > 80);
            save.truncate(len as usize);
        }
        let world = VesperWorld::decode_save(&save, 2).unwrap();
        assert_eq!(world.forge_preview().unwrap(), page);
        assert_eq!(world.encode_save(), save);
        assert_eq!(world.roots_frame(31)[1..6], [1, 0, 0, 0, 23]);
    }

    #[test]
    fn fatebound_is_stable_and_balanced_on_signed_seeds() {
        let mut bloom = 0;
        for seed in -32768..32768 {
            let fate = eidolith_forge_affliction_v1(seed, 0);
            assert!((1..=2).contains(&fate));
            assert_eq!(fate, eidolith_forge_affliction_v1(seed, 0));
            bloom += i32::from(fate == 1);
        }
        assert!((32000..=33536).contains(&bloom));
        eprintln!(
            "Fatebound, 65536 seeds. Nullbloom {bloom}, Gilded Rot {}",
            65536 - bloom
        );
        for (seed, expected) in [
            (i64::MIN, 1),
            (-1, 1),
            (0, 1),
            (1, 2),
            (541, 2),
            (i64::MAX, 1),
        ] {
            assert_eq!(eidolith_forge_affliction_v1(seed, 0), expected);
            for choice in 1..=3 {
                assert_eq!(eidolith_forge_affliction_v1(seed, choice), choice as i32);
            }
            assert_eq!(eidolith_forge_affliction_v1(seed, 4), 0);
        }
    }

    #[test]
    fn generated_afflictions_are_immutable_across_reopen_and_oaths() {
        let mut bytes = [0xa5; 8192];
        let mut config = [0; 24];
        for choice in [4, u32::MAX] {
            assert_eq!(
                unsafe {
                    eidolith_forge_create_v2(
                        541,
                        0,
                        45,
                        0,
                        1,
                        0,
                        0,
                        0,
                        choice,
                        config.as_ptr(),
                        24,
                        bytes.as_mut_ptr(),
                        bytes.len(),
                    )
                },
                -1
            );
            assert!(bytes.iter().all(|&v| v == 0xa5));
        }
        for size in 0..7 {
            for choice in 0..=3 {
                let sworn = (size + choice) % 2;
                let difficulty = (size + choice) % 3;
                config[3] = if sworn == 1 { 2 } else { 0 };
                let seed = if size % 2 == 0 { 541 } else { -716092311 };
                let len = unsafe {
                    eidolith_forge_create_v2(
                        seed,
                        0,
                        45 + size as u64,
                        size,
                        difficulty,
                        sworn,
                        0,
                        u64::from(sworn) * 23,
                        choice,
                        config.as_ptr(),
                        24,
                        bytes.as_mut_ptr(),
                        bytes.len(),
                    )
                };
                assert!(len > 80, "{size}/{choice} error {len}");
                let save = &bytes[..len as usize];
                let world = VesperWorld::decode_save(save, 2).unwrap();
                let history = world.wild.history.as_ref().unwrap();
                assert!(history.is_native());
                let forecast = eidolith_forge_affliction_v1(seed, choice);
                assert_eq!(history.blight() as i32, forecast);
                assert_eq!(world.wild_frame()[24], forecast);
                assert_eq!(history.difficulty() as u32, difficulty);
                assert_eq!(world.wild.tools, 0);
                assert_eq!(world.encode_save(), save);
                if sworn == 1 {
                    assert_eq!(world.roots_frame(31)[1..6], [1, 0, 0, 0, 23]);
                }
            }
        }
    }
}
