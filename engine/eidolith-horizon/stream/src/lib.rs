//! Bounded residency cache comparing LRU and Segmented LRU (scan-resistant)
//! policies with explicit pinning and dirty-eviction safety.

use std::collections::{HashMap, VecDeque};
use std::hash::Hash;

/// Eviction strategy selectable for A/B workload comparisons.
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum EvictionPolicy {
    /// Simple bounded least-recently-used recency list.
    Lru,
    /// Two-segment LRU (probationary + protected) protecting frequently revisited
    /// pages from sequential scans.
    SegmentedLru,
}

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
enum Segment {
    Probationary,
    Protected,
}

struct Entry<V> {
    value: V,
    pins: u32,
    segment: Segment,
    last_touch: u64,
}

/// Bounded map with pin counts and configurable LRU / Segmented LRU eviction.
pub struct BoundedCache<K, V> {
    capacity: usize,
    policy: EvictionPolicy,
    entries: HashMap<K, Entry<V>>,
    /// Ordered front (LRU) -> back (MRU) for simple LRU or probationary segment.
    probationary: VecDeque<K>,
    /// Ordered front (LRU) -> back (MRU) for protected segment (SLRU only).
    protected: VecDeque<K>,
    clock: u64,
    hits: u64,
    misses: u64,
    evictions: u64,
}

impl<K: Copy + Eq + Hash, V> BoundedCache<K, V> {
    pub fn new(capacity: usize, policy: EvictionPolicy) -> Self {
        Self {
            capacity: capacity.max(1),
            policy,
            entries: HashMap::new(),
            probationary: VecDeque::new(),
            protected: VecDeque::new(),
            clock: 0,
            hits: 0,
            misses: 0,
            evictions: 0,
        }
    }

    pub fn len(&self) -> usize {
        self.entries.len()
    }

    pub fn is_empty(&self) -> bool {
        self.entries.is_empty()
    }

    pub fn capacity(&self) -> usize {
        self.capacity
    }

    pub fn set_capacity(&mut self, cap: usize) {
        self.capacity = cap.max(1);
    }

    pub fn policy(&self) -> EvictionPolicy {
        self.policy
    }

    pub fn hits(&self) -> u64 {
        self.hits
    }

    pub fn misses(&self) -> u64 {
        self.misses
    }

    pub fn evictions(&self) -> u64 {
        self.evictions
    }

    pub fn contains_key(&self, key: &K) -> bool {
        self.entries.contains_key(key)
    }

    pub fn peek(&self, key: &K) -> Option<&V> {
        self.entries.get(key).map(|e| &e.value)
    }

    pub fn peek_mut(&mut self, key: &K) -> Option<&mut V> {
        self.entries.get_mut(key).map(|e| &mut e.value)
    }

