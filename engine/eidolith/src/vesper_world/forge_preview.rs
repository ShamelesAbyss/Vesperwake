//! Detached low-resolution survey of a real Unified world. No discovery
//! commands or coordinates of hidden features cross this interface.
use super::VesperWorld;
use crate::genesis::{Layer, Matter};

pub const COLUMNS: usize = 160;
pub const WORDS: usize = 4 + 8 * COLUMNS;

impl VesperWorld {
    pub fn forge_preview(&self) -> Option<[i32; WORDS]> {
        let plan = self.world_plan()?;
        let land = plan.watershed.as_ref()?;
        let (width, height) = self.continental_key()?.size.dimensions();
        let mut out = [0; WORDS];
        out[..4].copy_from_slice(&[0x56574631, width, height, land.column(0)?.sea_y]);
        for (i, slot) in out[4..].chunks_exact_mut(8).enumerate() {
            let x = (2 * i as i32 + 1) * width / (2 * COLUMNS as i32) - width / 2;
            let column = land.column(x)?;
            let surface = self.surface(x) + plan.y_offset;
            let biome = land.cell(plan, x, surface)?.habitat as i32;
            let water = land.water_top(x)?.min(surface);
            let trees = (x - 2..=x + 2).filter(|&tx| self.forge_tree(tx)).count() as i32;
            let sky = (0..64)
                .map(|j| 7 + (height / 4 - 8) * j / 64)
                // A high summit can rise into this scan. Crystal hosts and
                // resin share Aetherstone's contact material underground.
                .take_while(|&y| y < surface)
                .find(|&y| {
                    land.cell(plan, x, y).is_some_and(|c| {
                        c.matter == Matter::Aetherstone
                            && matches!(c.layer, Layer::AstralFrontier | Layer::EmpyreanReach)
                    })
                })
                .unwrap_or(-1);
            let mut caves = 0;
            for depth in 0..16 {
                let y = surface + 8 + depth * (height - surface - 16) / 15;
                if land.cell(plan, x, y)?.matter == Matter::Air {
                    caves |= 1 << depth
                }
            }
            slot.copy_from_slice(&[
                surface,
                water,
                biome,
                trees,
                sky,
                caves,
                i32::from(column.moisture),
                i32::from(column.heat),
            ]);
        }
        Some(out)
    }
}
