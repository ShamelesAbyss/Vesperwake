// SPDX-License-Identifier: Apache-2.0
//! Vesperwake-only export admission. Never borrow the running world, advance
//! a session, create another ID or install a decoded snapshot into a runtime.

use eidolith::vesper_world::{VesperWorld, MAX_NATIVE_SAVE_LENGTH};

fn ordinary_oath(frame: &[i32; 28]) -> bool {
    frame[0] == 0x4f415431 && frame[1..].iter().all(|&n| n == 0)
}

/// Validate an exact committed VPC1 snapshot with the game's full decoder.
/// Returns 1 only for the requested world with no one-life history.
///
/// # Safety
/// For in-range lengths, bytes must be readable and immutable for len bytes.
#[no_mangle]
pub unsafe extern "C" fn vesperwake_archive_allowed_v1(
    bytes: *const u8,
    len: usize,
    high: u64,
    low: u64,
) -> i32 {
    if bytes.is_null() || !(116..=MAX_NATIVE_SAVE_LENGTH).contains(&len) || (high | low) == 0 {
        return 0;
    }
    std::panic::catch_unwind(|| {
        let data = unsafe { std::slice::from_raw_parts(bytes, len) };
        if !data.starts_with(b"VPC1") {
            return 0;
        }
        let id = ((u128::from(high) << 64) | u128::from(low)).to_be_bytes();
        let Ok(world) = VesperWorld::decode_save(data, 1) else {
            return 0;
        };
        i32::from(
            world.continental_key().map(|key| key.id) == Some(id)
                && ordinary_oath(&world.roots_frame(31)),
        )
    })
    .unwrap_or(0)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::runtime_v2::{
        eidolith_world_create_overdrive_v1, eidolith_world_create_unified_v1,
        eidolith_world_create_watershed_v1,
    };

    fn allowed(bytes: &[u8]) -> bool {
        unsafe { vesperwake_archive_allowed_v1(bytes.as_ptr(), bytes.len(), u64::MAX, 12) == 1 }
    }

    fn seal(data: &mut [u8]) {
        let at = data.len() - 4;
        let crc = eidolith::vesper_world::crc32_ieee(&data[..at]);
        data[at..].copy_from_slice(&crc.to_be_bytes());
    }

    #[test]
    fn admits_the_exact_negative_seed_snapshot_in_the_jvm_archive_test() {
        let hex = include_str!("../../../core/src/test/resources/nightfall_hard.hex").trim();
        let bytes: Vec<_> = (0..hex.len())
            .step_by(2)
            .map(|i| u8::from_str_radix(&hex[i..i + 2], 16).unwrap())
            .collect();
        assert_eq!(
            unsafe {
                vesperwake_archive_allowed_v1(
                    bytes.as_ptr(),
                    bytes.len(),
                    0x8102030405060708,
                    0x090a0b0c0d0e0f10,
                )
            },
            1
        );
    }

    #[test]
    fn refuses_untrusted_lengths_foreign_ids_and_unknown_tags() {
        let mut data = [0; 8192];
        let n = unsafe {
            eidolith_world_create_unified_v1(
                -142,
                u64::MAX,
                12,
                0,
                1,
                0,
                0,
                0,
                data.as_mut_ptr(),
                data.len(),
            )
        };
        assert!(n > 0);
        let raw = &data[..n as usize];
        assert!(allowed(raw));
        for n in [0, 1, 115, MAX_NATIVE_SAVE_LENGTH + 1, usize::MAX] {
            assert_eq!(
                unsafe { vesperwake_archive_allowed_v1(raw.as_ptr(), n, 1, 2) },
                0
            );
        }
        assert_eq!(
            unsafe { vesperwake_archive_allowed_v1(std::ptr::null(), raw.len(), 1, 2) },
            0
        );
        assert_eq!(
            unsafe { vesperwake_archive_allowed_v1(raw.as_ptr(), raw.len(), u64::MAX, 13) },
            0
        );
        assert!(!allowed(&raw[..raw.len() - 1]));
        for at in [0, 4, 6, 23, 31, 32, 33, 34, 38, raw.len() - 12] {
            let mut corrupt = raw.to_vec();
            corrupt[at] ^= 0xff;
            seal(&mut corrupt);
            assert!(!allowed(&corrupt), "resealed mutation at {at}");
        }
        let mut other = [0; 28];
        assert!(!ordinary_oath(&other));
        other[0] = 0x4f415431;
        other[1] = 4;
        assert!(!ordinary_oath(&other));
        other[1] = 0;
        other[2] = 1;
        assert!(!ordinary_oath(&other));
    }

    #[test]
    fn ordinary_only_across_terrain_revisions_and_retirement() {
        for factory in [
            eidolith_world_create_unified_v1,
            eidolith_world_create_overdrive_v1,
            eidolith_world_create_watershed_v1,
        ] {
            for sworn in [0, 1] {
                let mut data = [0; 8192];
                let n = unsafe {
                    factory(
                        142,
                        u64::MAX,
                        12,
                        2,
                        1,
                        sworn,
                        0,
                        u64::from(sworn),
                        data.as_mut_ptr(),
                        data.len(),
                    )
                };
                assert!(n > 0);
                let raw = &data[..n as usize];
                let mut world = VesperWorld::decode_save(raw, 9).unwrap();
                assert_eq!(allowed(raw), sworn == 0);
                if sworn == 1 {
                    world.hearth_damage(100);
                    assert_eq!(world.roots_frame(31)[1], 2);
                    assert!(!allowed(&world.encode_save()));
                    let rev = world.roots_frame(3)[1] as u32;
                    assert!(world.roots_use(9, rev, 168));
                    assert_eq!(world.roots_frame(31)[1], 3);
                    assert!(!allowed(&world.encode_save()));
                }
            }
        }
    }
}
