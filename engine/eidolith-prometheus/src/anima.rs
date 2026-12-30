//! ANIMA — Skeletal & Motion Intelligence.
//!
//! Provides hierarchical skeletons, analytical 2-bone IK, FABRIK chains,
//! world-space foot pinning, and the flagship Prometheus creature:
//! **`Mycelith`** — an expressive subterranean bioluminescent mushroom
//! inhabitant with a 15-bone rig, 5 procedural animation clips, logical
//! sockets, and Atelier-compliant `contacts.json` locomotion output.

use crate::math::{clamp, lerp, Quat, TAU, Vec2, Vec3};
use crate::morphos::{radial_rib_mod, sd_capsule, sd_ellipsoid, sd_round_cone, sd_sphere, SdfHit, SdfScene};

#[derive(Clone, Debug)]
pub struct Bone {
    pub name: &'static str,
    pub parent: Option<usize>,
    pub rest_local_pos: Vec3,
    pub rest_local_rot: Quat,
    pub length: f32,
}

#[derive(Clone, Debug)]
pub struct Skeleton {
    pub bones: Vec<Bone>,
}

#[derive(Clone, Copy, Debug)]
pub struct WorldTransform {
    pub pos: Vec3,
    pub rot: Quat,
}

/// Analytical 2-bone IK solver (`root` -> `mid` -> `end`) returning the solved `(mid, end)` positions.
pub fn solve_two_bone_ik(
    root: Vec3,
    target: Vec3,
    pole: Vec3,
    l1: f32,
    l2: f32,
) -> (Vec3, Vec3) {
    let to_target = target - root;
    let raw_dist = to_target.length();
    let max_reach = (l1 + l2 - 0.002).max(0.01);
    let min_reach = (l1 - l2).abs() + 0.002;
    let d = clamp(raw_dist, min_reach, max_reach);
    let dir = if raw_dist > 1e-5 { to_target * (1.0 / raw_dist) } else { Vec3::new(0.0, -1.0, 0.0) };

    let cos_angle = clamp((l1 * l1 + d * d - l2 * l2) / (2.0 * l1 * d), -1.0, 1.0);
    let sin_angle = (1.0 - cos_angle * cos_angle).max(0.0).sqrt();

    let mut bend = pole - root;
    bend = bend - dir * bend.dot(dir);
    let bend_dir = if bend.length() > 1e-5 { bend.normalized() } else { Vec3::Z };

    let mid = root + dir * (cos_angle * l1) + bend_dir * (sin_angle * l1);
    let end = root + dir * d;
    (mid, end)
}

/// FABRIK iterative chain solver for tails, tendrils, spines, or tentacles.
pub fn solve_fabrik(joints: &mut [Vec3], target: Vec3, iterations: usize) {
    if joints.len() < 2 {
        return;
    }
    let root = joints[0];
    let lengths: Vec<f32> = joints.windows(2).map(|w| (w[1] - w[0]).length().max(0.001)).collect();
    for _ in 0..iterations {
        // Backward pass
        *joints.last_mut().unwrap() = target;
        for i in (0..lengths.len()).rev() {
            let dir = (joints[i] - joints[i + 1]).normalized();
            joints[i] = joints[i + 1] + dir * lengths[i];
        }
        // Forward pass
        joints[0] = root;
        for i in 0..lengths.len() {
            let dir = (joints[i + 1] - joints[i]).normalized();
            joints[i + 1] = joints[i] + dir * lengths[i];
        }
    }
}

/// Five expressive procedural animation clips for `Mycelith`.
#[derive(Clone, Copy, Debug, Eq, PartialEq, Hash)]
pub enum MycelithClip {
    Idle,
    Walk,
    Curious,
    ForageInteract,
    DefendSporeBurst,
}

impl MycelithClip {
    pub const ALL: [Self; 5] = [
        Self::Idle,
        Self::Walk,
        Self::Curious,
        Self::ForageInteract,
        Self::DefendSporeBurst,
    ];

