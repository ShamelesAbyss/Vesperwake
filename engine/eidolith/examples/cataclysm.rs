//! Export paired seed-8 GENESIS samples to the host art witness.
use eidolith::{
    cataclysm::{frontier::*, *},
    chunk::Chunk,
    genesis::*,
};
use std::{fs::File, io::Write};
fn main() -> std::io::Result<()> {
    let world = World {
        size: Size::Tiny,
        seed: 8,
    };
    let mut out = File::create(std::env::args().nth(1).unwrap())?;
    for kind in [Blight::Nullbloom, Blight::GildedRot] {
        let null = kind == Blight::Nullbloom;
        let mut h = History::new(Identity { world, slot_id: 7 }, Difficulty::Easy, kind);
        let top = if null { 192 } else { 128 };
        let key = Chunk { x: 0, y: top / 32 };
        let ground = |x, y| {
            Some(Ground {
                material: world.cell(x, y)?.matter,
                protected: x == 27,
                damp: true,
                ward: if x != 23 {
                    Ward::None
                } else if null {
                    Ward::Resonator
                } else {
                    Ward::Firebreak
                },
            })
        };
        let mut field = Field::empty(&h, key).unwrap();
        for y in top..top + 32 {
            if y % 4 == 2 || !null {
                let x = 8 + (y % 5);
                field.plant(x, y, ground(x, y).unwrap());
            }
        }
        for _ in 0..9 {
            field = field.advance(&h, true, ground, |_, _| None).unwrap();
        }
        for advanced in [false, true] {
            if advanced {
                for boss in Boss::ALL.iter().take(6) {
                    h.defeat(*boss).unwrap();
                }
            }
            let mut preview = field.clone();
            for _ in 0..14 {
                preview = preview.advance(&h, true, ground, |_, _| None).unwrap();
            }
            let start = if null { top + 8 } else { top + 16 };
            out.write_all(&start.to_le_bytes())?;
            out.write_all(&world.surface(0).unwrap().to_le_bytes())?;
            let mut marked = 0;
            for y in start..start + 16 {
                for x in 0..32 {
                    let g = ground(x, y).unwrap();
                    let style = preview.visual(&h, x, y, g, true);
                    assert_eq!(preview.visual(&h, x, y, g, false), 0);
                    if x >= 23 {
                        assert_eq!(style, 0);
                    }
                    if style != 0 {
                        marked += 1;
                    }
                    // Test palette only. Raw material IDs never double as atlas indices.
                    let terrain = |row| match world.cell(x, row).unwrap().matter {
                        Matter::Air => 0,
                        Matter::Soil => 2,
                        Matter::Stone => 3,
                        other => panic!("unmapped terrain {other:?}"),
                    };
                    let depth = (y - world.surface(x).unwrap()).clamp(-128, 127) as i8;
                    out.write_all(&[
                        terrain(y),
                        style,
                        depth as u8,
                        terrain(y - 1),
                        terrain(y + 1),
                    ])?;
                }
            }
            assert!(marked > 0);
            println!("{kind:?} {:?} {marked} marked tiles", h.age());
        }
    }
    Ok(())
}
