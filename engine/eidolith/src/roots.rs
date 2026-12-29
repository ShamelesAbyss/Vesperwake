//! RRT1, one authoritative extension of a Continental character and its world.
//! Query pages are snapshots only. A page's input revision binds the action to
//! the session, location and offered choices. Time-dependent legality is rechecked.
use crate::{drift::Drift, grove::Grove, hearth::Hearth, vesper_world::VesperWorld};
mod chandelier;
mod chorusglass;
mod echohover;
mod ford;
mod hollow_sun;
mod horizon;
mod siltbell;
mod waybill;
mod whalefall;
pub const RRT1: i32 = 0x52525431;
#[derive(Clone, Debug, Default)]
pub struct Roots {
    pub kit: crate::kit::Kit,
    pub grove: Grove,
    pub(crate) arbor: crate::grove::arbor::Arbor,
    pub hearth: Hearth,
    pub(crate) watch: crate::hearth::wayfire::Watch,
    pub(crate) vaults: crate::hearth::vault::Survey,
    pub drift: Drift,
    pub timber: i32,
    pub leat: Option<crate::leat::Leat>,
    pub active: bool,
    pub discoveries: u32,
    pub serial: u32,
}
impl Roots {
    pub fn append(&self, out: &mut Vec<u8>, id: [u8; 16]) {
        if !self.active {
            return;
        }
        out.extend(b"RRT1");
        out.extend(id);
        out.extend(self.timber.to_be_bytes());
        out.extend(self.serial.to_be_bytes());
        for page in [
            self.grove.encode(),
            self.hearth.encode(),
            self.drift.encode(),
        ] {
            out.extend((page.len() as u32).to_be_bytes());
            out.extend(page);
        }
    }
    pub fn read(bytes: &[u8], id: [u8; 16]) -> Result<Self, &'static str> {
        Self::read_for(bytes,id,None,64)
    }
    pub(crate) fn read_for(mut bytes: &[u8], id: [u8; 16], half_width:Option<i32>,spacing:i32) -> Result<Self, &'static str> {
        if bytes.len() < 40 || &bytes[..4] != b"RRT1" || bytes[4..20] != id {
            return Err("wrong Roots world");
        }
        let timber = i32::from_be_bytes(bytes[20..24].try_into().unwrap());
        if !(0..=999).contains(&timber) {
            return Err("bad timber");
        }
        let serial = u32::from_be_bytes(bytes[24..28].try_into().unwrap());
        bytes = &bytes[28..];
        fn take<'a>(p: &mut &'a [u8], limit: usize) -> Result<&'a [u8], &'static str> {
            let n =
                u32::from_be_bytes(p.get(..4).ok_or("short page")?.try_into().unwrap()) as usize;
            if n > limit || p.len() < 4 + n {
                return Err("invalid page length");
            }
            let page = &p[4..4 + n];
            *p = &p[4 + n..];
            Ok(page)
        }
        let grove = Grove::decode(take(&mut bytes, 65536)?)?;
        let hearth = Hearth::decode_for(take(&mut bytes, 65536)?, half_width,spacing)?;
        let drift = Drift::decode(take(&mut bytes, 131072)?)?;
        if !bytes.is_empty() {
            return Err("unknown Roots extension");
        }
        Ok(Self {
            kit: Default::default(),
            leat: None,
            active: true,
            discoveries: 0,
            timber,
            serial,
            grove,
            arbor: Default::default(),
            hearth,
            watch: Default::default(),
            vaults: Default::default(),
            drift,
        })
    }
}
impl VesperWorld {
    fn atlas(&self) -> Option<(&crate::worldforge::watershed::atlas::Atlas, i32)> {
        let plan = self.world_plan()?;
        Some((plan.watershed.as_ref()?.atlas.as_deref()?, plan.y_offset))
    }

    fn current_site(&self) -> Option<usize> {
        let (atlas, offset) = self.atlas()?;
        let foot = (self.y + 0.72).round() as i32 + offset;
        let x = self.x.floor() as i32;
        atlas.places.iter().position(|&(a,b)| a.abs_diff(x) <= 4 && b.abs_diff(foot) <= 3)
    }

    pub(crate) fn discover_sites(&mut self) {
        if let Some(i) = self.current_site() {
            self.roots.discoveries |= 1 << i;
        }
    }

