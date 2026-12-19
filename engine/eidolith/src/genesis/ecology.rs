//! Resolved simulation inputs only. Ecology returns candidates, never entities or collision.
use super::*;
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Hazard {
    Vacuum,
    Gale,
    Shock,
    Current,
    Pressure,
    Mire,
    Thorns,
    Heat,
    Frost,
    Spores,
    Fall,
    Trap,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Site {
    StarTemple,
    Canopy,
    Watchtower,
    City,
    Wreck,
    Vault,
    Fortress,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum Behavior {
    Drift,
    Flock,
    School,
    Graze,
    Dive,
    Ambush,
    Guard,
    Pursue,
}
#[derive(Clone, Copy, Debug)]
pub struct Species {
    pub name: &'static str,
    pub behavior: Behavior,
}
#[derive(Debug)]
pub struct Community {
    pub habitat: Habitat,
    pub resource: &'static str,
    pub plant: &'static str,
    pub fauna: &'static [Species],
    pub hazard: Hazard,
    pub site: Site,
    pub growth_period: u64,
}
macro_rules! community {
 ($hab:ident,$resource:literal,$plant:literal,$hazard:ident,$site:ident,$period:literal,$($name:literal:$mode:ident),+) => {
 Community{habitat:Habitat::$hab,resource:$resource,plant:$plant,
 fauna:&[$(Species{name:$name,behavior:Behavior::$mode}),+],hazard:Hazard::$hazard,site:Site::$site,growth_period:$period}
 };
}
pub static COMMUNITIES: &[Community] = &[
    community!(AstralFrontier,"star iron","nightglass lichen",Vacuum,StarTemple,71,"orbit ray":Drift,"void wyrm":Dive),
    community!(Cloudgardens,"rain amber","mist cedar",Gale,Canopy,29,"cloud manta":Drift,"needle kite":Dive),
    community!(ZephyrIsles,"sailstone","wind orchid",Gale,Watchtower,47,"relay swift":Flock,"gale wyvern":Dive),
    community!(EmpyreanCities,"sky bronze","bell ivy",Shock,City,59,"choir finch":Flock,"spire dragon":Guard),
    community!(Thunderwreath,"storm opal","fork fern",Shock,Watchtower,83,"static moth":Drift,"coil hawk":Dive),
    community!(AuroralSea,"prism pearl","sun coral",Current,Wreck,37,"lantern skate":School,"reef eel":Ambush),
    community!(Dreadtide,"black nacre","abyss kelp",Pressure,City,113,"echo whale":Drift,"trench leviathan":Ambush),
    community!(Lanternfen,"peat amber","wick reed",Mire,Canopy,19,"candle frog":Graze,"bog heron":Ambush),
    community!(VitrialSteppe,"glass grit","chime thorn",Thorns,Watchtower,73,"mirror moth":Drift,"shard jackal":Pursue),
    community!(Sunscar,"salt crystal","ember aloe",Heat,Vault,107,"dune hare":Graze,"veil asp":Ambush),
    community!(Rimepeak,"blue ice","frost willow",Frost,Watchtower,89,"snow goat":Graze,"rime lynx":Pursue),
    community!(Windgrass,"flax","sail grass",Gale,Canopy,23,"banner deer":Graze,"grass wolf":Pursue),
    community!(Cloudpine,"resin","moon fir",Thorns,Canopy,43,"tuft owl":Flock,"briar bear":Guard),
    community!(Rootlands,"heartwood","root lantern",Mire,Vault,53,"bark vole":Graze,"snare grub":Ambush),
    community!(Sporewood,"spore silk","cap fern",Spores,Canopy,17,"veil snail":Graze,"bloom crawler":Pursue),
    community!(CrystalVault,"prism ore","quartz bloom",Thorns,Vault,101,"prism bat":Flock,"geode crab":Guard),
    community!(HollowDeeps,"echo slate","pale moss",Fall,Watchtower,67,"hollow bat":Flock,"gloom spider":Ambush),
    community!(BuriedAges,"relic brass","archive mold",Trap,City,79,"script beetle":Graze,"vault sentinel":Guard),
    community!(AbyssalCrust,"basalt glass","coal root",Heat,Vault,97,"cinder mite":Graze,"slag worm":Ambush),
    community!(Infernum,"hellglass","pyre lily",Heat,Fortress,61,"ash salamander":Graze,"kiln demon":Pursue),
];
pub fn community(h: Habitat) -> Option<&'static Community> {
    COMMUNITIES.get(h as usize).filter(|c| c.habitat == h)
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Weather {
    Clear,
    Rain,
    Storm,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Intent {
    Roam,
    Follow,
    Flee,
    Hide,
    Telegraph,
    Strike,
    Return,
}
impl Species {
    /// Distances are tiles. The simulation remains responsible for attacks and cooldowns.
    pub fn intent(
        self,
        distance: u32,
        home_distance: u32,
        weather: Weather,
        alert_ticks: u32,
    ) -> Intent {
        use Behavior::*;
        use Intent::*;
        if home_distance > 24 {
            return Return;
        }
        match self.behavior {
            Graze | Flock | Drift | School if distance < 4 => Flee,
            Flock | School => Follow,
            Drift | Graze if weather == Weather::Storm => Hide,
            Drift | Graze => Roam,
            mode => {
                let (radius, delay) = match mode {
                    Dive => (14, 18),
                    Ambush => (3, 9),
                    Guard => (6, 24),
                    _ => (10, 12),
                };
                if distance > radius {
                    if mode == Ambush {
                        Hide
                    } else {
                        Roam
                    }
                } else if alert_ticks < delay {
                    Telegraph
                } else {
                    Strike
                }
            }
        }
    }
}

#[derive(Debug, Default)]
pub struct Patch {
    pub spawn: Option<Species>,
    pub plant: Option<(&'static str, u8)>,
    pub resource: Option<&'static str>,
    pub danger: Option<Hazard>,
}
pub struct Observation {
    pub x: i32,
    pub y: i32,
    pub current: Cell,
    pub below: Option<Cell>,
    pub weather: Weather,
    pub tick: u64,
    /// Continuous age of the current support, reset by edits.
    pub stable_ticks: u64,
}
impl World {
    pub fn patch(self, o: Observation) -> Option<Patch> {
        use Matter::*;
        if !self.contains(o.x, o.y) {
            return None;
        }
        let c = community(o.current.habitat)?;
        let mut p = Patch::default();
        let wet = o.current.matter == Water;
        if o.current.matter == Lava {
            p.danger = Some(Hazard::Heat);
            return Some(p);
        }
        if !wet && o.current.matter != Air {
            return Some(p);
        }
        let aquatic = matches!(c.habitat, Habitat::AuroralSea | Habitat::Dreadtide);
        if wet != aquatic {
            return Some(p);
        }
        let supported = o
            .below
            .is_some_and(|b| !matches!(b.matter, Air | Water | Lava | Bedrock));
        let exposed = matches!(
            o.current.layer,
            Layer::Surface | Layer::EmpyreanReach | Layer::AstralFrontier
        );
        let weather = if exposed { o.weather } else { Weather::Clear };
        let storm = weather == Weather::Storm;
        let site = self.roll(o.x, o.y, 48);
        if supported && site % 5 == 0 {
            let period = if weather == Weather::Rain && !wet {
                c.growth_period / 2
            } else {
                c.growth_period
            };
            let stage = (o.stable_ticks.min(o.tick) / period).min(3) as u8;
            if stage > 0 {
                p.plant = Some((c.plant, stage));
            }
        }
        if supported && self.roll(o.x, o.y, 49) % 19 == 0 {
            p.resource = Some(c.resource);
        }
        if (wet && (storm || o.y > self.sea() + 24))
            || (storm && exposed)
            || (supported && site % 29 == 0)
            || o.current.layer == Layer::AstralFrontier
        {
            p.danger = Some(c.hazard);
        }
        let epoch = o.tick / 240;
        let roll = self.roll(o.x, o.y, 50u64.wrapping_add(epoch));
        if roll % 97 == 0 && !(o.x.abs() < 9 && (o.y - self.sea()).abs() < 12) {
            let species = c.fauna[((roll >> 32) as usize) % c.fauna.len()];
            let grounded = matches!(
                species.behavior,
                Behavior::Graze | Behavior::Guard | Behavior::Pursue | Behavior::Ambush
            );
            if wet || supported || !grounded {
                p.spawn = Some(species);
            }
        }
        Some(p)
    }
}

/// One simulation step. No wall clock or renderer coupling.
#[derive(Debug, Clone, Copy)]
pub struct Dive {
    pub breath: u16,
    pub capacity: u16,
}
#[derive(Debug, Eq, PartialEq)]
pub struct Swim {
    pub vertical: i8,
    pub current: i8,
    pub drowning: bool,
    pub pressure: bool,
}
impl Dive {
    pub fn step(&mut self, cell: Cell, depth: u32, vertical: i8, weather: Weather) -> Option<Swim> {
        if cell.matter != Matter::Water {
            if cell.matter == Matter::Air {
                self.breath = self.breath.saturating_add(4).min(self.capacity);
            }
            return None;
        }
        let pressure = cell.habitat == Habitat::Dreadtide && depth >= 24;
        self.breath = self
            .breath
            .min(self.capacity)
            .saturating_sub(if pressure { 2 } else { 1 });
        Some(Swim {
            vertical: vertical.clamp(-1, 1),
            current: if weather != Weather::Storm {
                0
            } else if cell.habitat == Habitat::Dreadtide {
                -1
            } else {
                1
            },
            drowning: self.breath == 0,
            pressure,
        })
    }
}
