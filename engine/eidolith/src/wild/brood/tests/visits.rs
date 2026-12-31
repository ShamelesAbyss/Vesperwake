use super::*;
mod kinroot;
fn family(seed: i64, ticks: u64) -> VesperWorld {
    let mut w = ready(seed, ticks);
    assert_eq!(w.roots_frame(108), [0; 28]);
    let p = w.roots_frame(106);
    assert!(w.roots_use(1, p[1] as u32, 273));
    w
}
fn wait(w: &mut VesperWorld, ticks: i32) {
    for _ in 0..ticks {
        w.step_tick(0., false);
    }
}
fn visit(w: &mut VesperWorld) {
    let before = w.encode_save();
    let p = w.roots_frame(108);
    assert_eq!(p[0], 0x424e4431);
    assert_eq!(p[2..4], [5, 274], "{p:?}");
    assert_eq!(p[10..15], [0; 5]);
    assert_eq!(p[16..], [0; 12]);
    assert_eq!(p[15], p[4] * 10);
    let sid = w.world_session_id;
    let rev = p[1] as u32;
    assert!(!w.roots_command(sid, rev, 274, 1));
    assert!(!w.roots_use(sid + 1, rev, 274));
    assert!(!w.roots_use(sid, rev ^ 1, 274));
    assert_eq!(w.encode_save(), before);
    let prior = (
        w.x,
        w.y,
        w.clock_ticks,
        w.terrain_epoch,
        w.inventory,
        w.roots_frame(106),
    );
    assert!(w.roots_use(sid, rev, 274));
    assert_eq!(
        (w.x, w.y, w.clock_ticks, w.terrain_epoch, w.inventory),
        (prior.0, prior.1, prior.2, prior.3, prior.4)
    );
    assert_eq!(w.roots_frame(106)[2..], prior.5[2..]);
    let q = w.roots_frame(108);
    assert_eq!(q[4], p[4] + 1);
    assert_eq!(q[15], p[15] + 10);
    let saved = w.encode_save();
    assert_eq!(saved.len(), before.len() + if p[4] == 0 { 24 } else { 0 });
    assert!(!w.roots_command(sid, rev, 274, 0));
    assert!(!w.roots_use(sid, q[1] as u32, 274));
    assert_eq!(w.encode_save(), saved);
}

#[test]
fn visit_gather_real_treatment_and_reopen() {
    let mut w = family(11, 225);
    let old = w.encode_save();
    assert!(!old.windows(4).any(|b| b == b"BND1"));
    assert_eq!(
        VesperWorld::decode_save(&old, 3).unwrap().encode_save(),
        old
    );
    wait(&mut w, 29);
    assert_eq!(w.roots_frame(108)[7], 1);
    wait(&mut w, 1);
    visit(&mut w);
    assert_eq!(w.roots_frame(108)[7], 120);
    let first = w.encode_save();
    let mut fresh = VesperWorld::decode_save(&first, 4).unwrap();
    assert_eq!(fresh.encode_save(), first);
    assert_eq!(fresh.roots_frame(108)[4], 1);
    wait(&mut fresh, 119);
    assert_eq!(fresh.roots_frame(108)[7], 1);
    assert_eq!(fresh.roots_frame(108)[3], 0);
    wait(&mut fresh, 1);
    visit(&mut fresh);
    wait(&mut w, 120);
    visit(&mut w);
    assert_eq!(w.roots_frame(108)[2], 6);
    let bonded = w.encode_save();
    let mut reopen = VesperWorld::decode_save(&bonded, 7).unwrap();
    assert_eq!(reopen.encode_save(), bonded);
    assert_eq!(reopen.roots_frame(108)[2], 1);
    wait(&mut reopen, 90);
    assert_eq!(reopen.roots_frame(108)[10..14], [163, -14, 111, 4]);
    assert_eq!(reopen.roots_frame(108)[4], 2);
    assert_eq!(reopen.roots_frame(108)[15], 20);
    wait(&mut w, 90);
    let q = w.roots_frame(108);
    assert_eq!(
        q[2..16],
        [7, 0, 2, 2, 26, 0, 163, -15, 163, -14, 111, 4, 1, 20]
    );
    // Both the original and cold JNI routes must expose the same cut,
    // even when the reopened fawn is still a tile away from the sprig.
    for mut field in [w, reopen] {
        gather(&mut field, q);
    }
}