    fn waypoints(&self) -> [i32;28] {
        let mut page=[0;28];
        let Some((atlas,offset)) = self.atlas() else { return page };
        let mask=self.roots.discoveries;
        page[0]=0x57415931;
        page[1]=mask as i32;
        if let Some(i)=self.current_site().filter(|&i| mask & (1<<i)!=0) {
            page[2]=1+i as i32;
        }
        // An empty journal retains the legacy all-zero payload. Distinguish
        // variant zero from an older page's absent field once a site is known.
        page[21]=i32::from(mask != 0) << 29;
        for (i,&(x,y)) in atlas.places.iter().enumerate() {
            if mask & (1<<i)!=0 {
                page[3+i*2]=x;
                page[4+i*2]=y-offset;
                page[21]|=self.landmark_variant_bits(i, x);
            }
        }
        page
    }

    pub fn roots_frame(&self, page: i32) -> [i32; 28] {
        let mut p = [0; 28];
        if self.continental_key().is_none() {
            return p;
        }
        match page {
            0x3000_0000..=0x3fff_ffff => return self.kit_preview(page),
            31 => return self.oath_frame(),
            1 => self.grove_frame(&mut p),
            2 => self.drift_frame(&mut p),
            3 => self.hearth_frame(&mut p),
            4 => self.river_frame(&mut p),
            5 if self.terrain_version() >= 2 => self.kit_frame(&mut p),
            6 => self.camp_frame(&mut p),
            8 if self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER => self.loft_frame(&mut p),
            7 if self.terrain_version() >= 2 => return self.kit_index(),
            32..=47 => return self.trees_frame((page - 40) * 4),
            64..=79 => return self.strata_frame((page - 72) * 4),
            // Read-only, aligned world pages. Keep all historical RRT1 offsets intact.
            96 => return self.grove_view_key(),
            97 => return self.prepare_fringe(),
            98 => return self.waypoints(),
            119 => return self.horizon_frame(),
            120 => return self.home_profile(),
            121 => return self.mining_receipt(),
            122 => return self.gatehouse_frame(),
            123 => return self.vault_record(),
            124 => return self.waybill(),
            125 => return self.nightjar_frame(),
            126 => {
                let mut cave = self.chandelier_frame();
                self.velvetdeep_frame(&mut cave);
                self.echohover_frame(&mut cave);
                self.chorusglass_frame(&mut cave);
                self.belfry_frame(&mut cave);
                self.understory_frame(&mut cave);
                return cave;
            }
            127 => return self.ford_frame(),
            99 => return self.cord_page(),
            100 => return self.blight_page(),
            101 => return self.watch_frame(),
            102 => return self.kiln_frame(),
            103 => return self.ember_page(),
            104 => return self.vault_frame(),
            106 => return self.family_frame(),
            108 => return self.bond_frame(),
            109 => return self.flight_frame(),
            113 => return self.market_reading(),
            111 => return self.room_page(),
            110 => return self.commission_page(),
            117 | 118 => return self.platform_view(page),
            112 | 114..=116 | 192..=212 => return self.architect_page(page),
            128..=191 => return self.grove_view_page((page - 160) * 4),
            _ => return p,
        }
        p[0] = RRT1;
        p[2] = i32::from(self.roots.active);
        p[7] = self.roots.hearth.hp;
        p[8] = self.roots.timber;
        p[11] = self.roots.hearth.coins as i32;
        p[12] = (self.roots.hearth.coins >> 32) as i32;
        let mut hash = self.roots.serial.wrapping_mul(0x93731171) ^ self.terrain_epoch as u32;
        for v in [
            page,
            self.x.floor() as i32,
            (self.y + 0.72).round() as i32,
            p[7],
            p[8],
            p[3],
            p[4],
            p[5],
            p[6],
            p[15],
            p[16],
            p[17],
        ] {
            hash = hash.rotate_left(7) ^ (v as u32).wrapping_mul(0x7f4a7c15);
        }
        // Leaving the apron can change the quote before the rounded foot
        // position changes. Never silently substitute a smaller batch.
        if page == 5 && p[15] == 5 && p[25] == 0 && p[13] == 12 {
            hash ^= 0x434d_4231;
        }
        // A log pickup names the remaining pile and the seed yield at
        // the actual root. Discovery can change without a terrain edit.
        if page == 1 && p[3..7].contains(&125) {
            let lit = u32::from(self.moonfir_lit((p[15], p[16])));
            hash ^= (lit << 23) | ((p[25] as u32) << 8) | p[27] as u32;
        }
        // A recent soil reading can expire before a tap arrives, even
        // without an edit. Don't downgrade a quoted seed to moss alone.
        if page == 1 && p[10] == 1 && p[3..7].contains(&131) {
            hash ^= 0x5746_0000 | p[25] as u32;
        }
        // Leaving the ledge or losing the companion's help must not
        // silently spend the seed on a different growth window.
        if page == 1 && p[3..7].contains(&126) {
            if let Some((x, _)) = self.kinroot_ready() {
                // Same foot row, one or two tiles to either side.
                let offset = x - self.x.floor() as i32;
                hash ^= 0x4b52_0000 | (offset + 2) as u32;
            }
        }
        // Stock, remaining room, price inputs and home destination must
        // still match the presentation that the player accepted.
        if matches!(page, 3 | 6 | 8) {
            for &v in &p[9..28] {
                hash = hash.rotate_left(7) ^ (v as u32).wrapping_mul(0x7f4a7c15);
            }
        }
        p[1] = (hash & 0x7fffffff) as i32;
        p
    }
    pub fn roots_use(&mut self, sid: u64, rev: u32, v: i32) -> bool {
        self.roots_command(sid, rev, v, 0)
    }
    pub(crate) fn roots_command(&mut self, sid: u64, rev: u32, v: i32, rune: i32) -> bool {
        if sid == 0
            || sid != self.world_session_id
            || self.continental_key().is_none()
            || self.wild.hunt.is_some()
            || self.qa_force_reject_edits
            || self.bell.view.site.is_some()
            || self.roots.hearth.hp <= 0 && !matches!(v, 160 | 168)
        {
            return false;
        }
        let page = match v {
            278 => 112,
            275..=277 if rune == 0 => 110,
            274 if rune == 0 => 108,
            273 if rune == 0 => 106,
            272 if rune == 0 => 104,
            268..=271 if rune == 0 && self.watershed_rules() => 102,
            132..=135 if self.terrain_version() >= crate::worldforge::watershed::COSMO_RIVER => 8,
            120..=143 => 1,
            144..=159 => 2,
            160..=189 => 3,
            190..=209 => 4,
            210..=214 | 225..=229 => 5,
            215..=224 | 265 | 266 => 6,
            230..=257 | crate::kit::LOADOUT if self.terrain_version() >= 2 => 7,
            _ => return false,
        };
        let p = self.roots_frame(page);
        let offered = if matches!(page, 106 | 108 | 112) {
            p[3] == v
        } else if v == crate::kit::LOADOUT {
            // The full kit must match the observed index before validating fit.
            (1..=0x0fff_ffff).contains(&rune)
        } else if page == 7 {
            // An index command changes only the highlighted pattern.
            // Actual crafting still requires a fresh page 5 transaction.
            v - 229 != p[2]
        } else {
            p[3..7].contains(&v)
        };
        if p[1] as u32 != rev || !offered {
            return false;
        }
        let active = self.roots.active;
        self.roots.active = true;
        let ok = match page {
            1 => self.grove_use(v),
            2 => self.drift_use(v),
            4 => self.river_use(v),
            7 if v == crate::kit::LOADOUT => self.kit_fit(rune),
            5 | 7 => self.kit_use(v),
            6 => self.camp_use(v),
            8 => self.loft_use(&p, v),
            102 => self.kiln_use(&p, v),
            104 => self.take_vault(&p),
            106 => self.raise_young(&p),
            108 => self.quiet_visit(&p),
            110 => self.commission_use(&p, v),
            112 => self.architect_use(&p, rune),
            _ => self.hearth_use(v),
        };
        if ok {
            if matches!(page, 5 | 7) && self.roots.kit.field_weapon() != crate::combat::WeaponClass::Hammer {
                self.end_bellvault();
            }
            if matches!(page, 5 | 7) && self.roots.kit.field_weapon() != crate::combat::WeaponClass::HookWhip {
                self.end_wingover();
            }
            self.roots.serial = self.roots.serial.wrapping_add(1);
            if matches!(v, 124 | 125 | 129 | 131) {
                self.disturb(p[15], p[16])
            }
        } else {
            self.roots.active = active
        }
        ok
    }
    pub(crate) fn roots_tick(&mut self) {
        if !self.roots.active {
            return;
        }
        self.hearth_tick();
        self.grove_tick();
        self.drift_tick();
        self.river_tick();
        self.refuge_pulse();
        if self.roots.hearth.hp <= 0 {
            self.wild.hunt = None;
            self.lift_ticks = 0;
            self.winding = false;
            self.vy = 0.;
            self.jump_held = false;
            self.mining_progress = 0;
        }
    }
}
