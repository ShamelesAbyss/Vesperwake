// SPDX-License-Identifier: Apache-2.0
//! The Hunt owns eligibility, hit positions, the one health pool and the
//! claim. LEVIATHAN resolves the part on an already admitted hit. Nothing
//! in the rig can open a window, skip a defense or grant a second reward.
use super::Hunt;
use crate::boss_engine::{BossActionState, BossActor2D, BossPartKind};
use crate::leviathan_bridge::LeviathanCell;

impl Hunt {
    /// Keep the articulated silhouette, but its attack socket is always the
    /// WLD1 position used by aim, spell contact and the on-screen marker.
    pub(crate) fn align_parts(&self, rig: &mut BossActor2D) {
        let (mx, my, _) = self.target();
        let (x, y) = (mx as f32 / 16., my as f32 / 16.);
        for part in &mut rig.parts {
            if matches!(
                part.kind,
                BossPartKind::ArmorPlate | BossPartKind::CoreWeakPoint
            ) {
                part.world_x = x;
                part.world_y = y;
            }
        }
    }

    /// LEV1 uses 64ths of a tile. Translate only the published links so
    /// the chain solver never feeds the display offset into its next step.
    pub(crate) fn align_chain(&self, links: &mut [i32]) {
        if links.len() < 3 {
            return;
        }
        let (x, y, _) = self.target();
        let (dx, dy) = (4 * x - links[0], 4 * y - links[1]);
        for link in links.chunks_exact_mut(3) {
            link[0] += dx;
            link[1] += dy;
        }
    }

    fn mirror_health(&self, rig: &mut BossActor2D) {
        rig.hp = self.fight.health() as f32;
        if let Some(core) = rig
            .parts
            .iter_mut()
            .find(|p| p.kind == BossPartKind::CoreWeakPoint)
        {
            core.hp = rig.hp;
        }
        if self.fight.health() == 0 {
            rig.action_state = BossActionState::Defeated;
        }
    }

    pub(super) fn sync_rig<'a>(&self, cell: &'a mut LeviathanCell) -> &'a mut BossActor2D {
        let rig = cell.ensure_mut().ensure_boss_rig(
            self.boss,
            self.x as f32,
            self.y as f32,
            self.fight.max_health() as f32,
        );
        self.mirror_health(rig);
        // A fresh warning brings up a new plate. A transient cell rebuilt
        // mid-window (e.g. a world clone) inherits the same earned opening.
        if let Some(plate) = rig
            .parts
            .iter_mut()
            .find(|p| p.kind == BossPartKind::ArmorPlate)
        {
            if !self.tactics.pierced {
                plate.hp = plate.max_hp;
                plate.broken = false;
            } else if self.tactics.stagger {
                plate.hp = 0.;
                plate.broken = true;
            }
        }
        rig
    }

    pub(super) fn strike_plate(&mut self, cell: &mut LeviathanCell, damage: u32, pry: bool) {
        let limit = self.fight.health().saturating_sub(1);
        let force = damage.min(limit);
        let rig = self.sync_rig(cell);
        let plate = rig
            .parts
            .iter_mut()
            .find(|p| p.kind == BossPartKind::ArmorPlate)
            .expect("hunt rigs include one guard plate");
        // Stagger attacks catch the hinge, which takes one base interrupt
        // to break. Other attacks have to rupture the full plate in one hit.
        if pry {
            plate.hp = plate
                .hp
                .min((self.boss.profile().health / 12).min(limit) as f32);
        }
        let id = plate.id;
        // The accepted strike is net damage. Convert once at the adapter
        // boundary so an ordinary interrupt retains its established value.
        let raw = force as f32 + plate.armor_flat;
        let dealt = rig.damage_part(id, raw).round() as u32;
        self.fight.hit(dealt.min(limit));
        self.tactics.pierced = true;
        self.tactics.stagger = rig.parts.iter().any(|p| p.id == id && p.broken);
        self.mirror_health(rig);
    }

    pub(super) fn strike_part_core(&mut self, cell: &mut LeviathanCell, force: u32, hollow: bool) {
        // The Bell still requires a resonator or successive counters.
        let base = if hollow { (force + 3) / 4 } else { force };
        let rig = self.sync_rig(cell);
        let core = rig
            .parts
            .iter()
            .find(|p| p.kind == BossPartKind::CoreWeakPoint)
            .expect("hunt rigs include a core")
            .id;
        let resolved = rig.damage_part(core, base as f32).round() as u32;
        // A successful defense always earns the normal counter. Only the
        // exposed weak point raises it above that floor, including reversals.
        self.fight.hit(base.max(resolved));
        self.mirror_health(rig);
    }
}
