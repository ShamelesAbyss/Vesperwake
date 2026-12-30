use super::*;
use crate::{
    cataclysm::{Age, Difficulty, Victory},
    genesis::Size,
    vesper_world::{crc32_ieee, MINE_MINED, MINE_WORKING, RECIPE_PRESS_STONE},
    wild::identity,
    worldforge::WorldKey,
};

mod pollenveil;
mod shuttle;
mod traces;
mod wayside;

fn world(seed: i64, size: Size, kind: Blight) -> VesperWorld {
    let key = WorldKey {
        seed,
        size,
        id: [26; 16],
    };
    let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
    w.wild.history = Some(History::native(identity(key), Difficulty::Medium, kind));
    w
}

fn wait(w: &mut VesperWorld, n: i32) {
    for _ in 0..n {
        w.step_tick(0., false);
    }
}

fn reopen(w: &mut VesperWorld) {
    let bytes = w.encode_save();
    let cold = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(cold.encode_save(), bytes);
    *w = cold;
}

fn command(w: &mut VesperWorld, verb: i32) {
    let p = w.wild_frame();
    assert!(
        [p[8], p[9], p[26]].contains(&verb),
        "missing {verb} at {},{} {p:?}",
        w.x,
        w.y
    );
    let id = w.world_session_id;
    let rev = p[10] as u32;
    assert!(!w.wild_use(id + 1, rev, verb));
    assert!(w.wild_use(id, rev, verb));
    assert!(!w.wild_use(id, rev, verb));
}

fn dig(w: &mut VesperWorld, x: i32, y: i32) {
    for _ in 0..32 {
        wait(w, 1);
        match w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y) {
            MINE_MINED => return,
            MINE_WORKING => (),
            code => panic!("mining {x},{y} from {},{} rejected {code}", w.x, w.y),
        }
    }
    panic!("work timed out");
}

fn walk(w: &mut VesperWorld, x: i32) {
    let mut stuck = 0;
    for _ in 0..800 {
        let before = w.x;
        let dx = f64::from(x) + 0.5 - before;
        if dx.abs() < 0.03 && w.is_grounded() {
            return;
        }
        if stuck > 12 && w.is_grounded() && w.wild_frame()[9] == 83 {
            command(w, 83);
            stuck = 0;
        }
        w.step_tick((dx / 0.11).clamp(-1., 1.), stuck > 3 && w.is_grounded());
        if before == w.x {
            stuck += 1
        } else {
            stuck = 0
        }
    }
    panic!("blocked at {},{} toward {x}", w.x, w.y);
}

#[test]
fn native_bodies_require_exact_tags_masks_identity_and_awakened_chime() {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    let k = w.continental_key().unwrap();
    let bytes = w.encode_save();
    let offset = 38 + u32::from_be_bytes(bytes[34..38].try_into().unwrap()) as usize;
    assert_eq!(&bytes[offset..offset + 9], b"WLD1CTLY\x01");
    assert_eq!(bytes[offset + 37], 0x83);
    reopen(&mut w);
    let mut broken = bytes.clone();
    broken[offset + 37] = 0x81;
    assert!(VesperWorld::decode_save(&broken, 1).is_err());
    for (at, value) in [
        (8, 2),
        (37, 3),
        (37, 0x80),
        (37, 0x84),
        (37, 0xff),
        (38, 1),
        (39, 1),
        (45, 255),
        (49, 2),
        (49, 3),
        (49, 4),
        (49, 5),
        (49, 16),
    ] {
        let mut changed = bytes.clone();
        changed[offset + at] = value;
        let end = changed.len() - 4;
        let crc = crc32_ieee(&changed[..end]);
        changed[end..].copy_from_slice(&crc.to_be_bytes());
        assert!(
            VesperWorld::decode_save(&changed, 1).is_err(),
            "accepted {at}={value}"
        );
    }
    let mut foreign = k;
    foreign.id[0] ^= 1;
    assert!(History::decode(identity(foreign), &bytes[offset + 4..offset + 46]).is_none());
    for tag in 0..=255 {
        let mut body = bytes[offset + 4..offset + 46].to_vec();
        body[33] = tag;
        assert_eq!(
            History::decode(identity(k), &body).is_some(),
            matches!(tag, 1 | 2 | 0x81..=0x83)
        );
    }
}

