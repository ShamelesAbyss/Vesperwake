// SPDX-License-Identifier: Apache-2.0
//! Public C4 command walks. No direct stock, position or save writes.
use eidolith::{
    genesis::{Matter, Size},
    vesper_world::{VesperWorld, PLACE_READY},
    worldforge::WorldKey,
};

fn wait(w: &mut VesperWorld, t: i32) {
    for _ in 0..t {
        w.step_tick(0., false)
    }
}

fn reopen(w: &mut VesperWorld) {
    let bytes = w.encode_save();
    let r = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(r.encode_save(), bytes);
    *w = r;
}

fn dig(w: &mut VesperWorld, x: i32, y: i32) -> bool {
    if !(1..=4).contains(&w.tile(x, y)) {
        return false;
    }
    for _ in 0..32 {
        let r = w.work_mine(w.world_session_id, w.clock_ticks as u64 + 10000, x, y);
        wait(w, 1);
        if w.tile(x, y) == 0 {
            return true;
        }
        if r < 0 {
            return false;
        }
    }
    false
}

fn press(w: &mut VesperWorld, action: i32) {
    for _ in 0..=240 {
        let a = w.field_frame();
        if a[0] == action {
            let rev = a[1] as u32;
            let sid = w.world_session_id;
            assert!(!w.trail_use(sid + 1, rev, action));
            assert!(!w.trail_use(sid, rev ^ 1, action));
            assert!(w.trail_use(sid, rev, action));
            assert!(!w.trail_use(sid, rev, action));
            return;
        }
        wait(w, 1);
    }
    panic!("no offer {action} at {:?}", w.field_frame());
}

fn airborne_tap(w: &VesperWorld) {
    // The Trail button submits the packet captured at pointer down.
    let down = w.field_frame();
    let (sid, rev) = (w.world_session_id, down[1] as u32);
    assert_eq!((down[0], down[7], down[13]), (64, 1, 1));
    assert!(!w.is_grounded());
    for delay in [3, 6, 10, 15] {
        let mut tap = w.clone();
        wait(&mut tap, delay);
        let up = tap.field_frame();
        assert_eq!((up[0], up[3], up[4]), (64, down[3], down[4]));
        assert_ne!(up[9], down[9]);
        assert!(!tap.trail_use(sid + 1, rev, 64));
        assert!(!tap.trail_use(sid, rev ^ 1, 64));
        assert!(!tap.trail_use(sid, rev, 63));
        assert!(tap.trail_use(sid, rev, 64), "tap after {delay} ticks");
        assert!(!tap.trail_use(sid, rev, 64));
        assert_eq!(tap.inventory, w.inventory);
        // The accepted gust lasts for the live quote, not the earlier one.
        wait(&mut tap, up[23] - 1);
        assert_eq!(tap.field_frame()[0], 69);
        wait(&mut tap, 1);
        assert_ne!(tap.field_frame()[0], 69);
    }
    let mut late = w.clone();
    wait(&mut late, 16);
    assert_eq!(late.field_frame()[0], 64);
    assert!(!late.trail_use(sid, rev, 64));
    press(&mut late, 64);

    let mut drift = w.clone();
    for _ in 0..4 {
        drift.step_tick(1., false);
    }
    assert_ne!(drift.field_frame()[0], 64);
    assert!(!drift.trail_use(sid, rev, 64));

    let mut edited = w.clone();
    let (x, y) = (down[3] + 2, down[4] + down[9]);
    assert_eq!(
        edited.place(sid, w.clock_ticks as u64 + 10000, x, y, down[11] as u8),
        PLACE_READY
    );
    wait(&mut edited, 6);
    assert_eq!(edited.field_frame()[0], 64);
    assert!(!edited.trail_use(sid, rev, 64));
}

fn approach(seed: i64, ridge: i32) -> VesperWorld {
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [9; 16],
    };
    let mut w = VesperWorld::begin_continental_versioned(key, 4, 1).unwrap();
    wait(&mut w, 30);
    let spawn = w.x.floor() as i32;
    let side = (ridge - spawn).signum();
    assert_eq!(w.inventory, [0; 6]);
    for i in 1..=2 {
        let x = spawn - side * i;
        let y = w.surface(x);
        assert!(dig(&mut w, x, y));
    }
    assert_eq!(w.inventory.iter().sum::<i32>(), 2);
    let mut stalled = 0;
    for _ in 0..=1600 {
        let dx = ridge as f64 + 0.5 - w.x;
        if dx.abs() < 0.03 && w.is_grounded() {
            return w;
        }
        let old = w.x;
        w.step_tick((dx / 0.11).clamp(-1., 1.), stalled > 2 && w.is_grounded());
        stalled = if old == w.x { stalled + 1 } else { 0 };
    }
    panic!("ridge {ridge} unreachable on {seed}");
}

