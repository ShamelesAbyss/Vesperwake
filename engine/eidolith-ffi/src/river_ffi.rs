//! Deep Country through the same exported ABI used by JNI. The runtime pointer
//! is opaque here. Every state transition is a production command.
use super::runtime_v2::*;
use eidolith::{
    runtime::EidolithRuntime,
    vesper_world::{MAX_NATIVE_SAVE_LENGTH, MINE_MINED, MINE_WORKING, RECIPE_FLINT_KNIFE},
};
use std::mem::size_of;
const ROOTS: i32 = 0x52525431;
const WILD: i32 = 0x574c4431;
type Page = [i32; 28];

struct Client {
    handle: *mut EidolithRuntime,
    sid: u64,
}
impl Drop for Client {
    fn drop(&mut self) {
        // Sole owner. No audio stream was extracted.
        unsafe { eidolith_runtime_destroy_v2(self.handle) };
    }
}
impl Client {
    fn new() -> Self {
        let config = EidolithRuntimeConfigV2 {
            abi_version: EIDOLITH_RUNTIME_V2_ABI_VERSION,
            struct_size: size_of::<EidolithRuntimeConfigV2>() as u32,
            seed: 42,
            world_preset: 0,
            max_resident_chunks: 16,
            display_hz: 120,
            sim_tick_hz: 60,
            frame_arena_bytes: 32 * 1024,
            sample_rate_hz: 48_000.,
        };
        let handle = unsafe { eidolith_runtime_create_v2(&config) };
        assert!(!handle.is_null());
        Self { handle, sid: 0 }
    }
    fn open(&mut self, bytes: &[u8]) {
        let sid = unsafe { eidolith_world_decode_v2(self.handle, bytes.as_ptr(), bytes.len()) };
        assert_ne!(sid, 0);
        assert_ne!(sid, self.sid);
        self.sid = sid;
        assert_eq!(unsafe { eidolith_world_profile_v1(self.handle) }, 2);
        assert_eq!(self.save(), bytes);
    }
    fn save(&mut self) -> Vec<u8> {
        let mut b = vec![0; MAX_NATIVE_SAVE_LENGTH];
        let n = unsafe { eidolith_world_encode_v2(self.handle, b.as_mut_ptr(), b.len()) };
        assert!(n > 0);
        b.truncate(n as usize);
        b
    }
    fn command(&mut self, sid: u64, rev: u32, v: i32, rune: i32) -> (i32, Page) {
        let mut p = [0; 28];
        let rc = unsafe {
            eidolith_water_road_v1(self.handle, sid, rev, v, rune, p.as_mut_ptr(), p.len())
        };
        (rc, p)
    }
    fn read(&mut self, rune: i32) -> Page {
        let (rc, p) = self.command(self.sid, if rune == ROOTS { 4 } else { 0 }, 0, rune);
        assert_eq!(rc, 0);
        assert_eq!(p[0], rune);
        p
    }
    fn act(&mut self, v: i32) {
        let (p, i) = if v >= 190 {
            (self.read(ROOTS), 1)
        } else {
            (self.read(WILD), 10)
        };
        let rev = p[i] as u32;
        assert_eq!(
            self.command(self.sid, rev, v, 0).0,
            1,
            "command {v} denied {p:?}"
        );
        assert_eq!(self.command(self.sid, rev, v, 0).0, 0, "replay {v}");
    }
    fn snapshot(&mut self) -> ([f64; 3], [i32; 6], [i64; 4]) {
        let (mut pose, mut inv, mut meta) = ([0.; 3], [0; 6], [0; 4]);
        assert_eq!(
            unsafe {
                eidolith_world_read_snapshot_v2(
                    self.handle,
                    pose.as_mut_ptr(),
                    inv.as_mut_ptr(),
                    meta.as_mut_ptr(),
                )
            },
            0
        );
        (pose, inv, meta)
    }
    fn minerals(&mut self) -> [i32; 4] {
        let mut out = [0; 4];
        assert_eq!(
            unsafe { eidolith_world_mineral_state_v1(self.handle, out.as_mut_ptr()) },
            0
        );
        out
    }
    fn step(&mut self, axis: f64) -> ([f64; 3], [i64; 3]) {
        let (mut pose, mut meta) = ([0.; 3], [0; 3]);
        let rc = unsafe {
            eidolith_world_step_tick_v2(self.handle, axis, 0, pose.as_mut_ptr(), meta.as_mut_ptr())
        };
        assert!(rc >= 0);
        (pose, meta)
    }
    fn wait(&mut self, n: u32) {
        for _ in 0..n {
            self.step(0.);
        }
    }
    fn walk(&mut self, x: i32) {
        let aim = f64::from(x) + 0.5;
        let mut dx = aim - self.snapshot().0[0];
        for _ in 0..320 {
            let (pose, meta) = self.step((dx / 0.11).clamp(-1., 1.));
            dx = aim - pose[0];
            if dx.abs() < 0.05 && meta[2] & 1 != 0 {
                return;
            }
        }
        panic!("cannot reach {x} from {:?}", self.snapshot());
    }
    fn mine(&mut self, x: i32, y: i32) {
        for _ in 0..100 {
            let (_, m) = self.step(0.);
            let rc =
                unsafe { eidolith_world_work_mine_v2(self.handle, self.sid, m[0] as u64, x, y) };
            if rc == MINE_MINED {
                return;
            }
            assert_eq!(rc, MINE_WORKING, "({x},{y})");
        }
        panic!("mine timeout ({x},{y})");
    }
    fn regent(&mut self) {
        assert_eq!(self.read(WILD)[11], 1);
        self.act(85);
        for _ in 0..2000 {
            self.step(0.);
            let p = self.read(WILD);
            match p[14] {
                1 => {
                    self.wait(36);
                    self.act(if p[19] % 2 == 1 { 86 } else { 87 });
                }
                3 if p[8] == 88 => {
                    self.wait(30);
                    self.act(88);
                }
                4 => {
                    self.act(89);
                    assert_eq!(self.read(WILD)[23], 1);
                    return;
                }
                5 => panic!("lost {p:?}"),
                _ => {}
            }
        }
        panic!("duel timed out")
    }
}

