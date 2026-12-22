//! Experimental Open-Frontier horizontal mode.
//!
//! Uses a wide signed horizontal coordinate space (`[-1_000_000_000, +1_000_000_000]`)
//! with explicit finite vertical bounds (`0..height`) and origin rebasing for
//! camera-relative rendering. ZERO world-sized array/index allocations!
//!
//! **Experimental label:** Does not claim mathematical infinity; bounded by
//! signed 32-bit tile address safety and caller-side paged edit storage.

use crate::worldforge::cosmogenesis::descriptor::{lattice_noise, WorldDescriptor, DOMAIN_ROCK, DOMAIN_UPLIFT};
use crate::worldforge::cosmogenesis::materials::CosmoMatter;

pub const FRONTIER_MIN_X: i32 = -1_000_000_000;
pub const FRONTIER_MAX_X: i32 = 1_000_000_000;
pub const FRONTIER_SEAM_SPAN: i32 = 256;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct FrontierConfig {
    pub vertical_height: i32,
    pub sea_y: i32,
    pub max_cached_seams: usize,
}

impl Default for FrontierConfig {
    fn default() -> Self {
        Self {
            vertical_height: 1024,
            sea_y: 320,
            max_cached_seams: 64,
        }
    }
}

/// Camera-relative rebased coordinate avoiding floating-point precision loss at
/// extreme horizontal distances (e.g., `x = +950_000_000`).
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct FrontierAddress {
    pub origin_x: i32,
    pub local_x: i32,
    pub y: i32,
}

impl FrontierAddress {
    pub const fn rebase(world_x: i32, y: i32, origin_x: i32) -> Option<Self> {
        if world_x < FRONTIER_MIN_X || world_x > FRONTIER_MAX_X {
            return None;
        }
        match world_x.checked_sub(origin_x) {
            Some(local_x) => Some(Self { origin_x, local_x, y }),
            None => None,
        }
    }

    pub const fn to_world_x(self) -> Option<i32> {
        self.origin_x.checked_add(self.local_x)
    }
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct FrontierSample {
    pub world_x: i32,
    pub y: i32,
    pub surface_y: i32,
    pub matter: CosmoMatter,
    pub seam_id: i32,
}

/// Stateless wide-horizontal experimental generator (O(1) memory!).
pub struct OpenFrontier {
    pub fp: u64,
    pub config: FrontierConfig,
}

impl OpenFrontier {
    pub fn new(desc: WorldDescriptor, config: FrontierConfig) -> Self {
        Self {
            fp: desc.fingerprint(),
            config,
        }
    }

    pub fn contains(&self, x: i32, y: i32) -> bool {
        (FRONTIER_MIN_X..=FRONTIER_MAX_X).contains(&x) && (0..self.config.vertical_height).contains(&y)
    }

    /// Continuous elevation across the entire 2-billion-tile signed span.
    pub fn surface_y(&self, x: i32) -> i32 {
        let macro_h = lattice_noise(self.fp, DOMAIN_UPLIFT, x, 0, 512, 1, 1) - 2048;
        let mid_h = lattice_noise(self.fp, DOMAIN_UPLIFT, x, 0, 96, 1, 2) - 2048;
        let fine_h = lattice_noise(self.fp, DOMAIN_UPLIFT, x, 0, 19, 1, 3) - 2048;
        (self.config.sea_y + macro_h * 32 / 2048 + mid_h * 12 / 2048 + fine_h * 3 / 2048)
            .clamp(64, self.config.vertical_height / 2)
    }

    /// Exact point sample independent of visit order or camera origin.
    pub fn sample(&self, x: i32, y: i32) -> Option<FrontierSample> {
        if !self.contains(x, y) {
            return None;
        }
        let surf = self.surface_y(x);
        let seam_id = x.div_euclid(FRONTIER_SEAM_SPAN);
        let matter = if y >= self.config.vertical_height - 8 {
            CosmoMatter::Bedrock
        } else if y < surf {
            if y >= self.config.sea_y {
                CosmoMatter::Water
            } else {
                CosmoMatter::Air
            }
        } else if y <= surf + 2 {
            CosmoMatter::Topsoil
        } else if y <= surf + 8 {
            CosmoMatter::Loam
        } else {
            let n = lattice_noise(self.fp, DOMAIN_ROCK, x, y, 28, 22, 4);
            if n > 2900 {
                CosmoMatter::Air
            } else if n < 1200 {
                CosmoMatter::Basalt
            } else {
                CosmoMatter::Shale
            }
        };
        Some(FrontierSample {
            world_x: x,
            y,
            surface_y: surf,
            matter,
            seam_id,
        })
    }
}
