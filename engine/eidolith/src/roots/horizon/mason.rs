// SPDX-License-Identifier: Apache-2.0
//! Test the artwork the player actually receives. No dependency on Android
//! or its sources when building the game library.
use super::{VesperWorld, REFUGES};
use crate::genesis::Size;
use crate::vesper_world::{MINE_MINED, MINE_WORKING};
use crate::worldforge::{watershed::UNIFIED, WorldKey};

const FOLIO: &str =
    include_str!("../../../../../app/src/main/java/com/shamelessabyss/vesperwake/MasonFolio.kt");
type Cell = (i32, i32, i32);

// The refuge subset of planRows in BuildPatternGallery. Fit here puts
// the last row one above the WAY1 floor, mirroring east-facing sockets.
fn drawing(slot: usize, x: i32, y: i32, hand: i32) -> Vec<Cell> {
    let plan = FOLIO
        .split_once("private val studies")
        .unwrap()
        .1
        .split("planRows(")
        .nth(slot + 1)
        .unwrap()
        .split_once(')')
        .unwrap()
        .0;
    let rows: Vec<_> = plan
        .split(',')
        .skip(1)
        .map(|s| s.trim().trim_matches('"'))
        .collect();
    let width = rows[0].len();
    assert_eq!(width % 2, 1);
    let mut cells = Vec::new();
    for (i, row) in rows.iter().rev().enumerate() {
        assert_eq!(row.len(), width);
        for (j, tile) in row.bytes().enumerate() {
            let op = match tile {
                b'.' => continue,
                b'm' => 1,
                b'e' => 2,
                b's' => 3,
                b'l' => 4,
                b'w' => 6,
                _ => panic!("unexpected refuge glyph {tile}"),
            };
            let dx = (width / 2) as i32 - j as i32;
            cells.push((x + hand * dx, y - 1 - i as i32, op));
        }
    }
    // BuildWindow.plan: panels first, then solids, bottom to top.
    cells.sort_by_key(|&(x, y, op)| (op != 6, -y, x));
    assert_eq!(cells.iter().filter(|c| c.2 == 4).count(), 1);
    assert!(cells.contains(&(x + 2 * hand, y - 4, 4)));
    cells
}

fn cell(w: &VesperWorld, x: i32, y: i32) -> i32 {
    let h = w.roots_frame(112);
    let i = x - h[10];
    let j = y - h[11];
    assert!((0..25).contains(&i) && (0..21).contains(&j));
    let row = w.roots_frame(192 + j);
    assert_eq!(row[..3], [0x41524331, h[1], j]);
    row[3 + i as usize]
}

fn pay(w: &mut VesperWorld, (x, y, op): Cell) {
    let p = w.roots_frame(112);
    let index = (y - p[11]) * 25 + x - p[10];
    let rune = (op << 10) | index;
    let sid = w.world_session_id;
    let mut expected = p;
    match op {
        1..=4 => expected[3 + op as usize] -= 1,
        6 | 9 => expected[9] -= 1,
        10 => expected[9] += 1,
        8 => expected[7] += 1, // only the lamp is reclaimed here
        _ => panic!("unexpected operation {op}"),
    }
    assert!(
        w.roots_command(sid, p[1] as u32, 278, rune),
        "ARC1 op={op} at ({x},{y})"
    );
    assert!(!w.roots_command(sid, p[1] as u32, 278, rune));
    assert_eq!(w.roots_frame(112)[4..10], expected[4..10]);
}

// As in the desk, a preview is inert. Confirm only ready cells, retaining
// matches and leaving obstructed/distant cells for a later pass.
fn preview(w: &VesperWorld, cells: &[Cell]) -> Vec<Cell> {
    let before = w.encode_save();
    let mut ready = Vec::new();
    for &(x, y, op) in cells {
        let flags = cell(w, x, y);
        let (matched, shift) = if op == 6 {
            (flags & 256 != 0, 22)
        } else {
            (flags & 255 == op, 10 + (op - 1) * 3)
        };
        if !matched && (flags >> shift) & 7 == 0 {
            ready.push((x, y, op));
        }
    }
    assert_eq!(before, w.encode_save());
    ready
}

