//! DAEDALUS — Human- and agent-readable deterministic creator specifications.
//!
//! Pure safe Rust JSON serialization (zero external `serde` dependency) recording
//! generator version, seed, parameters, and SHA-256 input fingerprint for
//! reproducible asset reconstruction.

use crate::math::sha256_hex;
use crate::PROMETHEUS_VERSION;

#[derive(Clone, Debug)]
pub struct ForestSpec {
    pub species: &'static str,
    pub seed: u64,
    pub age: f32,
    pub moisture: f32,
    pub light: f32,
    pub nutrients: f32,
    pub sprite_size: usize,
    pub palette: &'static str,
}

impl ForestSpec {
    pub fn to_json(&self) -> String {
        let core = format!(
            "generator={};species={};seed={};age={:.4};moisture={:.4};light={:.4};nutrients={:.4};sprite_size={};palette={}",
            PROMETHEUS_VERSION,
            self.species,
            self.seed,
            self.age,
            self.moisture,
            self.light,
            self.nutrients,
            self.sprite_size,
            self.palette
        );
        let digest = sha256_hex(core.as_bytes());
        format!(
            "{{\n  \"schema\": \"daedalus.forest.v1\",\n  \"generator\": \"{}\",\n  \"species\": \"{}\",\n  \"seed\": {},\n  \"age\": {:.4},\n  \"moisture\": {:.4},\n  \"light\": {:.4},\n  \"nutrients\": {:.4},\n  \"sprite_size\": {},\n  \"palette\": \"{}\",\n  \"spec_sha256\": \"{}\"\n}}\n",
            PROMETHEUS_VERSION,
            self.species,
            self.seed,
            self.age,
            self.moisture,
            self.light,
            self.nutrients,
            self.sprite_size,
            self.palette,
            digest
        )
    }
}

#[derive(Clone, Debug)]
pub struct CreatureSpec {
    pub name: &'static str,
    pub seed: u64,
    pub bone_count: usize,
    pub frame_size: usize,
    pub gutter_px: usize,
    pub scale_px_per_m: f32,
    pub clips: &'static [&'static str],
}

impl CreatureSpec {
    pub fn to_json(&self) -> String {
        let clips_json: Vec<String> = self.clips.iter().map(|c| format!("\"{c}\"")).collect();
        let core = format!(
            "generator={};name={};seed={};bones={};frame={};gutter={};scale={:.2};clips={}",
            PROMETHEUS_VERSION,
            self.name,
            self.seed,
            self.bone_count,
            self.frame_size,
            self.gutter_px,
            self.scale_px_per_m,
            self.clips.join(",")
        );
        let digest = sha256_hex(core.as_bytes());
        format!(
            "{{\n  \"schema\": \"daedalus.creature.v1\",\n  \"generator\": \"{}\",\n  \"name\": \"{}\",\n  \"seed\": {},\n  \"bone_count\": {},\n  \"frame_size\": {},\n  \"gutter_px\": {},\n  \"scale_px_per_m\": {:.2},\n  \"clips\": [{}],\n  \"spec_sha256\": \"{}\"\n}}\n",
            PROMETHEUS_VERSION,
            self.name,
            self.seed,
            self.bone_count,
            self.frame_size,
            self.gutter_px,
            self.scale_px_per_m,
            clips_json.join(", "),
            digest
        )
    }
}

#[derive(Clone, Debug)]
pub struct DioramaSpec {
    pub title: &'static str,
    pub world_seed: u64,
    pub native_width: usize,
    pub native_height: usize,
    pub display_scale: usize,
    pub audio_duration_ms: u32,
}

impl DioramaSpec {
    pub fn to_json(&self) -> String {
        let core = format!(
            "generator={};title={};seed={};w={};h={};scale={};audio_ms={}",
            PROMETHEUS_VERSION,
            self.title,
            self.world_seed,
            self.native_width,
            self.native_height,
            self.display_scale,
            self.audio_duration_ms
        );
        let digest = sha256_hex(core.as_bytes());
        format!(
            "{{\n  \"schema\": \"daedalus.diorama.v1\",\n  \"generator\": \"{}\",\n  \"title\": \"{}\",\n  \"world_seed\": {},\n  \"native_resolution\": [{}, {}],\n  \"display_scale\": {},\n  \"audio_duration_ms\": {},\n  \"spec_sha256\": \"{}\"\n}}\n",
            PROMETHEUS_VERSION,
            self.title,
            self.world_seed,
            self.native_width,
            self.native_height,
            self.display_scale,
            self.audio_duration_ms,
            digest
        )
    }
}