    pub const fn name(self) -> &'static str {
        match self {
            Self::Idle => "idle",
            Self::Walk => "walk",
            Self::Curious => "curious",
            Self::ForageInteract => "forage_interact",
            Self::DefendSporeBurst => "defend_spore_burst",
        }
    }

    pub const fn frame_count(self) -> usize {
        match self {
            Self::Idle => 8,
            Self::Walk => 8,
            Self::Curious => 6,
            Self::ForageInteract => 6,
            Self::DefendSporeBurst => 6,
        }
    }

    pub const fn frame_duration_ms(self) -> u32 {
        match self {
            Self::Idle => 140,
            Self::Walk => 100,
            Self::Curious => 150,
            Self::ForageInteract => 140,
            Self::DefendSporeBurst => 110,
        }
    }
}

/// Active stance contact record in world coordinates (meters) before pixel projection.
#[derive(Clone, Copy, Debug)]
pub struct FootContact {
    pub id: &'static str,
    pub limb: &'static str,
    pub world_pos: Vec3,
}

/// Fully posed 15-bone `Mycelith` rig driving both the SDF anatomy and Atelier sockets.
#[derive(Clone, Debug)]
pub struct MycelithPose {
    pub pelvis: Vec3,
    pub spine: Vec3,
    pub neck: Vec3,
    pub cap_base: Vec3,
    pub cap_tip: Vec3,
    pub cap_tilt: Quat,
    pub cap_flare: f32,
    pub glow_intensity: f32,
    pub eye_open: f32,
    pub breathe: f32,
    pub shoulder_l: Vec3,
    pub elbow_l: Vec3,
    pub hand_l: Vec3,
    pub shoulder_r: Vec3,
    pub elbow_r: Vec3,
    pub hand_r: Vec3,
    pub hip_l: Vec3,
    pub knee_l: Vec3,
    pub foot_l: Vec3,
    pub hip_r: Vec3,
    pub knee_r: Vec3,
    pub foot_r: Vec3,
    pub tendril_l: [Vec3; 3],
    pub tendril_r: [Vec3; 3],
    /// Root travel along world +X (meters) for contact-pinned locomotion checks.
    pub root_world_x: f32,
    /// Stance contacts active on this frame.
    pub contacts: Vec<FootContact>,
    pub spore_burst_radius: f32,
}

impl MycelithPose {
    /// Return the 15 named bone joints for skeleton overlay rendering.
    pub fn bone_segments(&self) -> Vec<(Vec3, Vec3)> {
        vec![
            (self.pelvis, self.spine),
            (self.spine, self.neck),
            (self.neck, self.cap_base),
            (self.cap_base, self.cap_tip),
            (self.spine, self.shoulder_l),
            (self.shoulder_l, self.elbow_l),
            (self.elbow_l, self.hand_l),
            (self.spine, self.shoulder_r),
            (self.shoulder_r, self.elbow_r),
            (self.elbow_r, self.hand_r),
            (self.pelvis, self.hip_l),
            (self.hip_l, self.knee_l),
            (self.knee_l, self.foot_l),
            (self.pelvis, self.hip_r),
            (self.hip_r, self.knee_r),
            (self.knee_r, self.foot_r),
        ]
    }
}