#[test]
fn eight_distinct_seals_then_both_relics_unlock_both_gifts() {
    use crate::cataclysm::encounters::{Craft, Stock};
    let mut w = world(-73, Size::Tiny, Blight::Convergence);
    w.wild.tools = 1;
    let mut stock = Stock {
        silver: 20,
        slag: 13,
        crystal: 5,
        amber: 5,
        forge: false,
    };
    for (i, b) in Boss::ALL.into_iter().enumerate() {
        let h = w.wild.history.as_mut().unwrap();
        assert!(h.ending().is_none());
        assert_eq!(
            h.defeat(b),
            Some(if i == 5 {
                Victory::Sundering(b)
            } else {
                Victory::First(b)
            })
        );
        assert_eq!(h.defeat(b), Some(Victory::Repeat));
        assert_eq!(h.age() == Age::Ascension, i >= 5);
        assert_eq!(h.count(), (i + 1).min(8));
        if i == 5 {
            assert!(stock.craft(h, Craft::DawnForge));
            assert!(!stock.craft(h, Craft::HollowMail));
            assert!(!stock.craft(h, Craft::MarrowBow));
        }
        if i == 6 {
            assert!(stock.craft(h, Craft::HollowMail));
            assert!(!stock.craft(h, Craft::MarrowBow));
        }
        if i == 7 {
            assert!(stock.craft(h, Craft::MarrowBow));
        }
        reopen(&mut w);
    }
    let p = w.wild_frame();
    assert_eq!((p[12], p[22] & 16, p[23], p[24]), (0x3ff, 16, 8, 3));
    assert_eq!(
        w.wild.history.as_ref().unwrap().ending(),
        Some(Blight::Convergence)
    );
    let mut missing = w.wild.history.as_ref().unwrap().encode();
    missing[34] &= !(1 << 7);
    let id = identity(w.continental_key().unwrap());
    assert!(History::decode(id, &missing).unwrap().ending().is_none());
    missing[33] = 0x82;
    assert!(History::decode(id, &missing).is_none());
    missing[33] = 0x81;
    assert_eq!(
        History::decode(id, &missing).unwrap().ending(),
        Some(Blight::Nullbloom)
    );
}

#[test]
fn the_two_strongholds_are_real_dry_stations_at_every_size() {
    for size in Size::ALL {
        let mut w = world(-716092311, size, Blight::Convergence);
        let plan = w.world_plan().unwrap();
        let atlas = plan.watershed.as_ref().unwrap().atlas.as_deref().unwrap();
        let offset = plan.y_offset;
        let places = atlas.places;
        assert!(!w.seam_band(atlas.spawn.0, atlas.spawn.1 - offset));
        assert_ne!(places[0].0, places[1].0);
        for ((x, y), boss) in [
            (places[0], Boss::HoneySaint),
            (places[1], Boss::HollowChoir),
        ] {
            let y = y - offset;
            w.x = f64::from(x) + 0.5;
            w.y = f64::from(y) - 0.72;
            assert!(w.is_grounded() && !w.blocked(w.x, w.y));
            assert_eq!(w.station(x, y), Some(boss), "{size:?} {x},{y}");
            assert_eq!(w.wild_frame()[11], 0);
            eprintln!("Convergence {size:?} {boss:?} {x},{y}");
        }
    }
}

fn unpressed_quarry(w: &mut VesperWorld) {
    wait(w, 30);
    assert_eq!(w.foot(), (69, -18));
    assert_eq!(w.inventory, [0; 6]);
    for x in [68, 67, 66] {
        for y in -18..=if x == 66 { -16 } else { -15 } {
            dig(w, x, y);
        }
    }
    assert_eq!(w.inventory, [0, 3, 3, 5, 0, 0]);
}

fn quarry(w: &mut VesperWorld) {
    unpressed_quarry(w);
    assert!(w.craft(RECIPE_PRESS_STONE, 1));
    assert_eq!(&w.inventory[1..=3], &[3, 1, 6]);
}

fn duel(w: &mut VesperWorld, boss: i32) {
    let old = w.wild_frame();
    assert_eq!(old[11], boss, "{old:?}");
    command(w, 85);
    let mut strikes = 0;
    for _ in 0..4800 {
        wait(w, 1);
        let p = w.wild_frame();
        assert_eq!(p[22], w.wild.hunt.as_ref().unwrap().y);
        match p[14] {
            1 => command(w, if p[19] % 2 == 1 { 86 } else { 87 }),
            3 if p[8] == 88 => {
                command(w, 88);
                strikes += 1;
            }
            4 => {
                command(w, 89);
                let claimed = w.wild_frame();
                assert_eq!(claimed[12], old[12] | 1 << (boss - 1));
                assert_eq!(claimed[22] >> 5, boss);
                assert_eq!(claimed[22] & 8, 8);
                assert!(strikes > 0);
                eprintln!(
                    "boss {boss} strikes {strikes} tick {} mask {}",
                    w.clock_ticks, claimed[12]
                );
                return;
            }
            5 => panic!("lost {p:?}"),
            _ => {}
        }
    }
    panic!("timed out {:?}", w.wild_frame());
}

