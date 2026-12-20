//! Optional disk-backed region blobs for a single WorldForge world.
//!
//! This envelope is independent of EWFG and VSPR. A game supplies the payload
//! schema (e.g. region-local deltas) and owns its save transaction. Namespaces
//! bind the durable world ID, seed, size, and explicit generator version.
//!
//! Use an application-owned, trusted directory. This module does not defend
//! against another process mutating its directory or replacing it with symlinks.
//! On Unix, same-directory rename publishes one complete blob atomically on
//! filesystems that support atomic rename; the last successful rename wins.
//! Synchronize writers externally for read/modify/write or multi-region commits.
//! A write error during directory sync can occur after publication: reopen to
//! resolve that ambiguity. Newly created ancestor directories are not synced;
//! provide a pre-existing durable root if power-loss durability is required.

use super::WorldKey;
use std::fs::{self, File};
#[cfg(unix)]
use std::fs::OpenOptions;
use std::io::{self, Read};
#[cfg(unix)]
use std::io::Write;
use std::path::{Path, PathBuf};
#[cfg(unix)]
use std::sync::atomic::{AtomicUsize, Ordering};

pub const REGION_SIDE: i32 = 256;
pub const MAX_REGION_BYTES: usize = 1024 * 1024;

const MAGIC: &[u8; 4] = b"EWRG";
const FORMAT: u16 = 1;
const IDENTITY_LEN: usize = 43;
const HEADER_LEN: usize = IDENTITY_LEN + 8;
#[cfg(unix)]
static TEMP_ID: AtomicUsize = AtomicUsize::new(0);

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub struct RegionCoord {
    pub x: i32,
    pub y: i32,
}

impl RegionCoord {
    pub fn for_tile(x: i32, y: i32) -> Self {
        Self { x: x.div_euclid(REGION_SIDE), y: y.div_euclid(REGION_SIDE) }
    }
}

pub struct RegionStore {
    directory: PathBuf,
    world: WorldKey,
    generator: u16,
    limit: usize,
}

impl RegionStore {
    /// The root must already exist. Creating the versioned world directory
    /// does not create a save or change any existing world.
    pub fn open(
        root: impl AsRef<Path>,
        world: WorldKey,
        generator: u16,
        limit: usize,
    ) -> io::Result<Self> {
        if world.id == [0; 16] || generator == 0 || !(1..=MAX_REGION_BYTES).contains(&limit) {
            return Err(invalid_input("invalid world identity, generator, or byte limit"));
        }
        let mut namespace = String::from("world-");
        for byte in world.id {
            namespace.push_str(&format!("{byte:02x}"));
        }
        namespace.push_str(&format!("-s{:016x}-p{}-g{generator}", world.seed as u64, world.size as u8));
        let directory = root.as_ref().join(namespace);
        match fs::create_dir(&directory) {
            Ok(()) => {
                #[cfg(unix)]
                File::open(root.as_ref())?.sync_all()?;
            }
            Err(e) if e.kind() == io::ErrorKind::AlreadyExists
                && fs::symlink_metadata(&directory)?.is_dir() => {}
            Err(e) => return Err(e),
        }
        Ok(Self { directory, world, generator, limit })
    }

    /// Missing returns `Ok(None)`. Corrupt/wrong-world blobs return an error
    /// rather than silently resetting the player's changes.
    pub fn read(&self, coord: RegionCoord) -> io::Result<Option<Vec<u8>>> {
        let path = self.path(coord)?;
        match fs::symlink_metadata(&path) {
            Ok(m) if !m.is_file() => return Err(invalid_data("region path is not a regular file")),
            Ok(_) => {}
            Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok(None),
            Err(e) => return Err(e),
        }
        let mut file = match File::open(path) {
            Ok(file) => file,
            Err(e) if e.kind() == io::ErrorKind::NotFound => return Ok(None),
            Err(e) => return Err(e),
        };
        let metadata = file.metadata()?;
        if !metadata.is_file() || metadata.len() > (HEADER_LEN + self.limit) as u64 {
            return Err(invalid_data("region file exceeds limits or is not regular"));
        }
        let mut header = [0_u8; HEADER_LEN];
        read_exact(&mut file, &mut header)?;
        if header[..IDENTITY_LEN] != self.identity(coord) {
            return Err(invalid_data("wrong region format, world, generator, or coordinate"));
        }
        let len = u32::from_le_bytes(header[IDENTITY_LEN..IDENTITY_LEN + 4].try_into().unwrap()) as usize;
        let expected = u32::from_le_bytes(header[IDENTITY_LEN + 4..].try_into().unwrap());
        if len > self.limit || metadata.len() != (HEADER_LEN + len) as u64 {
            return Err(invalid_data("invalid region payload length"));
        }
        let mut bytes = vec![0; len];
        read_exact(&mut file, &mut bytes)?;
        if file.read(&mut [0])? != 0 || checksum(&bytes) != expected {
            return Err(invalid_data("region payload checksum or trailing bytes"));
        }
        Ok(Some(bytes))
    }