fn gather(w: &mut VesperWorld, q: [i32; 28]) {
    let sid = w.world_session_id;
    assert_eq!(w.sprig_at(q[10], q[11]), Some(q[12]));
    let herb = w.wild_frame();
    assert!(!w.wild_use(sid, herb[10] as u32, q[12]));
    let mut steps = 0;
    while w.x.floor() < 161. && steps < 24 {
        w.step_tick(1., false);
        steps += 1;
    }
    assert_eq!(steps, 14);
    let herb = w.wild_frame();
    println!(
        "gather steps {steps} tick {} herb {} x{} y{} stage {:?}",
        w.clock_ticks,
        herb[26],
        herb[17],
        herb[18],
        w.roots_frame(108)
    );
    assert_eq!([herb[17], herb[18], herb[26]], [q[10], q[11], q[12]]);
    assert!(w.wild_use(sid, herb[10] as u32, q[12]));
    assert!(!w.wild_use(sid, herb[10] as u32, q[12]));
    assert_eq!(w.tile(163, -14), 0);
    assert_eq!(w.inventory[1], 1);
    assert_eq!(w.wild.remedy, Some((111, w.clock_ticks + 1800)));
    assert_ne!(w.roots_frame(108)[10..12], [163, -14]);
    let bytes = w.encode_save();
    assert_eq!(
        VesperWorld::decode_save(&bytes, 9).unwrap().encode_save(),
        bytes
    );
}

#[test]
fn visit_companion_moves_and_predators_block_it() {
    for (seed, ticks, walk, first) in [(50, 348, 0, 30), (-29, 366, 28, 31)] {
        let mut w = family(seed, ticks);
        for _ in 0..walk {
            w.step_tick(-1., false);
        }
        wait(&mut w, first - walk);
        visit(&mut w);
        wait(&mut w, 120);
        let mut quiet = w.clone();
        let distance = |w: &VesperWorld| (w.roots_frame(106)[16] as f64 / 16. - w.x).abs();
        let start = distance(&w);
        visit(&mut w);
        wait(&mut w, 90);
        wait(&mut quiet, 90);
        let q = w.roots_frame(108);
        println!(
            "seed {seed} gaps {start} -> {} control {} page {:?}",
            distance(&w),
            distance(&quiet),
            q
        );
        assert!(distance(&w) < start && distance(&w) < distance(&quiet));
        assert_eq!(pose(&w), 1);
        assert_eq!(w.inventory, quiet.inventory);
        assert_eq!(w.edits, quiet.edits);
        assert_eq!(w.clock_ticks, quiet.clock_ticks);
        if seed == 50 {
            assert_eq!(q[2], 7);
            let herb = w.wild_frame();
            assert_eq!([herb[17], herb[18], herb[26]], [q[10], q[11], q[12]]);
        } else {
            wait(&mut w, 59);
            let moss = w.roots_frame(108);
            assert_eq!(moss[10..15], [-46, -6, 1, -2, 1]);
            assert!(w.fresh_cutting((moss[10], moss[11])));
            assert_eq!(w.work_mine(1, 800, moss[10], moss[11]), MINE_MINED);
            assert_eq!(w.inventory[1], 1);
            assert_ne!(w.roots_frame(108)[10..12], moss[10..12]);
        }
    }
    let mut w = family(142, 861);
    wait(&mut w, 180);
    let unsafe_now = w.roots_frame(108);
    assert_eq!(unsafe_now[2..5], [3, 0, 0]);
    assert!(w
        .herd()
        .any(|v| v.kind == 27 && v.actor.x.div_euclid(16).abs_diff(w.x.floor() as i32) <= 6));
    assert!(!w.roots_use(1, unsafe_now[1] as u32, 274));
}

