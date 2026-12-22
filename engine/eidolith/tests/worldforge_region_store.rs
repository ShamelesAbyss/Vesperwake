#![cfg(unix)]

use eidolith::genesis::Size;
use eidolith::worldforge::region_store::{RegionCoord, RegionStore, MAX_REGION_BYTES};
use eidolith::worldforge::WorldKey;
use std::fs;
use std::io::ErrorKind;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicUsize, Ordering};

static NEXT: AtomicUsize = AtomicUsize::new(0);

struct TempDir(PathBuf);
impl TempDir {
    fn new() -> Self {
        loop {
            let path = std::env::temp_dir().join(format!(
                "eidolith-region-test-{}-{}",
                std::process::id(),
                NEXT.fetch_add(1, Ordering::Relaxed)
            ));
            match fs::create_dir(&path) {
                Ok(()) => return Self(path),
                Err(e) if e.kind() == ErrorKind::AlreadyExists => {}
                Err(e) => panic!("temporary dir: {e}"),
            }
        }
    }
}
impl Drop for TempDir {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.0);
    }
}

fn world(n: u8) -> WorldKey {
    WorldKey { id: [n; 16], seed: -42, size: Size::Tiny }
}
fn coordinate(x: i32) -> RegionCoord {
    RegionCoord::for_tile(x, 256)
}
fn files_named(root: &Path, name: &str) -> Vec<PathBuf> {
    fs::read_dir(root)
        .unwrap()
        .map(|entry| entry.unwrap().path().join(name))
        .filter(|path| path.exists())
        .collect()
}

#[test]
fn storage_reopens_and_isolates_id_seed_and_generator() {
    let t = TempDir::new();
    let p = coordinate(-1);
    assert_eq!(p, RegionCoord { x: -1, y: 1 });
    let key = world(1);
    let a = RegionStore::open(&t.0, key, 1, 128).unwrap();
    assert_eq!(a.read(p).unwrap(), None);
    a.replace(p, b"mined seam").unwrap();
    let same = RegionStore::open(&t.0, key, 1, 128).unwrap();
    assert_eq!(same.read(p).unwrap().as_deref(), Some(&b"mined seam"[..]));
    for (different, version) in [(world(2), 1), (WorldKey { seed: 42, ..key }, 1), (key, 2)] {
        let b = RegionStore::open(&t.0, different, version, 128).unwrap();
        assert_eq!(b.read(p).unwrap(), None);
        b.replace(p, b"new edit").unwrap();
    }
    assert_eq!(a.read(p).unwrap().as_deref(), Some(&b"mined seam"[..]));
}

#[test]
fn rejects_malformed_bounded_and_copied_blobs_without_data_loss() {
    let t = TempDir::new();
    let p = coordinate(-1);
    let q = coordinate(0);
    let key = world(3);
    let store = RegionStore::open(&t.0, key, 1, 128).unwrap();
    assert!(RegionStore::open(&t.0, key, 1, MAX_REGION_BYTES + 1).is_err());
    store.replace(p, b"123456789").unwrap();
    let path = files_named(&t.0, "r-1_1.ewrg").remove(0);
    let original = fs::read(&path).unwrap();
    assert_eq!(&original[47..51], &0xcbf4_3926_u32.to_le_bytes());
    let same_size_other = RegionStore::open(&t.0, world(4), 1, 128).unwrap();
    same_size_other.replace(p, b"unrelated").unwrap();
    let other = files_named(&t.0, "r-1_1.ewrg")
        .into_iter()
        .find(|item| item != &path)
        .unwrap();

    for broken in [
        vec![],
        original[..50].to_vec(),
        original[..original.len() - 1].to_vec(),
        [original.clone(), vec![0]].concat(),
        [original[..original.len() - 1].to_vec(), vec![42]].concat(),
        vec![0; 180],
    ] {
        fs::write(&path, broken).unwrap();
        assert_eq!(store.read(p).unwrap_err().kind(), ErrorKind::InvalidData);
    }
    fs::write(&path, &original).unwrap();
    fs::write(path.with_file_name("r0_1.ewrg"), &original).unwrap();
    fs::write(other, &original).unwrap();
    assert_eq!(store.read(q).unwrap_err().kind(), ErrorKind::InvalidData);
    assert_eq!(same_size_other.read(p).unwrap_err().kind(), ErrorKind::InvalidData);
    assert_eq!(store.replace(p, &[0; 129]).unwrap_err().kind(), ErrorKind::InvalidInput);
    assert_eq!(store.read(p).unwrap().as_deref(), Some(&b"123456789"[..]));
    assert_eq!(
        store.read(RegionCoord { x: i32::MAX, y: 0 }).unwrap_err().kind(),
        ErrorKind::InvalidInput
    );
}

#[test]
fn concurrent_readers_observe_only_complete_regions_during_replacement() {
    use std::sync::Barrier;
    let t = TempDir::new();
    let p = coordinate(0);
    let store = RegionStore::open(&t.0, world(4), 1, 131_072).unwrap();
    let first = vec![0x77; 1024];
    let second = vec![0x31; 32768];
    store.replace(p, &first).unwrap();
    let start = Barrier::new(2);
    std::thread::scope(|scope| {
        scope.spawn(|| {
            start.wait();
            for _ in 0..100 {
                let data = store.read(p).unwrap().unwrap();
                assert!(data == first || data == second);
            }
        });
        start.wait();
        for bytes in [&second, &first, &second, &first] {
            store.replace(p, bytes).unwrap();
        }
    });
    assert_eq!(store.read(p).unwrap().unwrap(), first);
}