    /// Replace a single region on Unix, using a private temporary filename
    /// allocated exclusively, file sync, rename, and parent directory sync.
    #[cfg(unix)]
    pub fn replace(&self, coord: RegionCoord, bytes: &[u8]) -> io::Result<()> {
        let destination = self.path(coord)?;
        if bytes.len() > self.limit {
            return Err(invalid_input("region payload exceeds limits"));
        }
        let mut header = [0_u8; HEADER_LEN];
        header[..IDENTITY_LEN].copy_from_slice(&self.identity(coord));
        header[IDENTITY_LEN..IDENTITY_LEN + 4].copy_from_slice(&(bytes.len() as u32).to_le_bytes());
        header[IDENTITY_LEN + 4..].copy_from_slice(&checksum(bytes).to_le_bytes());
        let (path, mut file) = self.temporary_file()?;
        let mut temp = TempFile(Some(path));
        file.write_all(&header)?;
        file.write_all(bytes)?;
        file.sync_all()?;
        drop(file);
        fs::rename(temp.0.as_ref().unwrap(), destination)?;
        temp.0 = None;
        File::open(&self.directory)?.sync_all()
    }

    #[cfg(not(unix))]
    pub fn replace(&self, _coord: RegionCoord, _bytes: &[u8]) -> io::Result<()> {
        Err(io::Error::new(io::ErrorKind::Unsupported, "atomic region replacement is Unix-only"))
    }

    fn path(&self, coord: RegionCoord) -> io::Result<PathBuf> {
        let (width, height) = self.world.size.dimensions();
        let x = coord.x.checked_mul(REGION_SIDE).ok_or_else(|| invalid_input("region x overflow"))?;
        let y = coord.y.checked_mul(REGION_SIDE).ok_or_else(|| invalid_input("region y overflow"))?;
        if x < (-width / 2).div_euclid(REGION_SIDE) * REGION_SIDE
            || x >= width / 2
            || y < 0
            || y >= height
        {
            return Err(invalid_input("region does not overlap world bounds"));
        }
        Ok(self.directory.join(format!("r{}_{}.ewrg", coord.x, coord.y)))
    }

    fn identity(&self, coord: RegionCoord) -> [u8; IDENTITY_LEN] {
        let mut id = [0_u8; IDENTITY_LEN];
        id[..4].copy_from_slice(MAGIC);
        id[4..6].copy_from_slice(&FORMAT.to_le_bytes());
        id[6..8].copy_from_slice(&self.generator.to_le_bytes());
        id[8..24].copy_from_slice(&self.world.id);
        id[24..32].copy_from_slice(&self.world.seed.to_le_bytes());
        id[32] = self.world.size as u8;
        id[33..37].copy_from_slice(&coord.x.to_le_bytes());
        id[37..41].copy_from_slice(&coord.y.to_le_bytes());
        // Bytes 41..43 reserved, must be zero in format 1.
        id
    }

    #[cfg(unix)]
    fn temporary_file(&self) -> io::Result<(PathBuf, File)> {
        use std::os::unix::fs::OpenOptionsExt;
        for _ in 0..64 {
            let serial = TEMP_ID.fetch_add(1, Ordering::Relaxed);
            let path = self.directory.join(format!(".region-{}-{serial}.tmp", std::process::id()));
            match OpenOptions::new().create_new(true).write(true).mode(0o600).open(&path) {
                Ok(file) => return Ok((path, file)),
                Err(e) if e.kind() == io::ErrorKind::AlreadyExists => {}
                Err(e) => return Err(e),
            }
        }
        Err(io::Error::new(io::ErrorKind::AlreadyExists, "could not reserve a temporary region name"))
    }
}

#[cfg(unix)]
struct TempFile(Option<PathBuf>);

#[cfg(unix)]
impl Drop for TempFile {
    fn drop(&mut self) {
        if let Some(path) = self.0.take() {
            let _ = fs::remove_file(path);
        }
    }
}

fn invalid_input(message: &'static str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidInput, message)
}

fn invalid_data(message: &'static str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, message)
}

fn read_exact(file: &mut File, out: &mut [u8]) -> io::Result<()> {
    file.read_exact(out).map_err(|e| {
        if e.kind() == io::ErrorKind::UnexpectedEof { invalid_data("truncated region") } else { e }
    })
}

/// CRC-32/IEEE detects accidental corruption, not malicious modification.
fn checksum(data: &[u8]) -> u32 {
    let mut crc = !0_u32;
    for &byte in data {
        crc ^= u32::from(byte);
        for _ in 0..8 {
            crc = (crc >> 1) ^ (0xedb8_8320 & 0_u32.wrapping_sub(crc & 1));
        }
    }
    !crc
}