#[test]
fn visit_requires_the_original_clear_ledge_and_a_safe_visitor() {
    let mut w = family(11, 225);
    wait(&mut w, 30);
    let p = w.roots_frame(108);
    assert_eq!(p[3], 274);
    let reject = |mut world: VesperWorld| {
        let bytes = world.encode_save();
        assert!(!world.roots_use(1, p[1] as u32, 274));
        assert_eq!(world.encode_save(), bytes);
    };
    let mut wall = w.clone();
    assert!(wall.change_tile(161, -15, 3));
    assert_eq!(wall.roots_frame(108)[2], 2);
    reject(wall);
    let mut moved = w.clone();
    moved.step_tick(1., false);
    reject(moved);
    let mut alarm = w.clone();
    alarm.disturb(163, -14);
    assert_eq!(alarm.roots_frame(108)[2], 3);
    reject(alarm);
    visit(&mut w);
    wait(&mut w, 120);
    visit(&mut w);
    wait(&mut w, 90);
    assert_eq!(w.roots_frame(108)[2], 7);
    let mut full = w.clone();
    full.inventory[1] = crate::vesper_world::MAX_EDITS as i32;
    assert_eq!(full.roots_frame(108)[10..15], [0; 5]);
    assert!(w.change_tile(161, -15, 3));
    assert_eq!(w.roots_frame(108)[10..15], [0; 5]);
    let young = *w.herd().find(|v| v.variant == YOUNG).unwrap();
    assert_eq!(w.companion_goal(young), None);
}

#[test]
fn visit_only_accepts_canonical_world_bound_records() {
    use crate::{hearth::Hearth, vesper_world::crc32_ieee};
    let mut w = family(11, 225);
    wait(&mut w, 30);
    let old = w.roots.hearth.encode();
    visit(&mut w);
    wait(&mut w, 120);
    visit(&mut w);
    let valid = w.encode_save();
    let hearth = w.roots.hearth.encode();
    let prefix = Family::BYTES;
    let end = Family::MAX_BYTES;
    assert_eq!(&hearth[..prefix], &old[..prefix]);
    assert_eq!(&hearth[end..], &old[prefix..]);
    let accepts = |b: &[u8]| Hearth::decode_for(b, Some(512), 64).is_ok();
    assert!(accepts(&hearth));
    for n in 1..24 {
        assert!(!accepts(&[&hearth[..prefix + n], &hearth[end..]].concat()));
    }
    assert!(!accepts(&[&hearth[..end], &hearth[prefix..]].concat()));
    let other = family(50, 348);
    let mut other_family = other.roots.hearth.encode();
    other_family.splice(prefix..prefix, hearth[prefix..end].iter().copied());
    assert!(!accepts(&other_family));
    let at = valid.windows(4).position(|b| b == b"BND1").unwrap();
    let alter = |t1: i64, t2: i64, recalculate: bool| {
        let mut bytes = valid.clone();
        bytes[at + 4..at + 12].copy_from_slice(&t1.to_be_bytes());
        bytes[at + 12..at + 20].copy_from_slice(&t2.to_be_bytes());
        if recalculate {
            let crc = crc32_ieee(&bytes[at - prefix..at + 20]);
            bytes[at + 20..at + 24].copy_from_slice(&crc.to_be_bytes());
        }
        let end = bytes.len() - 4;
        let crc = crc32_ieee(&bytes[..end]);
        bytes[end..].copy_from_slice(&crc.to_be_bytes());
        assert!(
            VesperWorld::decode_save(&bytes, 1).is_err(),
            "accepted {t1}, {t2}"
        );
    };
    alter(0, 0, true);
    alter(254, 375, true);
    alter(255, 374, true);
    alter(255, 376, true);
    alter(376, 0, true);
    alter(255, i64::MIN, true);
    alter(i64::MAX, 0, true);
    alter(256, 0, false);
}

#[test]
fn guide_cannot_lead_through_a_grazer_between_tile_centres() {
    let mut w = family(11, 225);
    wait(&mut w, 30);
    visit(&mut w);
    wait(&mut w, 120);
    visit(&mut w);
    let mut w = VesperWorld::decode_save(&w.encode_save(), 2).unwrap();
    wait(&mut w, 90);
    let before = w.roots_frame(108);
    assert_eq!(before[10..13], [163, -14, 111]);
    assert_ne!(before[8], 163, "{before:?}");
    let mut adult = *w
        .herd()
        .find(|v| v.kind == 26 && v.variant != YOUNG)
        .unwrap();
    adult.actor.y = center(-15);
    adult.actor.x = 163 * 16 + if before[8] < 163 { 0 } else { 16 };
    adult.actor.intent = neighbours::REST;
    adult.actor.goal = (adult.actor.x, adult.actor.y);
    let original = w.wild.visitor.replace(adult);
    let blocked = w.roots_frame(108);
    assert_eq!(blocked[8], before[8]);
    assert_ne!(blocked[10], 163, "{before:?}");
    w.wild.visitor = original;
    assert_eq!(w.roots_frame(108), before);
}
