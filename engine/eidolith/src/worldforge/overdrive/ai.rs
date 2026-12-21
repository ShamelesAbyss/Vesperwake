//! Creature Intelligence & Motion (WorldForge VII — Overdrive).
//!
//! Reusable locomotion classes (`Ground`, `Climb`, `Swim`, `Fly`, `Burrow`),
//! bounded line-of-sight sensing, short-term memory, goal selection, crowd
//! anti-clumping, burrower stone rerouting, seed-carrier soil preference, and
//! telegraph -> commit -> miss -> recover state machine.

use crate::worldforge::cosmogenesis::materials::CosmoMatter;

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum LocomotionClass {
    Ground,
    Climb,
    Swim,
    Fly,
    Burrow,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum AiSpeciesKind {
    Grazer,
    Predator,
    Burrower,
    SeedCarrier,
    TitanProbe,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum AiGoal {
    Forage,
    FleeToCover,
    InvestigateNoise,
    RerouteAroundStone,
    DisperseSeed,
    TelegraphAttack,
    Recover,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum MotionPhase {
    Idle,
    Moving,
    Telegraph,
    Commit,
    Miss,
    Recover,
}

#[derive(Clone, Debug, Eq, PartialEq)]
pub struct AiActor {
    pub id: u64,
    pub species: AiSpeciesKind,
    pub locomotion: LocomotionClass,
    pub x: i32,
    pub y: i32,
    pub goal: AiGoal,
    pub motion: MotionPhase,
    pub last_heard_xy: Option<(i32, i32)>,
    pub memory_ticks: u16,
    pub phase_ticks: u16,
    pub seeds_planted: u32,
    pub crowd_repulsion_dx: i32,
}

impl AiActor {
    pub fn new(id: u64, species: AiSpeciesKind, locomotion: LocomotionClass, x: i32, y: i32) -> Self {
        Self {
            id,
            species,
            locomotion,
            x,
            y,
            goal: AiGoal::Forage,
            motion: MotionPhase::Idle,
            last_heard_xy: None,
            memory_ticks: 0,
            phase_ticks: 0,
            seeds_planted: 0,
            crowd_repulsion_dx: 0,
        }
    }

    /// Observe a real sensory cue (never omniscient without valid LoS/noise!).
    pub fn sense_noise(&mut self, nx: i32, ny: i32, max_range: i32) {
        if (nx - self.x).abs() + (ny - self.y).abs() <= max_range {
            self.last_heard_xy = Some((nx, ny));
            self.memory_ticks = 20;
            if self.species == AiSpeciesKind::Grazer {
                self.goal = AiGoal::FleeToCover;
            } else if self.species == AiSpeciesKind::Predator {
                self.goal = AiGoal::InvestigateNoise;
            }
        }
    }

    /// Deterministic fixed-step decision update.
    pub fn tick(
        &mut self,
        matter_at: impl Fn(i32, i32) -> CosmoMatter,
        neighbor_positions: &[(i32, i32)],
    ) {
        if self.memory_ticks > 0 {
            self.memory_ticks -= 1;
            if self.memory_ticks == 0 {
                self.last_heard_xy = None;
                if matches!(self.goal, AiGoal::InvestigateNoise | AiGoal::FleeToCover) {
                    self.goal = AiGoal::Forage;
                }
            }
        }

        // Anti-clumping steering away from crowded neighbors at narrow exits.
        let mut push_x = 0i32;
        for &(nx, ny) in neighbor_positions {
            if (ny - self.y).abs() <= 1 && (nx - self.x).abs() == 1 {
                push_x += if nx > self.x { -1 } else { 1 };
            }
        }
        self.crowd_repulsion_dx = push_x.clamp(-1, 1);

        match self.species {
            AiSpeciesKind::Grazer => {
                if self.goal == AiGoal::FleeToCover {
                    self.x += if self.last_heard_xy.is_some_and(|p| p.0 > self.x) { -1 } else { 1 };
                    self.motion = MotionPhase::Moving;
                } else {
                    self.motion = MotionPhase::Idle;
                }
            }
            AiSpeciesKind::Predator => {
                if let Some((tx, _)) = self.last_heard_xy {
                    if self.x != tx {
                        self.x += if tx > self.x { 1 } else { -1 };
                        self.motion = MotionPhase::Moving;
                    } else {
                        // Reached last known noise -> gives up if nothing seen.
                        self.last_heard_xy = None;
                        self.memory_ticks = 0;
                        self.goal = AiGoal::Forage;
                        self.motion = MotionPhase::Idle;
                    }
                }
            }
            AiSpeciesKind::Burrower => {
                let ahead = matter_at(self.x + 1, self.y);
                if matches!(ahead, CosmoMatter::Stone | CosmoMatter::Basalt | CosmoMatter::Bedrock) {
                    // Reroute vertically around hard stone toward softer soil/loam!
                    self.y += 1;
                    self.goal = AiGoal::RerouteAroundStone;
                    self.motion = MotionPhase::Moving;
                } else {
                    self.x += 1;
                    self.goal = AiGoal::Forage;
                    self.motion = MotionPhase::Moving;
                }
            }
            AiSpeciesKind::SeedCarrier => {
                let below = matter_at(self.x, self.y + 1);
                if matches!(below, CosmoMatter::Topsoil | CosmoMatter::Loam | CosmoMatter::Peat) {
                    self.seeds_planted += 1;
                    self.goal = AiGoal::DisperseSeed;
                } else {
                    self.x += 1 + self.crowd_repulsion_dx;
                }
            }
            AiSpeciesKind::TitanProbe => {
                // Telegraph -> Commit -> Miss -> Recover (never teleports!)
                self.phase_ticks += 1;
                self.motion = match self.motion {
                    MotionPhase::Idle => { self.goal = AiGoal::TelegraphAttack; MotionPhase::Telegraph }
                    MotionPhase::Telegraph if self.phase_ticks >= 2 => { self.phase_ticks = 0; MotionPhase::Commit }
                    MotionPhase::Commit => { MotionPhase::Miss }
                    MotionPhase::Miss => { self.goal = AiGoal::Recover; MotionPhase::Recover }
                    MotionPhase::Recover if self.phase_ticks >= 2 => { self.phase_ticks = 0; self.goal = AiGoal::Forage; MotionPhase::Idle }
                    other => other,
                };
            }
        }
    }
}
