// SPDX-License-Identifier: Apache-2.0
use eidolith::frame::{FrameBuilder, Material, Viewport};
use std::{env, fs::File, io::Read, path::Path};

const CELLS: usize = 96 * 64;

#[derive(Clone, Copy, Debug)]
struct Drawn {
    tick: u64,
    epoch: u64,
    viewport: Viewport,
    batches: usize,
}

struct Capture {
    witness: Drawn,
    materials: Vec<Material>,
    concealed: usize,
}

fn read(path: &Path, name: &str, maximum: usize) -> Vec<u8> {
    let mut bytes = Vec::new();
    File::open(path.join(name))
        .expect("live Canvas evidence missing")
        .take((maximum + 1) as u64)
        .read_to_end(&mut bytes)
        .expect("live Canvas evidence unreadable");
    assert!(
        !bytes.is_empty() && bytes.len() <= maximum,
        "invalid evidence length for {name}"
    );
    bytes
}

fn validate(edl: &[u8], expected: &[u8], meta: &[u8]) -> Capture {
    let raw: Vec<i64> = std::str::from_utf8(meta)
        .unwrap()
        .split_ascii_whitespace()
        .map(|token| token.parse().expect("non-numeric Canvas witness"))
        .collect();
    let [tick, epoch, left, top, cols, rows, batches] = raw.as_slice() else {
        panic!("Incomplete Canvas witness")
    };
    assert!(*tick >= 0 && *epoch >= 0 && *batches > 0);
    let viewport = Viewport {
        left: i32::try_from(*left).unwrap(),
        top: i32::try_from(*top).unwrap(),
        width: u16::try_from(*cols).unwrap(),
        height: u16::try_from(*rows).unwrap(),
    };
    assert!((1..=96).contains(&viewport.width) && (1..=64).contains(&viewport.height));
    let mut builder = FrameBuilder::default();
    let frame = builder
        .prepare_packet(edl)
        .expect("Rust rejected live Canvas EDL1");
    assert_eq!(
        frame.viewport(),
        viewport,
        "drawn geometry differs from EDL1"
    );
    assert_eq!(
        expected.len(),
        frame.materials().len(),
        "short Canvas oracle"
    );
    let mut concealed = 0;
    for (index, (&kotlin, &rust)) in expected.iter().zip(frame.materials()).enumerate() {
        assert_eq!(
            kotlin, rust as u8,
            "live Canvas/Rust material mismatch at {index}"
        );
        if edl[16 + 2 * index..18 + 2 * index] == [4, 0] {
            assert_eq!(rust, Material::Stone, "hidden Lumen leaked");
            concealed += 1;
        }
    }
    assert!(frame.materials().iter().any(|&m| m != Material::Air));
    Capture {
        witness: Drawn {
            tick: *tick as u64,
            epoch: *epoch as u64,
            viewport,
            batches: *batches as usize,
        },
        materials: frame.materials().to_vec(),
        concealed,
    }
}

fn capture(root: &Path, phase: &str) -> Capture {
    validate(
        &read(root, &format!("{phase}.edl1"), 16 + 2 * CELLS),
        &read(root, &format!("{phase}.canvas"), CELLS),
        &read(root, &format!("{phase}.txt"), 256),
    )
}

fn observed_mines(before: &Capture, after: &Capture) -> usize {
    assert!(
        after.witness.tick > before.witness.tick && after.witness.epoch > before.witness.epoch,
        "expected an advancing clock and authoritative terrain edit"
    );
    let a = before.witness.viewport;
    let b = after.witness.viewport;
    let end_x = |v: Viewport| i64::from(v.left) + i64::from(v.width);
    let end_y = |v: Viewport| i64::from(v.top) + i64::from(v.height);
    let lookup = |sample: &Capture, v: Viewport, x: i64, y: i64| {
        let row = usize::try_from(y - i64::from(v.top)).unwrap();
        let col = usize::try_from(x - i64::from(v.left)).unwrap();
        sample.materials[row * usize::from(v.width) + col]
    };
    let mut mines = 0;
    for y in i64::from(a.top.max(b.top))..end_y(a).min(end_y(b)) {
        for x in i64::from(a.left.max(b.left))..end_x(a).min(end_x(b)) {
            if lookup(before, a, x, y) != Material::Air && lookup(after, b, x, y) == Material::Air {
                mines += 1;
            }
        }
    }
    assert!(
        mines > 0,
        "no solid-to-air change at shared world coordinates"
    );
    mines
}

fn main() {
    let input = env::args_os()
        .nth(1)
        .expect("usage: viewport_live_canvas_check CAPTURE_FOLDER");
    let path = Path::new(&input);
    let before = capture(path, "before");
    let after = capture(path, "after");
    let mines = observed_mines(&before, &after);
    println!(
        "EIDOLITH_LIVE_CANVAS_RUST_PASS: {} checked cells; {} concealed Lumen (observed); {mines} visible mined cells; drawn batches {} -> {}; ticks {} -> {}",
        before.materials.len()+after.materials.len(), before.concealed+after.concealed,
        before.witness.batches, after.witness.batches, before.witness.tick, after.witness.tick,
    );
}

#[cfg(test)]
mod tests {
    use super::{observed_mines, validate};

    fn wire(left: i32, tiles: &[[u8; 2]]) -> Vec<u8> {
        let mut packet = b"EDL1".to_vec();
        packet.extend_from_slice(&(tiles.len() as u16).to_le_bytes());
        packet.extend_from_slice(&1u16.to_le_bytes());
        packet.extend_from_slice(&left.to_le_bytes());
        packet.extend_from_slice(&(-7i32).to_le_bytes());
        for tile in tiles {
            packet.extend_from_slice(tile);
        }
        packet
    }

    #[test]
    fn verifies_overlap_not_same_buffer_offset() {
        let before = validate(
            &wire(-1, &[[1, 0], [4, 0], [2, 0]]),
            &[1, 3, 2],
            b"9 2 -1 -7 3 1 1",
        );
        let after = validate(
            &wire(0, &[[0, 0], [4, 2], [5, 0]]),
            &[0, 6, 4],
            b"10 3 0 -7 3 1 1",
        );
        assert_eq!(before.concealed, 1);
        assert_eq!(observed_mines(&before, &after), 1);
    }

    #[test]
    #[should_panic(expected = "live Canvas/Rust material mismatch")]
    fn rejects_a_concealment_or_canvas_parity_error() {
        validate(&wire(0, &[[4, 0]]), &[5], b"10 3 0 -7 1 1 1");
    }

    #[test]
    #[should_panic(expected = "no solid-to-air change")]
    fn rejects_distinct_packets_without_a_shared_world_edit() {
        let old = validate(&wire(-2, &[[1, 0]]), &[1], b"9 2 -2 -7 1 1 1");
        let new = validate(&wire(-1, &[[2, 0]]), &[2], b"10 3 -1 -7 1 1 1");
        observed_mines(&old, &new);
    }
}
