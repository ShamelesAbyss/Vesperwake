use eidolith::{genesis::Size, vesper_world::*, worldforge::WorldKey};
fn begin(seed: i64, size: Size) -> VesperWorld {
    VesperWorld::begin_continental(
        WorldKey {
            seed,
            size,
            id: [3; 16],
        },
        7,
    )
    .unwrap()
}
fn reopen(w: &VesperWorld) -> VesperWorld {
    let b = w.encode_save();
    let n = VesperWorld::decode_save(&b, 9).unwrap();
    assert_eq!(n.encode_save(), b);
    assert_eq!(n.ruins(), w.ruins());
    n
}
fn walk(w: &mut VesperWorld, x: i32) {
    for tick in 0..9000 {
        let dx = x as f64 + 0.5 - w.x;
        if dx.abs() < 0.08 && w.is_grounded() {
            return;
        }
        let next = (w.x + dx.signum() * 0.44).floor() as i32;
        let jump =
            w.is_grounded() && w.surface(next) < (w.y + 0.72).round() as i32 && tick % 2 == 0;
        w.step_tick((dx / 0.11).clamp(-1., 1.), jump);
    }
    panic!("seed {} stuck at {} toward {}", w.seed, w.x, x)
}
fn press(w: &mut VesperWorld, verb: i32) {
    let f = w.field_frame();
    assert_eq!(f[0], verb, "{f:?}");
    let r = f[1] as u32;
    let sid = w.world_session_id;
    assert!(!w.trail_use(sid + 1, r, verb));
    assert!(!w.trail_use(sid, r ^ 1, verb));
    assert!(w.trail_use(sid, r, verb));
    assert!(!w.trail_use(sid, r, verb));
}
fn wait(w: &mut VesperWorld, v: i32) {
    for _ in 0..300 {
        if w.field_frame()[0] == v {
            return;
        }
        w.step_tick(0., false)
    }
    panic!("waiting for {v}: {:?}", w.field_frame())
}
#[test]
fn sample() {
    let mut rows = String::from("seed,size,spawn,ridge,drop,cave,roof,floor,coast,water_depth\n");
    let mut count = [0; 3];
    for size in Size::ALL {
        for seed in (-32..32).chain([i64::MAX, i64::MIN, 73013, 48827]) {
            let w = begin(seed, size);
            let sites = w.ruins().unwrap().0;
            for (i, s) in sites.iter().enumerate() {
                if s.is_some() {
                    count[i] += 1
                }
            }
            let [r, c, t] = sites;
            let v = |p: Option<i32>| p.map(|x| x.to_string()).unwrap_or_default();
            rows.push_str(&format!(
                "{seed},{size:?},{},{},{},{},{},{},{},{}\n",
                w.x.floor(),
                v(r.map(|a| a.x)),
                v(r.map(|a| a.detail)),
                v(c.map(|a| a.x)),
                v(c.map(|a| a.detail)),
                v(c.map(|a| a.seat - a.y)),
                v(t.map(|a| a.x)),
                v(t.map(|a| a.y - a.detail))
            ));
            assert_eq!(reopen(&w).ruins(), w.ruins());
        }
    }
    println!("sites {count:?}");
    assert!(count.iter().all(|&n| n > 25));
    if let Ok(p) = std::env::var("TRAIL_ROWS") {
        std::fs::write(p, rows).unwrap()
    }
}
#[test]
fn journeys() {
    for (seed, kind) in [(8, 1), (0, 2), (1, 3), (73013, 1)] {
        let mut w = begin(seed, Size::Tiny);
        let site = w.ruins().unwrap().0[kind - 1].unwrap();
        walk(&mut w, site.x);
        println!("{seed}: {site:?}, tick {}", w.clock_ticks);
        match kind {
            1 => {
                press(&mut w, 61);
                wait(&mut w, 62);
                assert!(!w.trail_use(7, w.field_frame()[1] as u32, 63));
                wait(&mut w, 63);
                press(&mut w, 63);
                w = reopen(&w);
                press(&mut w, 64);
                for _ in 0..18 {
                    w.step_tick(0., false)
                }
                assert!(w.y < (site.y - 5) as f64);
            }
            2 => {
                for _ in 0..site.detail {
                    wait(&mut w, 65);
                    press(&mut w, 65);
                }
                wait(&mut w, 66);
                press(&mut w, 66);
                w = reopen(&w);
                assert!(w.owns_mossbound_pick);
                press(&mut w, 68);
                for _ in 0..90 {
                    w.step_tick(0., false);
                    if w.y < (site.y - 1) as f64 {
                        break;
                    }
                }
                assert!(w.y < (site.y - 1) as f64);
            }
            _ => {
                press(&mut w, 70);
                wait(&mut w, 72);
                press(&mut w, 72);
                w = reopen(&w);
                assert_eq!(w.lamp_count, 1);
                assert_eq!(w.inventory[4], 2);
                assert_eq!(w.field_frame()[0], 74);
            }
        }
        let other = begin(seed, Size::Tiny);
        assert_eq!(other.inventory, [0; 6]);
        assert_ne!(other.encode_save(), w.encode_save());
        println!(
            "saved {:?} pick={} lamps={}",
            w.inventory, w.owns_mossbound_pick, w.lamp_count
        )
    }
}
