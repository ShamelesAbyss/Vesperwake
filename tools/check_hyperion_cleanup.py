# SPDX-License-Identifier: Apache-2.0
"""Deny exactly the second thread creation, with real workers for every other call."""
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
source = (ROOT / "engine/eidolith/src/hyperion.rs").read_text(encoding="utf-8")
if source.count("thread::Builder::new()") != 2:
    raise SystemExit("review HYPERION creation and recovery")
source = source.replace("thread::Builder::new()", "Fault::new()")
source += r"""
use std::sync::atomic::{AtomicBool as Flag, AtomicUsize as Counter, Ordering as Order};
static DENY: Flag = Flag::new(true);
static OWNED: Counter = Counter::new(0);
struct Fault(String);
impl Fault {
    fn new() -> Self { Self(String::new()) }
    fn name(self, s:String) -> Self { Self(s) }
    fn spawn(self, f:impl FnOnce()+Send+'static) -> std::io::Result<std::thread::JoinHandle<()>> {
        if self.0.ends_with('1') && DENY.load(Order::SeqCst) {
            return Err(std::io::ErrorKind::WouldBlock.into());
        }
        OWNED.fetch_add(1, Order::SeqCst);
        thread::Builder::new().name(self.0).spawn(move || {
            f();
            OWNED.fetch_sub(1, Order::SeqCst);
        })
    }
}
fn main() {
    assert!(HyperionExecutor::new(2,2).is_err());
    assert_eq!(OWNED.load(Order::SeqCst),0);
    DENY.store(false,Order::SeqCst);
    let mut exec=HyperionExecutor::new(2,2).unwrap();
    assert_eq!(OWNED.load(Order::SeqCst),2);
    DENY.store(true,Order::SeqCst);
    assert!(exec.recover_workers().is_err());
    assert!(!exec.is_healthy());
    assert_eq!(OWNED.load(Order::SeqCst),0);
    DENY.store(false,Order::SeqCst);
    exec.recover_workers().unwrap();
    assert!(exec.is_healthy());
    exec.shutdown();
    assert_eq!(OWNED.load(Order::SeqCst),0);
    println!("HYPERION_CLEANUP_PASS creation, failure, recovery and shutdown");
}
"""
with tempfile.TemporaryDirectory() as folder:
    src = Path(folder) / "hyperion_cleanup.rs"
    exe = src.with_suffix(".exe")
    src.write_text(source, encoding="utf-8")
    subprocess.run(["rustc", "--edition=2021", str(src), "-o", str(exe)], check=True)
    subprocess.run([str(exe)], timeout=20, check=True)