fn confirm(w: &mut VesperWorld, page: i32, verb: i32) {
    let p = w.roots_frame(page);
    assert!(p[3..7].contains(&verb), "{verb} absent in {p:?}");
    assert!(w.roots_use(w.world_session_id, p[1] as u32, verb));
}

fn clear(w: &mut VesperWorld, x: i32, y: i32) {
    let n = w.required_mining_ticks(w.tile(x, y));
    assert!(n > 0);
    for i in 1..=n {
        w.step_tick(0., false);
        let result = w.work_mine(w.world_session_id, w.clock_ticks as u64, x, y);
        assert_eq!(
            result,
            if i == n { MINE_MINED } else { MINE_WORKING },
            "mining {x},{y}"
        );
    }
    assert_eq!(w.tile(x, y), 0);
}

fn reopen(w: &VesperWorld) -> VesperWorld {
    let bytes = w.encode_save();
    let next = VesperWorld::decode_save(&bytes, w.world_session_id + 1).unwrap();
    assert_eq!(next.encode_save(), bytes);
    assert_eq!(next.roots_frame(119), w.roots_frame(119));
    next
}

fn extend_inland(w: &mut VesperWorld, x: i32, y: i32, hand: i32, sand: bool) {
    // Ask for the two-cell Inland bay only after the first shelter is paid.
    let bay = [(x + 2 * hand, y - 1, 6), (x + 2 * hand, y - 2, 6)];
    assert_eq!(preview(w, &bay), bay);
    for c in bay {
        pay(w, c);
    }
    // Step onto the adjacent bay before mining each loose tile. The reed
    // bank already has a firm floor and needs only a single step inland.
    for i in 0..if sand { 3 } else { 1 } {
        let step = if i == 1 { -hand } else { hand };
        for _ in 0..9 {
            w.step_tick(f64::from(step), false);
        }
        if sand {
            let post = x + i * hand;
            assert_ne!(w.x.floor() as i32, post);
            clear(w, post, y);
            pay(w, (post, y, 3));
        }
    }
    assert_eq!(w.x.floor() as i32, x + hand);
    assert_eq!(w.tile(x - hand, y), 0, "no fill on the water side");
}

