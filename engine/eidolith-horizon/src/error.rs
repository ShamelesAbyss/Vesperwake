//! Typed outcomes and retryability for the opt-in Horizon runtime.

use crate::coords::RegionCoord;
use std::fmt;
use std::io;

/// Error returned by Horizon storage, codec, budget, worker, and runtime operations.
#[derive(Clone, Debug, Eq, PartialEq)]
pub enum HorizonError {
    InvalidInput(&'static str),
    InvalidCoords,
    BadVersion {
        expected: u16,
        found: u16,
    },
    UnsupportedGenerator(u16),
    WrongWorld,
    NotReady,
    Backpressure(&'static str),
    BudgetExceeded {
        category: &'static str,
        required: usize,
        limit: usize,
        suggested_min: usize,
    },
    ConflictingWriter,
    StaleSession,
    Cancelled,
    UnavailableStorage(String),
    CorruptData {
        region: Option<RegionCoord>,
        expected_rev: Option<u64>,
        detail: String,
    },
    AmbiguousCommit {
        rev: u64,
        detail: String,
    },
    ActiveLeases(usize),
    Closed,
    CapacityExceeded(&'static str),
    Io {
        op: &'static str,
        kind: String,
        detail: String,
    },
}

impl HorizonError {
    pub fn io(op: &'static str, err: io::Error) -> Self {
        let kind = format!("{:?}", err.kind());
        let detail = err.to_string();
        match err.kind() {
            io::ErrorKind::NotFound
            | io::ErrorKind::PermissionDenied
            | io::ErrorKind::ReadOnlyFilesystem => Self::UnavailableStorage(format!("{op}: {detail}")),
            _ => Self::Io { op, kind, detail },
        }
    }

    /// Whether a host may safely retry this operation after resolving transient
    /// pressure or reconciling state.
    pub fn is_retryable(&self) -> bool {
        matches!(
            self,
            Self::NotReady
                | Self::Backpressure(_)
                | Self::UnavailableStorage(_)
                | Self::AmbiguousCommit { .. }
                | Self::ActiveLeases(_)
                | Self::Io { .. }
        )
    }

    /// Compact numeric code aligned with `eidolith_horizon_v2.h`.
    pub fn abi_code(&self) -> i32 {
        match self {
            Self::InvalidInput(_) => -1,
            Self::InvalidCoords => -2,
            Self::BadVersion { .. } => -3,
            Self::UnsupportedGenerator(_) => -4,
            Self::WrongWorld => -5,
            Self::NotReady => -6,
            Self::Backpressure(_) => -7,
            Self::BudgetExceeded { .. } => -8,
            Self::ConflictingWriter => -9,
            Self::StaleSession => -10,
            Self::Cancelled => -11,
            Self::UnavailableStorage(_) => -12,
            Self::CorruptData { .. } => -13,
            Self::AmbiguousCommit { .. } => -14,
            Self::ActiveLeases(_) => -15,
            Self::Closed => -16,
            Self::CapacityExceeded(_) => -17,
            Self::Io { .. } => -18,
        }
    }
}

impl fmt::Display for HorizonError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::InvalidInput(msg) => write!(f, "invalid input: {msg}"),
            Self::InvalidCoords => write!(f, "coordinates out of bounds or overflow"),
            Self::BadVersion { expected, found } => {
                write!(f, "unsupported format version {found} (expected {expected})")
            }
            Self::UnsupportedGenerator(g) => write!(f, "unsupported generator profile {g}"),
            Self::WrongWorld => write!(f, "world identity mismatch"),
            Self::NotReady => write!(f, "requested region or view is not ready"),
            Self::Backpressure(msg) => write!(f, "backpressure: {msg}"),
            Self::BudgetExceeded {
                category,
                required,
                limit,
                suggested_min,
            } => write!(
                f,
                "budget exceeded in {category}: required {required} bytes, limit {limit}, suggested min {suggested_min}"
            ),
            Self::ConflictingWriter => write!(f, "another writer holds the exclusive store lock"),
            Self::StaleSession => write!(f, "stale session or world generation"),
            Self::Cancelled => write!(f, "operation cancelled"),
            Self::UnavailableStorage(msg) => write!(f, "storage unavailable: {msg}"),
            Self::CorruptData {
                region,
                expected_rev,
                detail,
            } => write!(
                f,
                "corrupt data (region={region:?}, expected_rev={expected_rev:?}): {detail}"
            ),
            Self::AmbiguousCommit { rev, detail } => {
                write!(f, "ambiguous commit at revision {rev}: {detail}")
            }
            Self::ActiveLeases(n) => write!(f, "cannot proceed while {n} active lease(s) exist"),
            Self::Closed => write!(f, "runtime session is closed"),
            Self::CapacityExceeded(msg) => write!(f, "capacity exceeded: {msg}"),
            Self::Io { op, kind, detail } => write!(f, "I/O error during {op} ({kind}): {detail}"),
        }
    }
}

impl std::error::Error for HorizonError {}

pub type Result<T> = std::result::Result<T, HorizonError>;
