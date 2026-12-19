// SPDX-License-Identifier: Apache-2.0
//! CPU-only EDL1 validation and batching probe. Run the same example on both revisions.
use eidolith::frame::{FrameBuilder, Material};
use std::{hint::black_box, time::Instant};

fn main() {
    for (width, height) in [(80u16, 48u16), (128, 128)] {
        let area = usize::from(width) * usize::from(height);
        let mut packet = b"EDL1".to_vec();
        packet.extend(width.to_le_bytes());
        packet.extend(height.to_le_bytes());
        packet.extend([0; 8]);
        for i in 0..area {
            let tile = ((i * 17 + i / 7) % 6) as u8;
            packet.extend([tile, if tile == 4 { (i % 3) as u8 } else { 0 }]);
        }
        for (name, change) in [
            ("stable", None),
            ("first", Some(0)),
            ("last", Some(area - 1)),
        ] {
            let mut builder = FrameBuilder::default();
            let mut times = Vec::new();
            for run in 0..11 {
                let start = Instant::now();
                for step in 0..500 {
                    if let Some(i) = change {
                        packet[16 + 2 * i] = (step % 2) as u8;
                        packet[17 + 2 * i] = 0;
                    }
                    let frame = builder.prepare_packet(black_box(&packet)).unwrap();
                    black_box(frame.batch(Material::Moss));
                    black_box(frame.materials());
                }
                if run >= 2 {
                    times.push(start.elapsed().as_nanos() / 500);
                }
            }
            times.sort_unstable();
            println!("{width}x{height} {name}: {} ns/packet", times[4]);
        }
    }
}