fn build(seed: i64, slot: usize) {
    // Independent site fixtures supply initial inventory and stand the
    // builder at the real Atlas record. Every edit and jump is player input.
    let key = WorldKey {
        seed,
        size: Size::Tiny,
        id: [83; 16],
    };
    let mut w = VesperWorld::begin_continental_versioned(key, UNIFIED, 1).unwrap();
    let (atlas, offset) = w.atlas().unwrap();
    let (x, height) = atlas.places[slot];
    let y = height - offset;
    w.x = f64::from(x) + 0.5;
    w.y = f64::from(y) - 0.721;
    w.inventory[1..5].copy_from_slice(&[20, 20, 40, 1]);
    w.roots.timber = 40;
    w.step_tick(0., false);
    let bit = 1 << slot;
    let h = w.roots_frame(119);
    assert_ne!(h[23] & h[24] & bit, 0);
    assert_eq!(h[2] & bit, 0);
    let hand = if h[22] & bit != 0 { 1 } else { -1 };
    let cells = drawing(slot, x, y, hand);
    let side_post = slot == 8 && cells.contains(&(x + 3, y - 1, 6));
    if side_post {
        // The highland ramp overlaps one decorative side panel. No plan
        // preview can mine it. The player chooses to clear that one tile.
        let post = (x + 3, y - 1, 6);
        assert!(!preview(&w, &cells).contains(&post));
        clear(&mut w, x + 3, y - 1);
        assert!(preview(&w, &cells).contains(&post));
    }
    let shore = matches!(slot, 3 | 4);
    if shore {
        // The lamp may be aligned here. This is not a safe home yet.
        assert_eq!(w.tile(x - hand, y), 0);
    }
    for dx in -1..=1 {
        if !shore {
            assert!(matches!(w.tile(x + dx, y), 1..=3));
        }
        for dy in 1..=2 {
            assert_eq!(w.tile(x + dx, y - dy), 0);
        }
    }
    let tall = matches!(slot, 4 | 8);
    if tall {
        assert!(preview(&w, &cells).len() < cells.len());
        // A temporary one-way board gives the high roof a safe first pass.
        let alignment = w.roots_frame(112)[14 + slot];
        assert_ne!(alignment, 0);
        pay(&mut w, (x, y - 2, 9));
        assert_eq!(w.roots_frame(112)[14 + slot], alignment);
        assert!(preview(&w, &[(x, y - 2, 6)]).is_empty());
        for j in 0..36 {
            w.step_tick(0., j == 0);
        }
        assert!(w.is_grounded());
        assert_eq!(w.roots_frame(6)[16], y - 2);
        assert_eq!(w.roots_frame(112)[14 + slot], alignment);
        let pass = preview(&w, &cells);
        assert!(!pass.is_empty());
        for c in pass {
            pay(&mut w, c);
        }
        pay(&mut w, (x, y - 2, 10));
        for _ in 0..32 {
            w.step_tick(0., false);
        }
    }
    assert!(w.is_grounded());
    assert_eq!(w.roots_frame(6)[16], y);
    let pass = preview(&w, &cells);
    assert!(!pass.is_empty());
    for c in pass {
        pay(&mut w, c);
    }
    assert!(preview(&w, &cells).is_empty());
    assert_eq!(w.inventory[4], 0);
    assert_eq!(
        w.roots.timber,
        40 - cells.iter().filter(|c| c.2 == 6).count() as i32
    );
    assert_eq!(
        w.edits.len(),
        cells.iter().filter(|c| c.2 != 6).count() + usize::from(side_post)
    );
    assert_eq!(w.roots_frame(119)[2] & bit, bit);
    assert_eq!(w.roots_frame(119)[27] & bit, 0);
    let mut back = reopen(&w);
    for (x, y, op) in cells {
        let flags = cell(&back, x, y);
        if op == 6 {
            assert_ne!(flags & 256, 0);
        } else {
            assert_eq!(flags & (512 | 255), 512 | op);
        }
    }
    if shore {
        let camp = back.roots_frame(6);
        assert_eq!(camp[27], 0);
        assert!(!camp[3..7].contains(&218));
        extend_inland(&mut back, x, y, hand, slot == 4);
    }
    assert_eq!(back.roots_frame(6)[27], 1);
    assert_eq!(back.roots_frame(120), [0; 28]);
    confirm(&mut back, 6, 218);
    let bare = back.roots_frame(120);
    assert_eq!(bare[0], 0x484f4d31);
    assert_eq!(bare[4], 0);
    assert!(bare[10..13].iter().all(|v| v & 15 >= 3));
    let wood = back.roots.timber;
    confirm(&mut back, 8, 134);
    assert_eq!(back.roots.timber, wood - 6);
    let mut home = reopen(&back);
    assert_eq!(home.home(), (if shore { x + hand } else { x }, y));
    assert_eq!(home.roots_frame(8)[9], 6);
    let lit = home.roots_frame(120);
    assert_eq!(&bare[18..], &[0; 10]);
    let mut stocked = bare;
    stocked[4] = 6;
    // The paid highland refuge on Tiny 12 has a clear path to inland
    // water two tiles west. Only that stocked house gains a net-mender.
    if (seed, slot) == (12, 8) {
        stocked[18..21].copy_from_slice(&[0x4241_4e31, -2, 0]);
        let mut fishing = home.clone();
        for _ in 0..18 {
            fishing.step_tick(-1., false);
        }
        assert_eq!(fishing.x.floor() as i32, x - 2);
        let stock = fishing.inventory;
        confirm(&mut fishing, 3, 169);
        for _ in 0..18 {
            fishing.step_tick(1., false);
        }
        assert_eq!(fishing.x.floor() as i32, x);
        let mut minding = stocked;
        minding[20] = 1;
        assert_eq!(fishing.roots_frame(120), minding);
        confirm(&mut fishing, 8, 135);
        assert_eq!(fishing.roots_frame(120), bare);
        fishing.step_tick(0., false);
        confirm(&mut fishing, 8, 134);
        assert_eq!(fishing.roots_frame(120), stocked);
        assert_eq!(fishing.inventory, stock);
        assert_eq!(fishing.roots.timber, home.roots.timber);
    }
    assert_eq!(lit, stocked);
    if slot == 0 && seed == 12 && std::env::var_os("VESPERWAKE_PROFILE_HOME").is_some() {
        measure_projection(&home, lit);
    }
    let lamp = (11 + x + hand * 2 - home.home().0) as usize;
    assert_eq!(lit[lamp] >> 4, 4);
    assert_eq!(home.roots_frame(8)[13], 1);
    assert_eq!(home.roots_frame(119)[27] & bit, bit);
    assert_eq!(home.roots_frame(119)[2] & bit, bit);
    pay(&mut home, (x + hand * 2, y - 4, 8));
    assert_eq!(home.inventory[4], 1);
    assert_eq!(home.roots_frame(120)[lamp] >> 4, 0);
    // Opt in with VESPERWAKE_HOM1_PROOF=1 and --nocapture. Use the
    // same 28-word page the live Kotlin decoder receives.
    {
        let trace = std::env::var_os("VESPERWAKE_HOM1_PROOF").as_deref() == Some("1".as_ref());
        let emit = |stage: &str, page: [i32; 28]| {
            if trace {
                println!("HOM1 {seed} {slot} {stage} {page:?}");
            }
        };
        emit("registered", bare);
        emit("stocked", lit);
        emit("unlit", home.roots_frame(120));
        if slot == 0 {
            let mut lodge = reopen(&home);
            let post = x - 3 * hand;
            let stone = lodge.inventory[3];
            for rise in 3..=5 {
                pay(&mut lodge, (post, y - rise, 3));
            }
            assert_eq!(lodge.inventory[3], stone - 3);
            let tower = reopen(&lodge).roots_frame(120);
            assert_eq!(tower[(11 - 3 * hand) as usize] & 15, 5);
            emit("tower", tower);
            for rise in (3..=5).rev() {
                clear(&mut lodge, post, y - rise);
            }
            assert_eq!(lodge.roots_frame(120), home.roots_frame(120));
            emit("restored", lodge.roots_frame(120));
            clear(&mut lodge, x, y - 3);
            assert_eq!(lodge.roots_frame(120), [0; 28]);
            emit("breached", lodge.roots_frame(120));
        }
    }
    let save = home.encode_save();
    let px = home.x;
    home.x = f64::from(home.home().0) + 129.5;
    assert_eq!(home.roots_frame(120), [0; 28]);
    home.x = px;
    assert_eq!(save, home.encode_save());
    assert_eq!(home.roots_frame(119)[2] & bit, 0);
    assert_eq!(home.roots_frame(119)[27] & bit, bit);
}