fn vacant(id: u64) -> Vec<u8> {
    let mut b = vec![0; MAX_NATIVE_SAVE_LENGTH];
    let n = unsafe {
        eidolith_world_create_continental_save_v1(40101, 17, id, 0, b.as_mut_ptr(), b.len())
    };
    assert!(n > 0);
    b.truncate(n as usize);
    assert_eq!(&b[..4], b"VPC1");
    assert_eq!(&b[6..8], &2u16.to_be_bytes());
    assert_eq!(&b[16..24], &id.to_be_bytes());
    assert_eq!(&b[24..32], &40101i64.to_be_bytes());
    assert_eq!(b[32], 0);
    b
}

#[test]
fn regent_to_metered_water_across_slots() {
    let mut game = Client::new();
    game.open(&vacant(1));
    game.wait(30);
    let page = game.read(ROOTS);
    let (x, y, ore) = (page[15], page[16], page[21]);
    assert_eq!((x, y, ore), (-12, 8, -7));
    assert_eq!(game.snapshot().1, [0; 6]);
    assert_eq!(game.minerals(), [0; 4]);
    assert_eq!(game.command(game.sid, page[1] as u32, 190, 0).0, 0);
    game.walk(ore);
    for row in y..=y + 5 {
        game.mine(ore, row);
    }
    for col in [ore - 1, ore + 1] {
        game.mine(col, y + 5);
    }
    // One more stone for the Sluice Pick.
    game.mine(ore, y + 6);
    game.wait(18);
    assert_eq!(game.minerals(), [0, 2, 0, 0]);
    assert_eq!(
        unsafe { eidolith_world_craft_v2(game.handle, RECIPE_FLINT_KNIFE, 1) },
        1
    );
    assert_eq!(game.minerals(), [1, 0, 0, 0]);
    game.act(81);
    game.act(83);
    game.walk(x);
    let p = game.read(ROOTS);
    assert_eq!(game.command(game.sid, p[1] as u32, 192, 0).0, 0);
    game.act(193); // dormant nodule
    game.act(190);
    game.wait(60);
    assert!(game.read(ROOTS)[14] > 0);
    assert_eq!(game.read(ROOTS)[18], 0);
    game.regent();
    assert_eq!(game.read(ROOTS)[10] & 6, 2);
    game.act(192);
    game.wait(192);
    assert!(game.read(ROOTS)[18] > 0);
    game.act(193);
    game.act(194);
    game.act(195);
    game.act(197);
    game.wait(18);
    let panel = game.read(ROOTS);
    println!("live: {panel:?} {:?}", game.snapshot());
    assert_eq!(panel[10] & 0x17e, 0x17e);
    assert_eq!(panel[14], 15);
    assert_eq!(panel[27], 25);
    let checkpoint = game.save();
    assert_eq!(&checkpoint[4..8], &[0, 4, 0, 2]);
    let other = vacant(2);
    assert_eq!(game.save(), checkpoint);
    let mut copy = Client::new();
    copy.open(&checkpoint);
    // Loading creates a fresh cache invalidation epoch (snapshot meta[1])
    // and therefore a fresh command revision (panel[1]). Both are local
    // to the activation. The committed bytes above must match exactly.
    let fresh = copy.read(ROOTS);
    assert_eq!(fresh[2..], panel[2..]);
    println!("resumed: {fresh:?} {:?}", copy.snapshot());
    assert_eq!(copy.minerals(), game.minerals());
    let (pose, inv, meta) = game.snapshot();
    let (loaded_pose, loaded_inv, loaded_meta) = copy.snapshot();
    assert_eq!(pose, loaded_pose);
    assert_eq!(inv, loaded_inv);
    assert_eq!(meta[0], loaded_meta[0]);
    assert_eq!(meta[2..], loaded_meta[2..]);
    assert_eq!(copy.read(WILD)[12] & 1, 1);
    assert_eq!(copy.read(WILD)[23], 1);
    // A failed slot activation must leave the current handle usable.
    let rejected =
        unsafe { eidolith_world_decode_v2(copy.handle, other.as_ptr(), other.len() - 1) };
    assert_eq!(rejected, 0);
    assert_eq!(copy.read(ROOTS), fresh);
    assert_eq!(copy.save(), checkpoint);
    let old_sid = copy.sid;
    copy.open(&other);
    assert_eq!(copy.command(old_sid, panel[1] as u32, 191, 0).0, -1);
    assert_eq!(copy.read(ROOTS)[10] & 0x17e, 0);
    assert_eq!(copy.read(WILD)[23], 0);
    assert_eq!(copy.minerals(), [0; 4]);
    assert_eq!(copy.save(), other);
    copy.open(&checkpoint);
    let revision = copy.read(ROOTS)[1] as u32;
    assert_eq!(copy.command(old_sid, revision, 191, 0).0, -1);
    assert_eq!(copy.save(), checkpoint);
    for ticks in [1, 5, 6, 61, 178] {
        game.wait(ticks);
        copy.wait(ticks);
        assert_eq!(copy.read(ROOTS)[2..], game.read(ROOTS)[2..]);
        assert_eq!(copy.save(), game.save());
    }
    copy.act(191);
    copy.wait(18);
    assert_eq!(copy.read(ROOTS)[14], 0);
    copy.act(190);
    copy.wait(18);
    assert_eq!(copy.read(ROOTS)[14], 15);
    let stock = copy.snapshot().1;
    copy.act(198);
    copy.wait(24);
    assert_eq!(copy.read(ROOTS)[14], 0);
    copy.act(199);
    copy.wait(24);
    assert_eq!(copy.read(ROOTS)[14], 15);
    assert_eq!(copy.read(WILD)[23], 1);
    assert_eq!(copy.snapshot().1, stock);
    let recovered = copy.save();
    drop(copy);
    let mut cold = Client::new();
    cold.open(&recovered);
    let final_page = cold.read(ROOTS);
    assert_eq!(final_page[14], 15);
    assert_eq!(final_page[27], 25);
    assert_eq!(cold.read(WILD)[23], 1);
}