#[test]
fn both_native_seals_can_be_earned_in_one_walk_without_grants() {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    reopen(&mut w);
    quarry(&mut w);
    let p = w.wild_frame();
    assert_eq!((p[24], p[9]), (3, 99));
    for v in [81, 82, 83, 85] {
        assert!(!w.wild_use(w.world_session_id, p[10] as u32, v));
    }
    command(&mut w, 99);
    assert_eq!(w.inventory[3], 3);
    reopen(&mut w);
    let awake = w.wild_frame();
    assert_eq!((awake[22], awake[24], awake[13], awake[15]), (1, 3, 16, 1));
    walk(&mut w, 85);
    duel(&mut w, 7);
    reopen(&mut w);
    assert_eq!(w.inventory[3], 1);
    assert_eq!(w.inventory[4], 2);
    walk(&mut w, 87);
    let front = w.wild_frame();
    assert_eq!(front[15], 3);
    assert_eq!(front[19] & 0x8000 != 0, front[11] == 8);
    // Branch from the real earned lumen supply. Cut off each neighboring
    // influence separately. Neither plant nor re-open can duplicate a lamp.
    for (lamp, rot) in [(86, true), (88, false)] {
        let mut ward = w.clone();
        assert_eq!(
            ward.place(
                ward.world_session_id,
                ward.clock_ticks as u64,
                lamp,
                -21,
                crate::vesper_world::TILE_LUMEN
            ),
            crate::vesper_world::PLACE_READY
        );
        assert!(!ward.wild_use(ward.world_session_id, front[10] as u32, 85));
        reopen(&mut ward);
        let local = ward.wild_frame();
        assert_eq!(local[11], 0);
        assert_eq!(local[19] & 0x8000 != 0, rot);
        assert_eq!(ward.inventory[4], 1);
        if rot {
            assert_eq!(local[26], 98);
            command(&mut ward, 98);
            assert_eq!(ward.inventory[1], 2);
        } else {
            // Keep two stone for the Choir. A lamp may never overdraw.
            assert_ne!(local[26], 97);
            assert_ne!(local[19] & 16384, 0);
        }
        wait(&mut ward, 360);
        assert_eq!(ward.roots_frame(100), [0; 28]);
        dig(&mut ward, lamp, -21);
        assert_eq!(ward.inventory[4], 2);
        assert!(matches!(ward.wild_frame()[11], 7 | 8));
    }
    walk(&mut w, 89);
    let p = w.wild_frame();
    assert_ne!(p[19] & 0x8000, 0);
    assert_eq!(p[19] >> 16, 0x4257);
    duel(&mut w, 8);
    reopen(&mut w);
    let p = w.wild_frame();
    assert_eq!((p[12], p[23], p[24]), (0xc0, 2, 3));
    assert_eq!(&w.inventory[1..=4], &[6, 0, 0, 2]);
}

fn mature(w: &mut VesperWorld, x: i32, kind: i32) -> i32 {
    walk(w, x);
    if kind == 1 {
        for _ in 0..8 {
            let y = w.foot().1;
            if w.tile(x, y) == crate::vesper_world::TILE_STONE {
                break;
            }
            dig(w, x, y);
            wait(w, 50);
        }
    }
    wait(w, 660);
    let y = w.foot().1;
    let page = w.roots_frame(100);
    assert_eq!(&page[..3], &[0x4352_4231, kind, 0], "at {x},{y} {page:?}");
    assert!((1..=7).contains(&page[3]));
    let caps = &page[4..4 + page[3] as usize * 3];
    assert!(
        caps.chunks_exact(3).any(|c| c[..2] == [x, y] && c[2] >= 8),
        "{caps:?}"
    );
    assert!(caps
        .chunks_exact(3)
        .all(|c| w.local_blight(c[0], c[1]).unwrap().0 as i32 == kind));
    y
}

