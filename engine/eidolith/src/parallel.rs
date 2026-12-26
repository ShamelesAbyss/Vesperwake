//! DETERMINISTIC PARALLEL EXECUTION — Zero-dependency `std::thread::scope` pool.
//!
//! Pure safe Rust (`#![forbid(unsafe_code)]`), zero external crates, MSRV 1.70+.
//! Splits contiguous work slices across bounded worker threads and merges strictly in
//! index order so 1-thread and N-thread runs produce bit-for-bit identical results.

use std::thread;

/// Reusable concurrency configuration capped safely for mobile/desktop thermal headroom.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct ParallelConfig {
    pub threads: usize,
    pub min_items_for_parallel: usize,
}

impl Default for ParallelConfig {
    fn default() -> Self {
        let detected = thread::available_parallelism()
            .map(|n| n.get())
            .unwrap_or(1);
        Self {
            threads: detected.clamp(1, 8),
            min_items_for_parallel: 64,
        }
    }
}

/// Transform `items` into `Vec<R>` preserving exact sequential order and bit-identity
/// across any thread count (`1..=16`).
pub fn map_indexed_deterministic<T, R, F>(
    items: &[T],
    cfg: ParallelConfig,
    f: F,
) -> Vec<R>
where
    T: Sync,
    R: Send + Default + Clone,
    F: Fn(usize, &T) -> R + Sync,
{
    let n = items.len();
    if n == 0 {
        return Vec::new();
    }
    let threads = cfg.threads.clamp(1, 16);
    if threads == 1 || n < cfg.min_items_for_parallel {
        return items.iter().enumerate().map(|(i, item)| f(i, item)).collect();
    }

    let chunk_size = (n + threads - 1) / threads;
    let mut out = vec![R::default(); n];
    thread::scope(|s| {
        for (c_idx, out_slice) in out.chunks_mut(chunk_size).enumerate() {
            let start = c_idx * chunk_size;
            let in_slice = &items[start..start + out_slice.len()];
            let f_ref = &f;
            s.spawn(move || {
                for (local_i, (dst, src)) in out_slice.iter_mut().zip(in_slice.iter()).enumerate() {
                    *dst = f_ref(start + local_i, src);
                }
            });
        }
    });
    out
}

/// Mutate contiguous chunks of `data` in parallel with deterministic partition boundaries.
pub fn for_each_mut_chunk_deterministic<T, F>(data: &mut [T], cfg: ParallelConfig, f: F)
where
    T: Send,
    F: Fn(usize, &mut [T]) + Sync,
{
    let n = data.len();
    if n == 0 {
        return;
    }
    let threads = cfg.threads.clamp(1, 16);
    if threads == 1 || n < cfg.min_items_for_parallel {
        f(0, data);
        return;
    }
    let chunk_size = (n + threads - 1) / threads;
    thread::scope(|s| {
        for (c_idx, slice) in data.chunks_mut(chunk_size).enumerate() {
            let start = c_idx * chunk_size;
            let f_ref = &f;
            s.spawn(move || {
                f_ref(start, slice);
            });
        }
    });
}
