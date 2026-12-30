// SPDX-License-Identifier: Apache-2.0
use super::*;
use crate::{genesis::Size, worldforge::WorldKey};

#[test]
fn the_watch_follows_inland_water_on_both_banks() {
    let mut visits = [0; 2];
    let mut distinct = 0;
    let mut worlds = 0;
    for seed in [54, 541, 142, 29, -73, 314159].into_iter().chain(1..=24) {
        let key = WorldKey {
            id: [12; 16],
            seed,
            size: Size::Tiny,
        };
        let mut w = VesperWorld::begin_forged(key, 1, Default::default()).unwrap();
        let mut posts = std::collections::BTreeSet::new();
        for x in -500..=500 {
            let y = w.surface(x);
            if !(x - 1..=x + 1).all(|i| w.hearth_stand(i, y) && w.load_bearing(i, y)) {
                continue;
            }
            let Some((bank, float)) = w.sedge_bank((x, y)) else {
                continue;
            };
            assert!((2..=6).contains(&x.abs_diff(bank.0)));
            assert_eq!(bank.1, y);
            assert_eq!(float.0 - bank.0, (bank.0 - x).signum());
            assert!(w.open_water(float.0, float.1));
            assert!(w.sea_catch(float).is_none());
            // Placement probe only. The separate command test walks here,
            // earns timber and buys the cabin from an empty start.
            w.x = f64::from(bank.0) + 0.5;
            w.y = f64::from(bank.1) - 0.721;
            assert_eq!(w.catch_site(), Some((bank, float)), "seed {seed}");
            visits[usize::from(bank.0 > x)] += 1;
            posts.insert(bank);
        }
        worlds += usize::from(!posts.is_empty());
        distinct += posts.len();
    }
    eprintln!("potential inland posts {distinct}, worlds {worlds}/30, center counts {visits:?}");
    assert!(visits.iter().all(|&n| n > 0));
}