    pub fn keys(&self) -> impl Iterator<Item = K> + '_ {
        self.entries.keys().copied()
    }

    pub fn values(&self) -> impl Iterator<Item = &V> + '_ {
        self.entries.values().map(|e| &e.value)
    }

    pub fn iter(&self) -> impl Iterator<Item = (K, &V)> + '_ {
        self.entries.iter().map(|(&k, e)| (k, &e.value))
    }

    pub fn iter_mut(&mut self) -> impl Iterator<Item = (K, &mut V)> + '_ {
        self.entries.iter_mut().map(|(&k, e)| (k, &mut e.value))
    }

    /// Touch and return a reference, promoting to protected segment under SLRU.
    pub fn get(&mut self, key: &K) -> Option<&V> {
        if !self.entries.contains_key(key) {
            self.misses = self.misses.saturating_add(1);
            return None;
        }
        self.hits = self.hits.saturating_add(1);
        self.touch(*key);
        self.entries.get(key).map(|e| &e.value)
    }

    /// Touch and return a mutable reference.
    pub fn get_mut(&mut self, key: &K) -> Option<&mut V> {
        if !self.entries.contains_key(key) {
            self.misses = self.misses.saturating_add(1);
            return None;
        }
        self.hits = self.hits.saturating_add(1);
        self.touch(*key);
        self.entries.get_mut(key).map(|e| &mut e.value)
    }

    /// Insert or replace an entry. Caller is responsible for evicting first if full.
    pub fn insert(&mut self, key: K, value: V) -> Option<V> {
        self.clock = self.clock.wrapping_add(1);
        if let Some(existing) = self.entries.get_mut(&key) {
            let old = std::mem::replace(&mut existing.value, value);
            existing.last_touch = self.clock;
            self.touch(key);
            return Some(old);
        }
        self.entries.insert(
            key,
            Entry {
                value,
                pins: 0,
                segment: Segment::Probationary,
                last_touch: self.clock,
            },
        );
        self.probationary.push_back(key);
        None
    }

    /// Remove a specific key regardless of recency (returns `None` if pinned).
    pub fn remove_if_unpinned(&mut self, key: &K) -> Option<V> {
        if self.entries.get(key)?.pins > 0 {
            return None;
        }
        self.remove_unchecked(key)
    }

    /// Remove a key unconditionally (caller must verify safety).
    pub fn remove_unchecked(&mut self, key: &K) -> Option<V> {
        let entry = self.entries.remove(key)?;
        self.probationary.retain(|k| k != key);
        self.protected.retain(|k| k != key);
        Some(entry.value)
    }

    pub fn pin(&mut self, key: &K) -> bool {
        if let Some(e) = self.entries.get_mut(key) {
            e.pins = e.pins.saturating_add(1);
            true
        } else {
            false
        }
    }

    pub fn unpin(&mut self, key: &K) {
        if let Some(e) = self.entries.get_mut(key) {
            e.pins = e.pins.saturating_sub(1);
        }
    }

    pub fn is_pinned(&self, key: &K) -> bool {
        self.entries.get(key).is_some_and(|e| e.pins > 0)
    }

    pub fn pinned_count(&self) -> usize {
        self.entries.values().filter(|e| e.pins > 0).count()
    }

    /// Choose and remove the best evictable victim matching `can_evict`.
    /// Never evicts pinned entries or entries rejected by `can_evict`.
    pub fn evict_one(&mut self, mut can_evict: impl FnMut(K, &V) -> bool) -> Option<(K, V)> {
        let candidate = self
            .probationary
            .iter()
            .copied()
            .find(|k| self.entries.get(k).is_some_and(|e| e.pins == 0 && can_evict(*k, &e.value)))
            .or_else(|| {
                self.protected
                    .iter()
                    .copied()
                    .find(|k| self.entries.get(k).is_some_and(|e| e.pins == 0 && can_evict(*k, &e.value)))
            })?;
        let val = self.remove_unchecked(&candidate)?;
        self.evictions = self.evictions.saturating_add(1);
        Some((candidate, val))
    }

    pub fn clear(&mut self) {
        self.entries.clear();
        self.probationary.clear();
        self.protected.clear();
    }

    fn touch(&mut self, key: K) {
        self.clock = self.clock.wrapping_add(1);
        let Some(entry) = self.entries.get_mut(&key) else {
            return;
        };
        entry.last_touch = self.clock;
        match self.policy {
            EvictionPolicy::Lru => {
                self.probationary.retain(|k| *k != key);
                self.probationary.push_back(key);
            }
            EvictionPolicy::SegmentedLru => {
                if entry.segment == Segment::Probationary {
                    self.probationary.retain(|k| *k != key);
                    entry.segment = Segment::Protected;
                    self.protected.push_back(key);
                    let protected_cap = (self.capacity / 2).max(1);
                    while self.protected.len() > protected_cap {
                        if let Some(demoted) = self.protected.pop_front() {
                            if let Some(de) = self.entries.get_mut(&demoted) {
                                de.segment = Segment::Probationary;
                            }
                            self.probationary.push_back(demoted);
                        }
                    }
                } else {
                    self.protected.retain(|k| *k != key);
                    self.protected.push_back(key);
                }
            }
        }
    }
}