/// Evaluate the deterministic 15-bone `Mycelith` pose for `(clip, frame_idx)`.
///
/// Crucially, during `MycelithClip::Walk`, the planted foot is **mathematically
/// locked in world space** across each stance half-cycle while `pelvis` travels
/// forward along `+X`, and 2-bone analytical IK solves exact knee/hip flexion so
/// world-space contact drift is `< 0.01 px`!
pub fn evaluate_mycelith_pose(clip: MycelithClip, frame_idx: usize) -> MycelithPose {
    let n = clip.frame_count();
    let fi = frame_idx % n;
    let phase = fi as f32 / n as f32;
    let ang = phase * TAU;

    // Ground plane is y = 0.0; creature faces +X (east) in local coordinates.
    let thigh_l = 0.25;
    let shin_l = 0.25;
    let stride = 0.42;

    let (
        root_x,
        pelvis_y,
        spine_lean,
        cap_pitch,
        cap_roll,
        cap_flare,
        glow,
        eye_open,
        breathe,
        hand_l_off,
        hand_r_off,
        foot_l_world,
        foot_r_world,
        contacts,
        spore_burst_radius,
    ) = match clip {
        MycelithClip::Idle => {
            let b = ang.sin();
            (
                0.0,
                0.44 + b * 0.018,
                b * 0.04,
                -b * 0.05,
                (ang * 0.5).sin() * 0.04,
                1.0 + b * 0.025,
                0.85 + b * 0.18,
                0.92 + 0.08 * (ang * 2.0).sin(),
                1.0 + b * 0.05,
                Vec3::new(0.06, -0.04 + b * 0.02, 0.30),
                Vec3::new(0.04, -0.04 - b * 0.02, -0.30),
                Vec3::new(0.04, 0.04, 0.14),
                Vec3::new(-0.04, 0.04, -0.14),
                vec![
                    FootContact { id: "idle_l_0", limb: "foot_l", world_pos: Vec3::new(0.04, 0.04, 0.14) },
                    FootContact { id: "idle_r_0", limb: "foot_r", world_pos: Vec3::new(-0.04, 0.04, -0.14) },
                ],
                0.0,
            )
        }
        MycelithClip::Walk => {
            // 8-frame walk cycle:
            // Frames 0..=3: Left foot PLANTED at x = 0.0 (world-locked!); Right foot swings -0.21 -> +0.21
            // Frames 4..=7: Right foot PLANTED at x = 0.21 (world-locked!); Left foot swings 0.0 -> +0.42
            let rx = phase * stride;
            let mut active = Vec::new();
            let (fl, fr) = if fi <= 3 {
                let s = fi as f32 / 3.0;
                let plant_l = Vec3::new(0.06, 0.04, 0.14);
                let swing_r = Vec3::new(
                    lerp(-0.14, 0.26, s),
                    0.04 + (s * std::f32::consts::PI).sin() * 0.16,
                    -0.14,
                );
                active.push(FootContact { id: "walk_l_cycle0", limb: "foot_l", world_pos: plant_l });
                (plant_l, swing_r)
            } else {
                let s = (fi - 4) as f32 / 3.0;
                let plant_r = Vec3::new(0.26, 0.04, -0.14);
                let swing_l = Vec3::new(
                    lerp(0.06, 0.46, s),
                    0.04 + (s * std::f32::consts::PI).sin() * 0.16,
                    0.14,
                );
                active.push(FootContact { id: "walk_r_cycle0", limb: "foot_r", world_pos: plant_r });
                (swing_l, plant_r)
            };
            // Double bob per stride (lowest at contact absorption, highest at passing pose)
            let bob = (phase * TAU * 2.0).cos() * 0.032;
            let swing_arm = (phase * TAU).sin() * 0.16;
            (
                rx,
                0.44 - bob,
                0.10,
                bob * 1.4,
                (phase * TAU).sin() * 0.07,
                1.0 + bob * 0.4,
                0.90 + 0.12 * (phase * TAU * 2.0).sin(),
                1.0,
                1.02,
                Vec3::new(0.04 - swing_arm, -0.02 + swing_arm.abs() * 0.3, 0.31),
                Vec3::new(0.04 + swing_arm, -0.02 + swing_arm.abs() * 0.3, -0.31),
                fl,
                fr,
                active,
                0.0,
            )
        }
        MycelithClip::Curious => {
            let s = (phase * std::f32::consts::PI).sin();
            (
                0.0,
                0.43 + s * 0.02,
                0.16 * s,
                0.18 * s,
                0.28 * s,
                1.0 + s * 0.06,
                1.0 + s * 0.35,
                1.25 * s + 0.9 * (1.0 - s),
                1.04,
                Vec3::new(0.24 * s + 0.06, 0.24 * s, 0.28),
                Vec3::new(-0.02, -0.06, -0.29),
                Vec3::new(0.05, 0.04, 0.14),
                Vec3::new(-0.05, 0.04, -0.14),
                vec![
                    FootContact { id: "curious_l_0", limb: "foot_l", world_pos: Vec3::new(0.05, 0.04, 0.14) },
                    FootContact { id: "curious_r_0", limb: "foot_r", world_pos: Vec3::new(-0.05, 0.04, -0.14) },
                ],
                0.0,
            )
        }
        MycelithClip::ForageInteract => {
            let dip = (phase * std::f32::consts::PI).sin();
            (
                0.0,
                0.44 - dip * 0.11,
                0.38 * dip,
                0.24 * dip,
                0.05 * dip,
                1.0,
                0.88 + dip * 0.25,
                0.95,
                1.0 + dip * 0.04,
                Vec3::new(0.28 * dip + 0.04, -0.18 * dip, 0.18),
                Vec3::new(0.26 * dip + 0.02, -0.18 * dip, -0.18),
                Vec3::new(0.08, 0.04, 0.16),
                Vec3::new(-0.08, 0.04, -0.16),
                vec![
                    FootContact { id: "forage_l_0", limb: "foot_l", world_pos: Vec3::new(0.08, 0.04, 0.16) },
                    FootContact { id: "forage_r_0", limb: "foot_r", world_pos: Vec3::new(-0.08, 0.04, -0.16) },
                ],
                0.0,
            )
        }
        MycelithClip::DefendSporeBurst => {
            // 0-1: anticipation crouch, 2-3: explosive cap flare & burst, 4-5: settle
            let (crouch, flare, burst) = match fi {
                0 => (0.04, 0.96, 0.0),
                1 => (0.12, 0.88, 0.0),
                2 => (-0.06, 1.32, 0.92),
                3 => (-0.04, 1.24, 1.15),
                4 => (0.02, 1.08, 0.45),
                _ => (0.0, 1.0, 0.0),
            };
            (
                0.0,
                0.44 - crouch,
                -crouch * 1.4,
                -crouch * 0.8,
                0.0,
                flare,
                0.9 + burst * 1.1,
                if burst > 0.2 { 0.45 } else { 1.05 },
                if burst > 0.2 { 1.12 } else { 0.94 },
                Vec3::new(0.02, 0.06 + burst * 0.18, 0.34 + burst * 0.08),
                Vec3::new(0.02, 0.06 + burst * 0.18, -0.34 - burst * 0.08),
                Vec3::new(0.10, 0.04, 0.18),
                Vec3::new(-0.10, 0.04, -0.18),
                vec![
                    FootContact { id: "defend_l_0", limb: "foot_l", world_pos: Vec3::new(0.10, 0.04, 0.18) },
                    FootContact { id: "defend_r_0", limb: "foot_r", world_pos: Vec3::new(-0.10, 0.04, -0.18) },
                ],
                burst,
            )
        }
    };

    // Express body relative to root_x (so camera can track smoothly or stay fixed!)
    let pelvis = Vec3::new(root_x, pelvis_y, 0.0);
    let spine = pelvis + Vec3::new(spine_lean * 0.28, 0.26, 0.0);
    let neck = spine + Vec3::new(spine_lean * 0.22, 0.22, 0.0);
    let cap_tilt = Quat::from_euler_xyz(cap_roll, 0.0, -cap_pitch - spine_lean * 0.4);
    let cap_base = neck + cap_tilt.rotate_vec(Vec3::new(0.0, 0.10, 0.0));
    let cap_tip = cap_base + cap_tilt.rotate_vec(Vec3::new(0.0, 0.42, 0.0));

    let hip_l = pelvis + Vec3::new(0.0, -0.02, 0.13);
    let hip_r = pelvis + Vec3::new(0.0, -0.02, -0.13);
    let (knee_l, foot_l) = solve_two_bone_ik(
        hip_l,
        foot_l_world,
        hip_l + Vec3::new(0.6, 0.1, 0.1),
        thigh_l,
        shin_l,
    );
    let (knee_r, foot_r) = solve_two_bone_ik(
        hip_r,
        foot_r_world,
        hip_r + Vec3::new(0.6, 0.1, -0.1),
        thigh_l,
        shin_l,
    );

    let shoulder_l = spine + Vec3::new(0.02, 0.06, 0.20);
    let shoulder_r = spine + Vec3::new(0.02, 0.06, -0.20);
    let hand_l = shoulder_l + hand_l_off;
    let hand_r = shoulder_r + hand_r_off;
    let (elbow_l, _) = solve_two_bone_ik(shoulder_l, hand_l, shoulder_l + Vec3::new(-0.3, -0.2, 0.4), 0.18, 0.18);
    let (elbow_r, _) = solve_two_bone_ik(shoulder_r, hand_r, shoulder_r + Vec3::new(-0.3, -0.2, -0.4), 0.18, 0.18);

    // Secondary spore tendrils trailing beneath the cap rim
    let t_sway = (phase * TAU).sin() * 0.06;
    let tendril_l_root = cap_base + cap_tilt.rotate_vec(Vec3::new(-0.18, -0.02, 0.28));
    let tendril_r_root = cap_base + cap_tilt.rotate_vec(Vec3::new(-0.18, -0.02, -0.28));
    let tendril_l = [
        tendril_l_root,
        tendril_l_root + Vec3::new(-0.08 + t_sway, -0.18, 0.06),
        tendril_l_root + Vec3::new(-0.12 + t_sway * 1.6, -0.34, 0.08),
    ];
    let tendril_r = [
        tendril_r_root,
        tendril_r_root + Vec3::new(-0.08 - t_sway, -0.18, -0.06),
        tendril_r_root + Vec3::new(-0.12 - t_sway * 1.6, -0.34, -0.08),
    ];

    MycelithPose {
        pelvis,
        spine,
        neck,
        cap_base,
        cap_tip,
        cap_tilt,
        cap_flare,
        glow_intensity: glow,
        eye_open,
        breathe,
        shoulder_l,
        elbow_l,
        hand_l,
        shoulder_r,
        elbow_r,
        hand_r,
        hip_l,
        knee_l,
        foot_l,
        hip_r,
        knee_r,
        foot_r,
        tendril_l,
        tendril_r,
        root_world_x: root_x,
        contacts,
        spore_burst_radius,
    }
}