#[test]
fn all_four_refuges_pay_and_reopen() {
    for slot in REFUGES {
        build(12, slot);
    }
    build(50, 0); // The lodge also fits its opposite shoulder.
}

// Optional release benchmark. The underlying lodge was paid for by the test
// above. Extra rows simulate pressure on the edit index, never a gameplay save.
fn measure_projection(home: &VesperWorld, expected: [i32; 28]) {
    use crate::vesper_world::{MAX_EDITS, TILE_STONE};
    use std::{hint::black_box, time::Instant};
    let mut world = home.clone();
    for pressure in [false, true] {
        if pressure {
            for n in 0..MAX_EDITS as i32 {
                if world.edits.len() == MAX_EDITS {
                    break;
                }
                world.edits.insert(
                    (expected[1] - 64 + n % 128, expected[2] + 24 + n / 128),
                    TILE_STONE,
                );
            }
            assert_eq!(world.edits.len(), MAX_EDITS);
        }
        let mut samples = [0u128; 101];
        for ns in &mut samples {
            let start = Instant::now();
            for _ in 0..128 {
                let p = black_box(&world).roots_frame(black_box(120));
                assert_eq!(black_box(p), expected);
            }
            *ns = start.elapsed().as_nanos() / 128;
        }
        samples.sort_unstable();
        println!(
            "HOM1 edits {} ns median {} p95 {}",
            world.edits.len(),
            samples[50],
            samples[95]
        );
    }
}
