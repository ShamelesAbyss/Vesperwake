//! Read-only landform signals from the existing Continental terrain.
//!
//! These are local placement and illustration hints, not hydrology simulation.
//! They do not change generator output, collision, resources, or save metadata.

use super::{Province, TerrainProfile};

/// Broad landscape shape. Shore and shelf take precedence over dry land relief.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Landform {
    OceanShelf,
    Shoreline,
    Ridge,
    Basin,
    Slope,
    Flatland,
}

/// Immediate descending direction. Flat bottoms and tied drops have no choice.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Descent {
    West,
    East,
    Neither,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct TerrainCharacter {
    pub form: Landform,
    /// Signed mean 16-tile grade in Q8, positive when climbing east.
    pub grade_q8: i16,
    /// Height above the 64-tile linear baseline, in Q8. Negative is depression.
    pub prominence_q8: i32,
    /// Near-to-far grade disagreement, in Q8.
    pub roughness_q8: u16,
    /// Gravity-only local direction, or Neither for level/tied drops.
    pub descent: Descent,
    /// 0–4096 habitat hint combining terrain and existing climate; not water.
    pub wet_ground_affinity: u16,
}

impl TerrainProfile {
    /// Characterize the unedited terrain at a column, in fixed bounded work.
    /// At physical world boundaries, clamp samples rather than wrapping oceans.
    pub fn character(self, x: i32) -> Option<TerrainCharacter> {
        let origin = self.column(x)?;
        let min = -self.width / 2;
        let max = self.width / 2 - 1;
        let at = |dx: i32| self.column_inside((x + dx).clamp(min, max)).surface_y;
        let previous = at(-1);
        let next = at(1);
        let near_grade = (at(-8) - at(8)) * 16;
        let west_far = at(-32);
        let east_far = at(32);
        let broad_grade = (west_far - east_far) * 4;
        let prominence_q8 = (west_far + east_far - origin.surface_y * 2) * 128;
        let roughness_q8 = near_grade.abs_diff(broad_grade).min(u32::from(u16::MAX)) as u16;
        let form = match origin.province {
            Province::Ocean => Landform::OceanShelf,
            Province::Shore => Landform::Shoreline,
            _ if prominence_q8 >= 1024 => Landform::Ridge,
            _ if prominence_q8 <= -1024 => Landform::Basin,
            _ if near_grade.abs() >= 32 => Landform::Slope,
            _ => Landform::Flatland,
        };
        // A greater Y is lower elevation. Missing neighbors have the clamped
        // current height and therefore can never point beyond the map edge.
        let west = previous - origin.surface_y;
        let east = next - origin.surface_y;
        let descent = if west > east.max(0) {
            Descent::West
        } else if east > west.max(0) {
            Descent::East
        } else {
            Descent::Neither
        };
        let wet_ground_affinity = (i32::from(origin.moisture)
            - prominence_q8.clamp(-4096, 4096) / 4
            - near_grade.abs().min(256) * 2)
            .clamp(0, 4096) as u16;
        Some(TerrainCharacter {
            form,
            grade_q8: near_grade.clamp(i32::from(i16::MIN), i32::from(i16::MAX)) as i16,
            prominence_q8,
            roughness_q8,
            descent,
            wet_ground_affinity,
        })
    }
}
