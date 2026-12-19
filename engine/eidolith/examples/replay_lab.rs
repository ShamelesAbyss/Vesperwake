// SPDX-License-Identifier: Apache-2.0
//! Deterministic host replay through the production Rust frame/chunk interfaces.
#[path = "../tests/support/replay_lab.rs"]
mod replay_lab;

use std::{env, fs, path::PathBuf, process};

const DEFAULT_FIXTURE: &str = include_str!("../fixtures/replay-lab-v1.txt");

fn main() {
    if let Err(error) = run() {
        eprintln!("EIDOLITH_REPLAY_LAB_FAIL: {error}");
        process::exit(1);
    }
}

fn run() -> Result<(), String> {
    let mut arguments = env::args().skip(1);
    let mut fixture_path = None;
    let mut output = None;
    let mut warm_reps = 128usize;
    let mut soak_rounds = 0usize;
    while let Some(argument) = arguments.next() {
        match argument.as_str() {
            "--fixture" => {
                fixture_path = Some(PathBuf::from(
                    arguments.next().ok_or("--fixture needs a path")?,
                ));
            }
            "--output" => {
                output = Some(PathBuf::from(
                    arguments.next().ok_or("--output needs a directory")?,
                ));
            }
            "--warm-reps" => {
                warm_reps = arguments
                    .next()
                    .ok_or("--warm-reps needs an integer")?
                    .parse()
                    .map_err(|_| "invalid --warm-reps value")?;
            }
            "--soak-rounds" => {
                soak_rounds = arguments
                    .next()
                    .ok_or("--soak-rounds needs an integer")?
                    .parse()
                    .map_err(|_| "invalid --soak-rounds value")?;
            }
            "--help" | "-h" => {
                println!(
                    "usage: replay_lab [--fixture FILE] --output DIR [--warm-reps N] [--soak-rounds 0..={} ]",
                    replay_lab::MAX_SOAK_ROUNDS
                );
                return Ok(());
            }
            unexpected => return Err(format!("unknown argument {unexpected}")),
        }
    }
    let fixture = if let Some(path) = fixture_path {
        fs::read_to_string(&path).map_err(|error| format!("read {}: {error}", path.display()))?
    } else {
        DEFAULT_FIXTURE.to_string()
    };
    let output = output.ok_or("--output directory is required")?;
    let frames = replay_lab::build_snapshots(&fixture)?;
    replay_lab::write_frame_fixtures(&frames, &output)?;
    let report = replay_lab::execute_route(&frames, warm_reps, soak_rounds)?;
    replay_lab::stale_chunk_injection_detected()?;
    println!(
        "EIDOLITH_REPLAY_LAB_CPU_PASS seed=0x0e1d0117 frames={} route=pan/mine/place/reveal/resize/revisit/wide-dense",
        report.frames
    );
    println!(
        "EIDOLITH_REPLAY_LAB_METRICS {}",
        replay_lab::report_text(&report)
    );
    println!("packet_fixture_dir={}", output.display());
    Ok(())
}
