// SPDX-License-Identifier: Apache-2.0
//! KINETICS II solves one ephemeral line per active hook. Coordinates are
//! local to the anchor, so a Titanic edge has the same precision as spawn.
//! The existing swept actor remains the only owner of pose and collision.
use super::VesperWorld;
use crate::kinetics_v2::RopeChain2D;

const LINKS: usize = 12;
const Q: f32 = 1024.;
const CORD: i32 = 0x43524431;
const MIN: f32 = 1.55;
const WIND: f32 = 0.08;

#[derive(Debug, Clone)]
pub(super) struct Line {
    rope: RopeChain2D,
    goal: f32,
    strain: f32,
}

impl Line {
    pub(super) fn latch(dx: f64, dy: f64) -> Self {
        let mut rope = RopeChain2D::straight(1, 0., 0., -dx as f32, -dy as f32, LINKS, 16.);
        let goal = (rope.seg_len * LINKS as f32).clamp(MIN, 10.5);
        rope.seg_len = goal / LINKS as f32;
        Self {
            rope,
            goal,
            strain: 0.,
        }
    }

    pub(super) fn taut(&self, span: f64) -> bool {
        !self.rope.broken && span >= f64::from(self.rope.seg_len * LINKS as f32)
    }

    // A tap is a short ratchet, independent of the device's repeat rate.
    pub(super) fn wind(&mut self) {
        self.goal = (self.goal - 0.85).max(MIN);
    }

    pub(super) fn pay_out(&mut self) {
        let length = (self.rope.seg_len * LINKS as f32 + WIND).min(10.5);
        self.goal = length;
        self.rope.seg_len = length / LINKS as f32;
    }

    pub(super) fn reaction(&mut self, dx: f64, dy: f64) -> f64 {
        let rope = &mut self.rope;
        let length = (rope.seg_len * LINKS as f32 - WIND).max(self.goal);
        rope.seg_len = length / LINKS as f32;
        let (x, y) = (-dx as f32, -dy as f32);
        let tip = &mut rope.nodes[LINKS];
        // The free end samples the real character; the solver's correction
        // is an impulse, never a second position or a collision bypass.
        tip.x = x;
        tip.y = y;
        tip.prev_x = x;
        tip.prev_y = y;
        rope.step(1. / 60., 32., 8);
        let tip = rope.nodes[LINKS];
        let span = x.hypot(y);
        let inward = ((x - tip.x) * x + (y - tip.y) * y) / span.max(0.01);
        let excess = (span - length).max(0.);
        self.strain = if rope.broken {
            0.
        } else {
            inward.clamp(0., excess).min(0.25)
        };
        f64::from(self.strain)
    }
}

impl VesperWorld {
    pub(crate) fn wind_hook(&mut self, jump: bool) {
        if !jump || self.jump_held || self.grounded_last_tick || self.wild.action.anchor.is_none() {
            return;
        }
        if let Some(line) = self.wild.action.line.as_mut() {
            line.wind();
        }
    }

    // CRD1 fills a previously unassigned read-only RRT1 page. Publish
    // relative offsets of interior nodes only; the two endpoint poses are
    // already present in the same Field. No new ABI, draw state or save.
    pub(crate) fn cord_page(&self) -> [i32; 28] {
        let a = &self.wild.action;
        let (Some((x, y)), Some(line)) = (a.anchor, a.line.as_ref()) else {
            return [0; 28];
        };
        if line.rope.broken {
            return [0; 28];
        }
        let mut out = [0; 28];
        out[..6].copy_from_slice(&[
            CORD,
            x,
            y,
            (line.rope.seg_len * LINKS as f32 * Q).round() as i32,
            (line.goal * Q).round() as i32,
            (line.strain * Q).round() as i32,
        ]);
        for (dst, p) in out[6..].chunks_exact_mut(2).zip(&line.rope.nodes[1..LINKS]) {
            dst[0] = (p.x * Q).round() as i32;
            dst[1] = (p.y * Q).round() as i32;
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn a_slack_line_sags_before_loading_and_winds_at_bounded_speed() {
        let mut line = Line::latch(6., -4.);
        let start = line.rope.seg_len;
        for _ in 0..90 {
            assert_eq!(line.reaction(3., -3.), 0.);
        }
        assert!(!line.taut(4.25));
        assert!(line.taut(7.22));
        assert!(line.rope.nodes[6].y > 1.7);
        line.wind();
        line.reaction(3., -3.);
        assert!((start - line.rope.seg_len - WIND / 12.).abs() < 1e-5);
        for _ in 0..28 {
            line.wind();
        }
        for _ in 0..100 {
            line.reaction(3., -3.);
        }
        assert_eq!(line.goal, MIN);
        assert!((line.rope.seg_len * 12. - MIN).abs() < 1e-5);
        assert!(line.strain > 0. && line.strain <= 0.25);
        assert!(!line.rope.broken && line.rope.nodes.len() == 13);
    }
}