fn cut_stock(mut w: VesperWorld, x: i32, kind: i32, crystals: u8, amber: u8) {
    let y = mature(&mut w, x, kind);
    assert_eq!(w.roots_frame(5)[9], 0);
    let tile = w.tile(x, y) as usize;
    let before = w.inventory[tile];
    let expected = [0, 0, crystals, amber];
    if kind == 2 {
        let mut cut = w.clone();
        // When the neighboring lamp socket is open the quick slot offers
        // the ward instead. Occupy it with a plain block from the quarry.
        assert_eq!(cut.wild_frame()[8], 96);
        assert_eq!(
            cut.place(
                cut.world_session_id,
                cut.clock_ticks as u64,
                x + 1,
                y - 1,
                crate::vesper_world::TILE_MOSS
            ),
            crate::vesper_world::PLACE_READY
        );
        wait(&mut cut, 60);
        assert_eq!(cut.wild_frame()[8], 80);
        command(&mut cut, 80);
        assert_eq!(cut.roots_frame(5)[9].to_be_bytes(), expected);
        reopen(&mut cut);
        assert_eq!(cut.roots_frame(5)[9].to_be_bytes(), expected);
    }
    dig(&mut w, x, y);
    eprintln!(
        "harvest {x},{y} tick {} stock {:?}",
        w.clock_ticks,
        w.roots_frame(5)[9].to_be_bytes()
    );
    assert_eq!(w.inventory[tile], before + 1);
    assert_eq!(w.roots_frame(5)[9].to_be_bytes(), expected);
    reopen(&mut w);
    if (crystals, amber) == (1, 0) {
        let bytes = w.encode_save();
        let kit = bytes.windows(4).position(|tag| tag == b"KIT1").unwrap();
        for (at, value) in [(16, 1), (17, 1), (18, 6), (19, 1)] {
            let mut forged = bytes.clone();
            forged[kit + at] = value;
            let end = forged.len() - 4;
            let crc = crc32_ieee(&forged[..end]);
            forged[end..].copy_from_slice(&crc.to_be_bytes());
            assert!(VesperWorld::decode_save(&forged, 1).is_err());
        }
    }
    assert_eq!(w.tile(x, y), 0);
    assert_eq!(w.roots_frame(100), [0; 28]);
    assert!(!w.mine_material(x, y));
    assert_eq!(w.roots_frame(5)[9].to_be_bytes(), expected);
}

#[test]
fn regional_stock_requires_claiming_each_seal_and_harvesting_a_real_bed() {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    quarry(&mut w);
    command(&mut w, 99);
    walk(&mut w, 85);
    duel(&mut w, 7);
    reopen(&mut w);
    assert_eq!(w.wild_frame()[22], 9);
    cut_stock(w.clone(), 85, 1, 1, 0);
    cut_stock(w.clone(), 89, 2, 0, 0);
    walk(&mut w, 89);
    duel(&mut w, 8);
    reopen(&mut w);
    assert_eq!(w.wild_frame()[22], 9);
    cut_stock(w.clone(), 89, 2, 0, 1);
    walk(&mut w, 87);
    assert!(w.weather_is_rain(87));
    assert_eq!(
        w.local_blight(87, w.foot().1),
        Some((Blight::GildedRot, true))
    );
    cut_stock(w, 87, 2, 1, 1);
}

#[test]
fn natural_stone_and_soil_host_their_own_colonies_before_the_chime() {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    wait(&mut w, 30);
    for (x, kind) in [(89, 2), (85, 1)] {
        let y = mature(&mut w, x, kind);
        assert_eq!(w.wild_frame()[11], 0);
        assert_eq!(w.wild.tools, 0);
        let mut harvest = w.clone();
        let tile = w.tile(x, y) as usize;
        dig(&mut harvest, x, y);
        assert_eq!(harvest.inventory[tile], w.inventory[tile] + 1);
        reopen(&mut harvest);
        assert_eq!(harvest.roots_frame(5)[9], 0);
        assert_eq!(harvest.roots_frame(100), [0; 28]);
        assert_eq!(harvest.tile(x, y), 0);
    }
}

