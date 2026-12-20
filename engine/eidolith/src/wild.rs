//! WLD1 is an opt-in extension to VPC1. No changes to Classic or TRL1.
use crate::{
    cataclysm::{History, Identity},
    vesper_world::VesperWorld,
    worldforge::WorldKey,
};
#[derive(Clone, Debug, Default)]
pub struct Wild {
    pub history: Option<History>,
    pub tools: u32,
}
pub fn identity(k: WorldKey) -> Identity {
    Identity {
        slot_id: u128::from_be_bytes(k.id),
        world: crate::genesis::World {
            size: k.size,
            seed: k.seed,
        },
    }
}
impl Wild {
    pub(crate) fn append(&self, out: &mut Vec<u8>) {
        if let Some(h) = &self.history {
            out.extend(b"WLD1");
            out.extend(h.encode());
            out.extend(self.tools.to_be_bytes())
        }
    }
    pub(crate) fn read(key: WorldKey, b: &[u8]) -> Result<Self, &'static str> {
        if b.is_empty() {
            return Ok(Self::default());
        }
        if b.len() != 50 || &b[..4] != b"WLD1" {
            return Err("invalid Wild page");
        }
        let h = History::decode(identity(key), &b[4..46]).ok_or("bad Wild history")?;
        let tools = u32::from_be_bytes(b[46..].try_into().unwrap());
        if tools & !15 != 0 {
            return Err("unsupported Wild equipment");
        }
        Ok(Self {
            history: Some(h),
            tools,
            ..Self::default()
        })
    }
}
impl VesperWorld {
    pub fn wild_frame(&self) -> [i32; 28] {
        let mut p = [0; 28];
        if let Some(k) = self.continental_key() {
            p[0] = 0x574c4431;
            p[27] = k.size as i32;
        }
        p
    }
}