#[test]
fn two_paid_bells_and_a_steered_landing_survive_reload() {
    for (seed, ridge, x, y, region) in [
        (142, -195, -192, -47, 19),
        (364, -216, -219, -47, 17),
        (716, -289, -291, -40, 16),
        // Holdout. An 87-row climb needs a second gust in open air.
        (466, -179, -185, -90, 16),
    ] {
        let mut w = approach(seed, ridge);
        let low = w.field_frame();
        assert_eq!(
            (low[2], low[3], low[20], low[21], low[22]),
            (1, ridge, 0x534b02, x, y)
        );
        assert_eq!(low[7], 0);
        press(&mut w, 63);
        assert_eq!(w.inventory.iter().sum::<i32>(), 1);
        reopen(&mut w);
        assert_eq!(w.field_frame()[7], 1);
        // Remove the real brace in a branch. A previous gesture must fail.
        let mut loose = w.clone();
        let old = loose.field_frame()[1] as u32;
        assert!(dig(&mut loose, ridge - 1, low[5]));
        assert_eq!(loose.inventory.iter().sum::<i32>(), 2);
        assert!(!loose.trail_use(loose.world_session_id, old, 64));
        assert_eq!(loose.field_frame()[7], 0);
        press(&mut w, 64);
        let mut crossing = false;
        let mut extra = 0;
        for _ in 0..550 {
            let a = w.field_frame();
            if a[20] == 0x534b03 && a[9] <= -3 {
                crossing = true;
            }
            if crossing
                && a[0] == 63
                && a[3] == x
                && w.is_grounded()
                && (x as f64 + 0.5 - w.x).abs() < 0.03
            {
                break;
            }
            if !crossing && a[0] == 64 {
                assert!(!w.is_grounded());
                airborne_tap(&w);
                press(&mut w, 64);
                extra += 1;
            }
            let axis = if crossing {
                ((x as f64 + 0.5 - w.x) / 0.11).clamp(-1., 1.)
            } else {
                0.
            };
            w.step_tick(axis, false);
        }
        assert_eq!(extra, i32::from(seed == 466));
        let upper = w.field_frame();
        assert_eq!(
            (upper[0], upper[3], upper[4], upper[9], upper[10]),
            (63, x, y, 0, region)
        );
        for column in x - 1..=x + 1 {
            assert_eq!(
                w.continental_cell(column, y).unwrap().matter,
                Matter::Aetherstone
            );
        }
        // Within the old 0.31 interaction allowance, 0.264 tiles off
        // center puts the player's shoulder in the unfilled west socket.
        let mut edge = w.clone();
        for axis in [-1., -1., -0.4] {
            edge.step_tick(axis, false);
        }
        let at = edge.x - f64::from(x);
        assert!((0.19..0.28).contains(&at), "unexpected offset {at}");
        let stock = edge.inventory;
        let receipt = edge.field_frame();
        assert_eq!((receipt[0], receipt[7]), (60, 0));
        assert!(!edge.trail_use(edge.world_session_id, upper[1] as u32, 63));
        assert!(!edge.trail_use(edge.world_session_id, receipt[1] as u32, 63));
        assert_eq!(edge.inventory, stock);
        assert!(!edge.blocked(edge.x, edge.y));
        reopen(&mut edge);
        edge.step_tick(1., false);
        press(&mut edge, 63);
        reopen(&mut edge);
        assert_eq!(edge.inventory, [0; 6]);
        assert_eq!(edge.field_frame()[7], 1);
        press(&mut w, 63);
        assert_eq!(w.inventory.iter().sum::<i32>(), 0);
        reopen(&mut w);
        let ready = w.field_frame();
        assert_eq!((ready[0], ready[7], ready[20]), (64, 1, 0x534b03));
        let mut broken = w.clone();
        assert!(dig(&mut broken, x + 1, y));
        reopen(&mut broken);
        assert_eq!(broken.field_frame()[13], 0);
        assert!(!broken.trail_use(broken.world_session_id, broken.field_frame()[1] as u32, 64));
        let mut jump = w.clone();
        jump.step_tick(0., true);
        wait(&mut jump, 16);
        press(&mut w, 64);
        let mut peak = w.y;
        for _ in 0..244 {
            w.step_tick(0., false);
            peak = peak.min(w.y);
        }
        assert!(jump.y - peak > 10.);
        assert_eq!(w.inventory, [0; 6]);
        println!("seed {seed} belfry {ridge} to ({x},{y}) extra={extra} high={peak}");
    }
}
