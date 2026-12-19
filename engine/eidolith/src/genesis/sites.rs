//! Deterministic site reservations on generated STRATA chunks.
//! Select once from natural terrain, validate against live edits, never reroll.
use super::{
    ecology::{community, Site},
    *,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Piece {
    Pier,
    Wall,
    Arch,
    Beacon,
    Trap,
    Cache,
    Rune(u8),
    Door,
    Mast,
    Canopy,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct Landmark {
    pub kind: Site,
    pub x: i32,
    pub y: i32,
    pub habitat: Habitat,
    liquid: bool,
    pattern: [u8; 3],
    feet: [u8; 9],
}

fn solid(m: Matter) -> bool {
    !matches!(
        m,
        Matter::Water | Matter::Air | Matter::Lava | Matter::Bedrock
    )
}

impl World {
    /// The caller passes the unedited chunk from generate(key).
    pub fn landmark(self, key: Chunk, natural: &[Cell; AREA]) -> Option<Landmark> {
        let left = key.x.checked_mul(CHUNK_SIDE)?;
        let top = key.y.checked_mul(CHUNK_SIDE)?;
        if !self.contains(left, top) {
            return None;
        }
        let seed = self.roll(key.x, key.y, 801);
        let offset = (seed % 24) as i32;
        let mut pattern = [0, 1, 2];
        pattern.swap(2, ((seed >> 8) % 3) as usize);
        pattern.swap(1, ((seed >> 15) % 2) as usize);
        let at = |x: i32, y: i32| natural[(y * CHUNK_SIDE + x) as usize];
        for n in 0..24 {
            let x = 4 + (offset + n) % 24;
            if (left + x).abs() <= 13 && top <= self.sea() && top + 32 > self.sea() - 9 {
                continue;
            }
            'row: for y in 7..28 {
                let center = at(x, y);
                let medium = center.matter;
                if !matches!(medium, Matter::Water | Matter::Air) || !solid(at(x, y + 1).matter) {
                    continue;
                }
                let c = community(center.habitat)?;
                let kind = match center.habitat {
                    Habitat::AuroralSea if seed & 1 == 0 => Site::StarTemple,
                    Habitat::Dreadtide if seed & 3 == 0 => Site::Vault,
                    _ => c.site,
                };
                let mut feet = [0; 9];
                for dx in -4..=4 {
                    for dy in -6..=0 {
                        if at(x + dx, y + dy).matter != medium {
                            continue 'row;
                        }
                    }
                    for dy in 1..=4 {
                        let m = at(x + dx, y + dy).matter;
                        if solid(m) {
                            feet[(dx + 4) as usize] = dy as u8;
                            break;
                        }
                        if m != medium || dy == 4 {
                            continue 'row;
                        }
                    }
                }
                return Some(Landmark {
                    kind,
                    x: left + x,
                    y: top + y,
                    habitat: center.habitat,
                    liquid: medium == Matter::Water,
                    feet,
                    pattern,
                });
            }
        }
        None
    }
}
impl Landmark {
    /// An unavailable support, mined footing or blocked volume suppresses the
    /// reservation. Destruction and rewards remain authoritative game state.
    pub fn supported(&self, mut get: impl FnMut(i32, i32) -> Option<Matter>) -> bool {
        let medium = if self.liquid {
            Matter::Water
        } else {
            Matter::Air
        };
        for dx in -4..=4 {
            let foot = i32::from(self.feet[(dx + 4) as usize]);
            for dy in -6..foot {
                if get(self.x + dx, self.y + dy) != Some(medium) {
                    return false;
                }
            }
            if !get(self.x + dx, self.y + foot).is_some_and(solid) {
                return false;
            }
        }
        true
    }
    pub fn piece(&self, x: i32, y: i32) -> Option<Piece> {
        use Piece::*;
        let dx = x.checked_sub(self.x)?;
        let dy = y.checked_sub(self.y)?;
        if !(-4..=4).contains(&dx) || !(-6..=3).contains(&dy) {
            return None;
        }
        let a = dx.abs();
        if dy > 0 {
            return (dy < i32::from(self.feet[(dx + 4) as usize])).then_some(Pier);
        }
        if dy == 0 {
            return Some(Pier);
        }
        if self.kind == Site::Canopy {
            return if dy < -3 && a <= 6 + dy + 2 {
                Some(Canopy)
            } else if a == 0 {
                Some(Wall)
            } else {
                None
            };
        }
        if self.kind == Site::Wreck {
            return match (dx, dy) {
                (0, -6..=-1) => Some(Mast),
                (-2, -1) => Some(Cache),
                (_, -1) if a >= 3 => Some(Wall),
                (_, -2) if a == 4 => Some(Wall),
                _ => None,
            };
        }
        if dy == -1 && dx == 2 {
            return Some(Cache);
        }
        if dy == -1 && dx == -2 && matches!(self.kind, Site::Vault | Site::Fortress) {
            return Some(Trap);
        }
        if dy == -3 && matches!(dx, -2 | 0 | 2) {
            return Some(Rune(self.pattern[(dx / 2 + 1) as usize]));
        }
        if a == 0 && dy >= -2 {
            return Some(Door);
        }
        if a == 4 || dy == -4 {
            return Some(Arch);
        }
        match self.kind {
            Site::City if a == 3 || (a == 0 && dy == -5) => Some(Wall),
            Site::Fortress if dy == -5 && a % 2 == 0 => Some(Wall),
            Site::Watchtower if a <= 1 && dy == -5 => Some(Wall),
            Site::StarTemple if dy == -5 && a <= 2 => Some(Arch),
            Site::Vault if dy == -5 => Some(Wall),
            _ if a == 0 && dy == -6 => Some(Beacon),
            _ => None,
        }
    }
    pub fn lock(&self) -> Option<Lock> {
        (!matches!(self.kind, Site::Canopy | Site::Wreck)).then_some(Lock {
            sequence: self.pattern,
            progress: 0,
        })
    }
}

pub struct Lock {
    sequence: [u8; 3],
    progress: usize,
}
#[derive(Debug, Eq, PartialEq)]
pub enum Outcome {
    Reset,
    Advance,
    Unlocked,
    AlreadyOpen,
}
impl Lock {
    /// Read the arch from left to right. Never award a second unlock.
    pub fn touch(&mut self, rune: u8) -> Outcome {
        if self.progress == 3 {
            return Outcome::AlreadyOpen;
        }
        if rune != self.sequence[self.progress] {
            self.progress = 0;
            return Outcome::Reset;
        }
        self.progress += 1;
        if self.progress == 3 {
            Outcome::Unlocked
        } else {
            Outcome::Advance
        }
    }
}