#[test]
fn a_birthbound_world_cannot_change_its_choice_but_an_older_one_can_still_ring() {
    for (blight, verb, boss) in [(Blight::Nullbloom, 81, 7), (Blight::GildedRot, 82, 8)] {
        let mut w = world(541, Size::Tiny, blight);
        quarry(&mut w);
        let mut unbound = w.clone();
        unbound.wild.history = None;
        let mut legacy = unbound.clone();
        legacy.wild.history = Some(History::new(
            identity(legacy.continental_key().unwrap()),
            Difficulty::Hard,
            Blight::Nullbloom,
        ));
        for old in [&mut unbound, &mut legacy] {
            reopen(old);
            let page = old.wild_frame();
            assert_eq!((page[9], page[26], page[24]), (81, 82, 0));
            command(old, verb);
            reopen(old);
            let h = old.wild.history.as_ref().unwrap();
            assert!(!h.is_native());
            assert_eq!(h.blight(), blight);
            assert_eq!(h.encode()[33], blight as u8);
        }
        assert_eq!(
            legacy.wild.history.as_ref().unwrap().difficulty(),
            Difficulty::Hard
        );
        walk(&mut w, 89);
        // The forged blight is immutable on both routes. Without a full
        // offering the unawakened site stays hidden. With one, only the
        // native boss and the original optional Chime may be offered.
        let mut short = w.clone();
        if boss == 7 {
            short.inventory[3] = 1;
        } else {
            short.inventory[2] = 0;
        }
        let hidden = short.wild_frame();
        assert_eq!((hidden[11], hidden[24]), (0, blight as i32));
        assert_ne!(hidden[26], 85);
        assert!(!short.wild_use(short.world_session_id, hidden[10] as u32, 85));
        let page = w.wild_frame();
        assert_eq!(
            (page[24], page[9], page[11], page[19] >> 16),
            (blight as i32, 99, boss, 0x4257)
        );
        assert_eq!((page[22] & 1, page[26]), (0, 85));
        for forbidden in [81, 82] {
            assert!(!w.wild_use(w.world_session_id, page[10] as u32, forbidden));
            assert_eq!(w.wild_frame(), page);
        }
        let mut first = w.clone();
        command(&mut first, 85);
        assert_eq!(first.wild_frame()[11], boss);
        assert_eq!(first.wild.history.as_ref().unwrap().blight(), blight);
        assert_eq!(first.wild.tools, 0);
        command(&mut w, 99);
        assert_eq!(w.wild_frame()[11], boss);
        reopen(&mut w);
        let history = w.wild.history.as_ref().unwrap();
        assert!(history.is_native());
        assert_eq!(history.blight(), blight);
    }
}

#[test]
fn opposition_shifts_with_rain_and_real_ward_positions() {
    for rock in [false, true] {
        assert_eq!(front(false, rock, false, false), Some(Blight::Nullbloom));
        assert_eq!(front(true, rock, false, false), Some(Blight::GildedRot));
        assert_eq!(front(false, rock, true, false), Some(Blight::GildedRot));
        assert_eq!(front(true, rock, false, true), Some(Blight::Nullbloom));
    }
}

