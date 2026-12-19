//! Host diagnostic. One rect per contiguous run of equal terrain, no assets.
use eidolith::genesis::*;
use std::io::{self, Write};
fn main() -> io::Result<()> {
    let seed = std::env::args()
        .nth(1)
        .expect("signed seed")
        .parse()
        .expect("i64");
    let w = World {
        size: Size::Tiny,
        seed,
    };
    let mut out = io::BufWriter::new(io::stdout().lock());
    writeln!(
        out,
        r#"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 512" shape-rendering="crispEdges"><title>GENESIS Tiny seed {seed} terrain diagnostic</title>"#
    )?;
    let colors = [
        "101227", "317da7", "ef6336", "966249", "655375", "a2d9ec", "ef9584", "dcb87d", "779cae",
        "492339", "291831",
    ];
    for y in 0..512 {
        let mut left = 0;
        while left < 1024 {
            let c = w.cell(left - 512, y).unwrap();
            let mut end = left + 1;
            while end < 1024 && w.cell(end - 512, y).unwrap().matter == c.matter {
                end += 1;
            }
            let color = colors[c.matter as usize];
            writeln!(
                out,
                r##"<rect x="{left}" y="{y}" width="{}" height="1" fill="#{color}"/>"##,
                end - left
            )?;
            left = end;
        }
    }
    writeln!(out, "</svg>")
}