/// Renderable SDF wrapper around a posed `Mycelith` (optionally shifted by `-root_world_x`
/// when baking individual centered atlas frames).
#[derive(Clone, Debug)]
pub struct MycelithSdf {
    pub pose: MycelithPose,
    pub recenter_x: bool,
    pub yaw_rad: f32,
}

impl SdfScene for MycelithSdf {
    fn eval(&self, raw_p: Vec3) -> SdfHit {
        let rot = Quat::from_axis_angle(Vec3::Y, -self.yaw_rad);
        let mut p = rot.rotate_vec(raw_p);
        if !self.recenter_x {
            // Leave in absolute world coordinates
        } else {
            p.x += self.pose.root_world_x;
        }
        let pose = &self.pose;

        // 1. Pear-shaped ringed mycelial torso
        let torso_d = sd_round_cone(
            p,
            pose.pelvis - Vec3::new(0.0, 0.04, 0.0),
            pose.neck,
            0.22 * pose.breathe,
            0.15 * pose.breathe,
        );
        let mut hit = SdfHit {
            dist: torso_d,
            mat_id: 9,
            uv: [p.x * 1.4, p.y * 1.4],
            emissive: 0.04 * pose.glow_intensity,
            tint: [0.84, 0.78, 0.72],
        };

        // Neck collar frill
        let collar_d = sd_ellipsoid(p, pose.neck + Vec3::new(0.0, 0.02, 0.0), Vec3::new(0.20, 0.06, 0.20));
        hit = hit.smooth_union(
            SdfHit {
                dist: collar_d,
                mat_id: 9,
                uv: [p.x, p.z],
                emissive: 0.14 * pose.glow_intensity,
                tint: [0.68, 0.88, 0.84],
            },
            0.03,
        );

        // 2. Domed fluted bioluminescent mushroom cap (transformed into cap local space)
        let local_cap = pose.cap_tilt.conjugate().rotate_vec(p - pose.cap_base);
        let cap_rx = 0.56 * pose.cap_flare;
        let cap_ry = 0.34 / pose.cap_flare.sqrt();
        let mut cap_outer = sd_ellipsoid(
            local_cap,
            Vec3::new(0.0, 0.14, 0.0),
            Vec3::new(cap_rx, cap_ry, cap_rx),
        );
        cap_outer += radial_rib_mod(local_cap, 12.0, 0.015);
        // Carve concave glowing underside
        let cap_inner = sd_ellipsoid(
            local_cap,
            Vec3::new(0.0, -0.09, 0.0),
            Vec3::new(cap_rx * 0.88, cap_ry * 0.76, cap_rx * 0.88),
        );
        let cap_d = cap_outer.max(-cap_inner);
        let spot_ring = ((local_cap.x * 7.5).sin() * (local_cap.z * 7.5).cos()).max(0.0);
        let is_spot = spot_ring > 0.62 && local_cap.y > 0.10;
        let cap_tint = if is_spot { [0.96, 0.88, 0.58] } else { [0.44, 0.24, 0.68] };
        let cap_emissive = if is_spot { 0.72 * pose.glow_intensity } else { 0.18 * pose.glow_intensity };
        hit = hit.union(SdfHit {
            dist: cap_d,
            mat_id: 9,
            uv: [local_cap.x, local_cap.z],
            emissive: cap_emissive,
            tint: cap_tint,
        });

        // Glowing cyan gill plate tucked directly under the cap dome
        let gill_d = sd_ellipsoid(
            local_cap,
            Vec3::new(0.0, 0.07, 0.0),
            Vec3::new(cap_rx * 0.82, 0.07, cap_rx * 0.82),
        ) + radial_rib_mod(local_cap, 18.0, 0.012);
        hit = hit.union(SdfHit {
            dist: gill_d,
            mat_id: 6,
            uv: [local_cap.x * 2.0, local_cap.z * 2.0],
            emissive: 0.92 * pose.glow_intensity,
            tint: [0.30, 0.98, 0.88],
        });

        // 3. Expressive glowing eyes on front (+X) of neck/head
        let eye_h = 0.048 * pose.eye_open;
        let head_c = pose.spine.lerp(pose.neck, 0.78);
        for ez in [-0.078f32, 0.078f32] {
            let e_pos = head_c + Vec3::new(0.165, 0.01, ez);
            let e_d = sd_ellipsoid(p, e_pos, Vec3::new(0.045, eye_h.max(0.018), 0.042));
            hit = hit.union(SdfHit {
                dist: e_d,
                mat_id: 6,
                uv: [0.5, 0.5],
                emissive: 1.15 * pose.glow_intensity,
                tint: [1.0, 0.94, 0.56],
            });
        }

        // 4. Articulated arms
        for (sh, el, ha) in [
            (pose.shoulder_l, pose.elbow_l, pose.hand_l),
            (pose.shoulder_r, pose.elbow_r, pose.hand_r),
        ] {
            let u_d = sd_round_cone(p, sh, el, 0.055, 0.045);
            let l_d = sd_round_cone(p, el, ha, 0.045, 0.052);
            hit = hit.smooth_union(
                SdfHit {
                    dist: u_d.min(l_d),
                    mat_id: 9,
                    uv: [p.x, p.y],
                    emissive: 0.06 * pose.glow_intensity,
                    tint: [0.74, 0.68, 0.68],
                },
                0.02,
            );
        }

        // 5. Articulated contact-pinned legs & splayed root feet
        for (hi, kn, fo) in [
            (pose.hip_l, pose.knee_l, pose.foot_l),
            (pose.hip_r, pose.knee_r, pose.foot_r),
        ] {
            let u_d = sd_round_cone(p, hi, kn, 0.068, 0.052);
            let l_d = sd_round_cone(p, kn, fo, 0.052, 0.048);
            let foot_d = sd_ellipsoid(
                p,
                fo + Vec3::new(0.05, -0.005, 0.0),
                Vec3::new(0.115, 0.048, 0.075),
            );
            hit = hit.smooth_union(
                SdfHit {
                    dist: u_d.min(l_d).min(foot_d),
                    mat_id: 3,
                    uv: [p.x, p.z],
                    emissive: 0.0,
                    tint: [0.56, 0.44, 0.40],
                },
                0.02,
            );
        }

        // 6. Trailing bioluminescent spore tendrils
        for tchain in [&pose.tendril_l, &pose.tendril_r] {
            let td = sd_capsule(p, tchain[0], tchain[1], 0.024)
                .min(sd_capsule(p, tchain[1], tchain[2], 0.018));
            let tip = sd_sphere(p, tchain[2], 0.032);
            hit = hit.union(SdfHit {
                dist: td.min(tip),
                mat_id: 6,
                uv: [0.5, 0.5],
                emissive: 0.78 * pose.glow_intensity,
                tint: [0.36, 0.96, 0.90],
            });
        }

        // 7. Defensive spore burst ring
        if pose.spore_burst_radius > 0.05 {
            let mut bd = 1e5f32;
            for i in 0..8 {
                let a = i as f32 * TAU / 8.0 + 0.2;
                let sp = pose.cap_base
                    + Vec3::new(
                        a.cos() * pose.spore_burst_radius * 0.75,
                        0.08 + (i as f32 * 1.7).sin() * 0.14,
                        a.sin() * pose.spore_burst_radius * 0.75,
                    );
                bd = bd.min(sd_sphere(p, sp, 0.06));
            }
            hit = hit.union(SdfHit {
                dist: bd,
                mat_id: 6,
                uv: [0.5, 0.5],
                emissive: 1.2,
                tint: [0.48, 1.0, 0.88],
            });
        }

        hit
    }
}