#[test]
fn paired_gardens_need_local_victory_and_open_light_on_both_sides() {
    use crate::vesper_world::{PLACE_READY, TILE_LUMEN};
    for kind in [Blight::Nullbloom, Blight::GildedRot, Blight::Convergence] {
        let mut w = world(541, Size::Tiny, kind);
        w.wild.tools = 1;
        walk(&mut w, 87);
        assert_eq!(w.foot(), (87, -20));
        w.inventory[1..=4].copy_from_slice(&[5, 0, 5, 2]);
        w.hearth_damage(48);
        assert_eq!(w.roots.hearth.hp, 52);
        let post = |w: &mut VesperWorld, x| {
            let sid = w.world_session_id;
            assert_eq!(
                w.place(sid, w.clock_ticks as u64, x, -21, TILE_LUMEN),
                PLACE_READY
            );
        };
        let active = |w: &VesperWorld| matches!(w.wild_frame()[15], 4 | 7);
        post(&mut w, 86);
        wait(&mut w, 15);
        let mut single = w.clone();
        post(&mut w, 88);
        assert!(!active(&w));
        let mut early = w.clone();
        for boss in [Boss::HollowChoir, Boss::HoneySaint] {
            early.wild.history.as_mut().unwrap().defeat(boss);
        }
        assert!(!active(&early));
        for boss in Boss::ALL.into_iter().take(6) {
            w.wild.history.as_mut().unwrap().defeat(boss).unwrap();
        }
        assert!(!active(&w));
        for boss in [Boss::HollowChoir, Boss::HoneySaint] {
            w.wild.history.as_mut().unwrap().defeat(boss);
        }
        single.wild.history.clone_from(&w.wild.history);
        assert!(!active(&single));
        reopen(&mut w);
        assert!(active(&w), "{kind:?} {:?}", w.wild_frame());
        let mut blocked = w.clone();
        dig(&mut blocked, 88, -21);
        assert!(!active(&blocked));
        let old = w.wild_frame();
        let v = old[26];
        assert!(matches!(v, 97 | 98));
        assert!(!blocked.wild_use(blocked.world_session_id, old[10] as u32, v));
        let mut restored = w.clone();
        let item = if v == 97 { 3 } else { 1 };
        let reserve = if v == 97 { 2 } else { 1 };
        w.inventory[item] = reserve;
        assert_ne!(w.wild_frame()[26], v);
        assert!(!w.wild_use(w.world_session_id, old[10] as u32, v));
        let mut pulse = restored.clone();
        pulse.wild.sundering = Some((87, 4));
        pulse.wild.pulse = 61;
        assert_eq!(pulse.wild_frame()[15], 4);
        command(&mut pulse, v);
        assert_eq!(pulse.wild.remedy, Some((v, pulse.clock_ticks + 45 * 60)));
        let mut end = restored.clone();
        command(&mut restored, v);
        assert_eq!(
            restored.wild.remedy,
            Some((v, restored.clock_ticks + 60 * 60))
        );
        assert_eq!(restored.roots.hearth.hp, 72);
        assert_eq!(restored.inventory[item], 4);
        assert_eq!(restored.wild.action.ward, 480);
        reopen(&mut restored);
        assert!(active(&restored));
        assert_eq!(restored.roots.hearth.hp, 72);
        assert!(restored.wild.remedy.is_none());
        assert_eq!(restored.wild.action.ward, 0);
        for boss in [Boss::StarWarden, Boss::CinderOracle] {
            end.wild.history.as_mut().unwrap().defeat(boss).unwrap();
        }
        end.wild.action.ward = 600;
        command(&mut end, v);
        assert_eq!(end.wild.remedy, Some((v, end.clock_ticks + 90 * 60)));
        assert_eq!(end.wild.action.ward, 600);
    }
}

#[test]
fn freehold_two_first_relics_from_one_uncommitted_world() {
    let mut original = world(541, Size::Tiny, Blight::Convergence);
    quarry(&mut original);
    reopen(&mut original);
    let prior = original.encode_save();
    let mut histories = Vec::new();
    for (x, id, stone) in [(85, 7, 2), (89, 8, 1)] {
        let mut w = original.clone();
        walk(&mut w, x);
        let offered = w.wild_frame();
        assert_eq!((offered[11], offered[22], offered[26]), (id, 0, 85));
        assert_eq!(offered[9], 99);
        let stock = w.inventory;
        command(&mut w, 85);
        wait(&mut w, 1);
        command(&mut w, 90);
        assert_eq!(w.inventory, stock);
        assert_eq!(w.wild.tools, 0);
        assert_eq!(w.wild.history.as_ref().unwrap().count(), 0);
        reopen(&mut w);
        assert_eq!(w.wild_frame()[9], 99);
        duel(&mut w, id);
        assert_eq!(w.inventory[3], stock[3] - stone);
        reopen(&mut w);
        let now = w.wild_frame();
        assert_eq!(
            (now[9], now[12], now[22] & 3, now[23]),
            (83, 1 << (id - 1), 1, 1)
        );
        assert!(!w.wild_use(w.world_session_id, now[10] as u32, 99));
        histories.push(w.encode_save());
    }
    assert_ne!(histories[0], histories[1]);
    assert_eq!(original.encode_save(), prior);
}

#[test]
fn freehold_light_without_a_pact_or_a_relic() {
    let mut w = world(541, Size::Tiny, Blight::Convergence);
    quarry(&mut w);
    let offered = w.wild_frame();
    assert_eq!(offered[26], 94, "{offered:?}");
    let (x, y) = w.foot();
    let stock = w.inventory;
    command(&mut w, 94);
    assert_eq!(w.inventory[2], stock[2] - 1);
    assert_eq!(w.inventory[3], stock[3] - 1);
    assert!(!w.wild_use(w.world_session_id, offered[10] as u32, 94));
    reopen(&mut w);
    assert_eq!(w.tile(x + 1, y - 1), crate::vesper_world::TILE_LUMEN);
    assert_eq!(w.wild.tools, 0);
    assert_eq!(w.wild.history.as_ref().unwrap().count(), 0);
    assert_eq!(w.wild_frame()[9], 99);
}