/// Export an Atelier-compatible `contacts.json` matching `atelier/tools/check_locomotion.py`.
/// Uses `scale_px_per_m` to map world meters to logical pixels with top-left origin.
pub fn export_walk_contacts_json(scale_px_per_m: f32) -> String {
    let clip = MycelithClip::Walk;
    let dt_ms = clip.frame_duration_ms();
    let origin_y = 60.0f32; // Ground floor logical Y in sprite stage coordinates
    let origin_x = 16.0f32;

    let mut samples_json = Vec::new();
    for fi in 0..clip.frame_count() {
        let pose = evaluate_mycelith_pose(clip, fi);
        let root_px_x = origin_x + pose.root_world_x * scale_px_per_m;
        let root_px_y = origin_y;
        let time_ms = fi as u32 * dt_ms;

        let mut c_json = Vec::new();
        for c in &pose.contacts {
            let world_px_x = origin_x + c.world_pos.x * scale_px_per_m;
            let world_px_y = origin_y - c.world_pos.y * scale_px_per_m;
            let local_x = world_px_x - root_px_x;
            let local_y = world_px_y - root_px_y;
            c_json.push(format!(
                "        {{\"id\": \"{}\", \"limb\": \"{}\", \"local_px\": [{:.4}, {:.4}]}}",
                c.id, c.limb, local_x, local_y
            ));
        }

        samples_json.push(format!(
            "    {{\n      \"time_ms\": {time_ms},\n      \"root_px\": [{root_px_x:.4}, {root_px_y:.4}],\n      \"contacts\": [\n{}\n      ]\n    }}",
            c_json.join(",\n")
        ));
    }

    format!("{{\n  \"clip\": \"mycelith_walk\",\n  \"scale_px_per_m\": {scale_px_per_m:.2},\n  \"samples\": [\n{}\n  ]\n}}\n", samples_json.join(",\n"))
}

/// Logical 2D socket anchor projected from a posed 3D joint.
#[allow(clippy::too_many_arguments)]
pub fn project_socket_px(
    world_pt: Vec3,
    target: Vec3,
    right: Vec3,
    up: Vec3,
    world_width: f32,
    world_height: f32,
    img_w: usize,
    img_h: usize,
) -> Vec2 {
    let rel = world_pt - target;
    let px = (rel.dot(right) / world_width + 0.5) * img_w as f32;
    let py = (0.5 - rel.dot(up) / world_height) * img_h as f32;
    Vec2::new(px, py)
}
