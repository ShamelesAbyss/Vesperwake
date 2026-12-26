//! Explicit bounded blight residency independent of render residency and saves.
use super::{index, Blight, Chunk, Field, Ground, History, Identity, AREA, CHUNK_SIDE};
use crate::chunk::MAX_RESIDENT;
use std::collections::BTreeMap;

type Key = (i32, i32); // y, x
type GroundSnapshot = BTreeMap<Key, Box<[Option<Ground>; AREA]>>;
fn key(c: Chunk) -> Key { (c.y, c.x) }

#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum FrontierError {
    InvalidLimit, OutOfWorld, WrongIdentity, FutureEpoch, Duplicate, Capacity,
    Busy, NoEpoch, NoResidents, GroundUnavailable { x: i32, y: i32 },
    EpochExhausted, InvalidBudget,
}
#[derive(Clone, Copy, Debug, Eq, PartialEq)]
pub enum EpochProgress {
    Pending { from_epoch: u64, prepared: usize, total: usize },
    Published { epoch: u64, chunks: usize },
}

#[derive(Debug)]
struct EpochJob {
    history: History,
    wind_east: bool,
    ground: GroundSnapshot,
    order: Vec<Key>,
    ready: BTreeMap<Key, Field>,
}

/// Sole owner of each explicitly admitted live field. The host owns what
/// stays dormant and handles saving, clock scheduling and terrain custody.
#[derive(Debug)]
pub struct ResidentFrontier {
    id: Identity,
    kind: Blight,
    epoch: u64,
    limit: usize,
    fields: BTreeMap<Key, Field>,
    job: Option<EpochJob>,
}

impl ResidentFrontier {
    pub fn new(history: &History, epoch: u64, limit: usize) -> Result<Self, FrontierError> {
        if !(1..=MAX_RESIDENT).contains(&limit) { return Err(FrontierError::InvalidLimit); }
        Ok(Self { id: history.identity(), kind: history.blight(), epoch, limit,
                  fields: BTreeMap::new(), job: None })
    }
    pub fn epoch(&self) -> u64 { self.epoch }
    pub fn len(&self) -> usize { self.fields.len() }
    pub fn is_empty(&self) -> bool { self.fields.is_empty() }
    pub fn field(&self, chunk: Chunk) -> Option<&Field> { self.fields.get(&key(chunk)) }
    pub fn level(&self, x: i32, y: i32) -> Option<u8> {
        if !self.id.world.contains(x, y) { return None; }
        self.field(Chunk::from_world(x, y))?.level(x, y)
    }

    /// Admission consumes a field only on success. Earlier dormant fields
    /// resume frozen; no wall-time estimates or invisible extrapolation.
    pub fn admit(&mut self, field: Field) -> Result<(), (FrontierError, Box<Field>)> {
        let k = key(field.key);
        let error = if self.job.is_some() { Some(FrontierError::Busy) }
            else if field.id != self.id || field.kind != self.kind { Some(FrontierError::WrongIdentity) }
            else if self.fields.contains_key(&k) { Some(FrontierError::Duplicate) }
            else if self.len() == self.limit { Some(FrontierError::Capacity) }
            else if field.epoch > self.epoch { Some(FrontierError::FutureEpoch) }
            else { None };
        if let Some(error) = error { return Err((error, Box::new(field))); }
        self.fields.insert(k, field.resume(self.epoch).expect("validated epoch"));
        Ok(())
    }
    pub fn evict(&mut self, chunk: Chunk) -> Result<Option<Field>, FrontierError> {
        if self.job.is_some() { return Err(FrontierError::Busy); }
        Ok(self.fields.remove(&key(chunk)))
    }
    pub fn plant(&mut self, x: i32, y: i32, ground: Ground) -> Result<bool, FrontierError> {
        if self.job.is_some() { return Err(FrontierError::Busy); }
        if !self.id.world.contains(x, y) { return Err(FrontierError::OutOfWorld); }
        Ok(self.fields.get_mut(&key(Chunk::from_world(x, y)))
            .map_or(false, |field| field.plant(x, y, ground)))
    }

    /// Terrain is sampled once per resident in-world tile. A partial load
    /// rejects the whole setup without mutating committed state.
    /// This O(residency × area) capture is not covered by the later batch budget.
    pub fn begin(&mut self, history: &History, wind_east: bool,
                 mut tile: impl FnMut(i32, i32) -> Option<Ground>) -> Result<(), FrontierError> {
        if self.job.is_some() { return Err(FrontierError::Busy); }
        if history.identity() != self.id || history.blight() != self.kind {
            return Err(FrontierError::WrongIdentity);
        }
        if self.epoch == u64::MAX { return Err(FrontierError::EpochExhausted); }
        if self.is_empty() { return Err(FrontierError::NoResidents); }
        let mut ground = BTreeMap::new();
        for (&k, field) in &self.fields {
            let mut cells = Box::new([None; AREA]);
            for (i, value) in cells.iter_mut().enumerate() {
                let x = field.key.x * CHUNK_SIDE + i as i32 % CHUNK_SIDE;
                let y = field.key.y * CHUNK_SIDE + i as i32 / CHUNK_SIDE;
                if self.id.world.contains(x, y) {
                    *value = Some(tile(x, y).ok_or(FrontierError::GroundUnavailable { x, y })?);
                }
            }
            ground.insert(k, cells);
        }
        self.job = Some(EpochJob { history: history.clone(), wind_east, ground,
                                  order: self.fields.keys().copied().collect(), ready: BTreeMap::new() });
        Ok(())
    }

    /// The old epoch remains intact after cancellation.
    pub fn cancel(&mut self) -> bool { self.job.take().is_some() }

    /// All chunks read the old epoch. A missing neighbor is closed. Publish
    /// only after the last budget slice, regardless of render pacing.
    pub fn advance_budget(&mut self, max_chunks: usize) -> Result<EpochProgress, FrontierError> {
        if max_chunks == 0 || max_chunks > MAX_RESIDENT { return Err(FrontierError::InvalidBudget); }
        let job = self.job.as_mut().ok_or(FrontierError::NoEpoch)?;
        let end = (job.ready.len() + max_chunks).min(job.order.len());
        for &k in &job.order[job.ready.len()..end] {
            let field = &self.fields[&k];
            let next = field.advance(&job.history, job.wind_east,
                |x,y| job.ground.get(&key(Chunk::from_world(x, y))).and_then(|g| g[index(x, y)]),
                |x,y| self.fields.get(&key(Chunk::from_world(x, y)))
                                      .and_then(|other| field.compatible_level(other, x, y)),
            ).expect("identity and next epoch prevalidated");
            job.ready.insert(k, next);
        }
        if end != job.order.len() {
            return Ok(EpochProgress::Pending { from_epoch: self.epoch, prepared: end, total: job.order.len() });
        }
        let ready = self.job.take().expect("active work").ready;
        self.epoch += 1;
        self.fields = ready;
        Ok(EpochProgress::Published { epoch: self.epoch, chunks: self.fields.len() })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{cataclysm::{Difficulty, Identity}, cataclysm::frontier::Ward, genesis::{Matter, Size, World}};
    const WEST: Chunk = Chunk { x: -1, y: 80 };
    const EAST: Chunk = Chunk { x: 0, y: 80 };
    const REMOTE: Chunk = Chunk { x: 2047, y: 127 };
    const Y: i32 = 80 * CHUNK_SIDE;

    fn history(slot_id: u128) -> History {
        History::new(Identity { world: World { size: Size::Titanic, seed: -115 }, slot_id },
                     Difficulty::Medium, Blight::Nullbloom)
    }
    fn stone() -> Ground {
        Ground { material: Matter::Stone, protected: false, damp: false, ward: Ward::None }
    }
    fn make(h: &History, keys: &[Chunk]) -> ResidentFrontier {
        let mut f=ResidentFrontier::new(h,0,keys.len()).unwrap();
        for &c in keys {
            f.admit(Field::empty(h,c).unwrap()).unwrap();
        }
        for dy in 0..32 {
            assert_eq!(f.plant(-1,Y+dy,stone()),Ok(true));
        }
        f
    }

    #[test]
    fn real_titanic_border_is_synchronous_deterministic_and_camera_free() {
        let h=history(42);
        let mut sliced=make(&h,&[REMOTE,EAST,WEST]);
        let mut instant=make(&h,&[WEST,EAST,REMOTE]);
        let mut closed=make(&h,&[WEST]);
        for r in [&mut sliced,&mut instant] {
            assert_eq!(r.plant(65_535,4095,stone()),Ok(true));
        }
        for tick in 0..12 {
            let mut sampled=0;
            let old:Vec<_>=[WEST,EAST,REMOTE].iter().map(|&c| sliced.field(c).unwrap().encode()).collect();
            sliced.begin(&h,false,|_,_|{sampled+=1;Some(stone())}).unwrap();
            assert_eq!(sampled,3*AREA);
            instant.begin(&h,false,|_,_|Some(stone())).unwrap();
            closed.begin(&h,false,|_,_|Some(stone())).unwrap();
            assert_eq!(sliced.advance_budget(1),Ok(EpochProgress::Pending{from_epoch:tick,prepared:1,total:3}));
            assert_eq!(sliced.advance_budget(1),Ok(EpochProgress::Pending{from_epoch:tick,prepared:2,total:3}));
            for (i,&c) in [WEST,EAST,REMOTE].iter().enumerate(){
                assert_eq!(sliced.field(c).unwrap().encode(),old[i]);
            }
            assert_eq!(sliced.advance_budget(1),Ok(EpochProgress::Published{epoch:tick+1,chunks:3}));
            assert_eq!(instant.advance_budget(3),Ok(EpochProgress::Published{epoch:tick+1,chunks:3}));
            assert_eq!(closed.advance_budget(1),Ok(EpochProgress::Published{epoch:tick+1,chunks:1}));
            for c in [WEST,EAST,REMOTE]{
                assert_eq!(sliced.field(c),instant.field(c));
            }
            assert_eq!(closed.level(0,Y),None);
            if tick==0 {
                // First source ages from 1 to 2; that newly aged source
                // cannot propagate to EAST inside the same epoch.
                assert!((0..32).all(|dy| sliced.level(0,Y+dy)==Some(0)));
            }
        }
        assert!((0..32).any(|dy| sliced.level(0,Y+dy).unwrap()>0));
        assert_eq!(sliced.level(65_535,4095),Some(13));
        assert_eq!(sliced.level(65_536,4095),None);
    }

    #[test]
    fn missing_ground_and_cancel_leave_the_committed_generation_untouched(){
        let h=history(8);
        let mut f=make(&h,&[WEST,EAST]);
        let initial=f.field(WEST).unwrap().encode();
        assert_eq!(f.begin(&h,false,|x,y| ((x,y)!=(0,Y)).then_some(stone())),
            Err(FrontierError::GroundUnavailable{x:0,y:Y}));
        assert_eq!(f.advance_budget(1),Err(FrontierError::NoEpoch));
        f.begin(&h,false,|_,_|Some(stone())).unwrap();
        assert_eq!(f.advance_budget(0),Err(FrontierError::InvalidBudget));
        f.advance_budget(1).unwrap();
        assert_eq!(f.evict(WEST),Err(FrontierError::Busy));
        assert_eq!(f.plant(-2,Y,stone()),Err(FrontierError::Busy));
        assert!(f.cancel());
        assert!(!f.cancel());
        assert_eq!(f.field(WEST).unwrap().encode(),initial);
        assert_eq!(f.epoch(),0);
    }

    #[test]
    fn dormant_checkpoint_freezes_and_admission_rejects_wrong_world_future_and_capacity(){
        let h=history(8); let other=history(9);
        let mut f=make(&h,&[WEST,EAST]);
        assert_eq!(f.admit(Field::empty(&other,REMOTE).unwrap()).unwrap_err().0,FrontierError::WrongIdentity);
        assert_eq!(f.admit(Field::empty(&h,WEST).unwrap()).unwrap_err().0,FrontierError::Duplicate);
        assert_eq!(f.admit(Field::empty(&h,REMOTE).unwrap()).unwrap_err().0,FrontierError::Capacity);
        let dormant=f.evict(WEST).unwrap().unwrap();
        for _ in 0..4 {
            f.begin(&h,false,|_,_|Some(stone())).unwrap();
            f.advance_budget(2).unwrap();
        }
        let future=Field::empty(&h,WEST).unwrap().resume(5).unwrap();
        assert_eq!(f.admit(future).unwrap_err().0,FrontierError::FutureEpoch);
        let recovered=Field::decode(&h,WEST,&dormant.encode()).unwrap();
        f.admit(recovered).unwrap();
        assert_eq!(f.level(-1,Y),Some(1));
        f.begin(&h,false,|_,_|Some(stone())).unwrap();
        f.advance_budget(2).unwrap();
        assert_eq!(f.level(-1,Y),Some(2));
        assert_eq!(f.epoch(),5);
    }

    #[test]
    fn max_resident_sparse_titanic_tick_captures_only_admitted_cells() {
        let h = history(99);
        let mut f = ResidentFrontier::new(&h, 0, MAX_RESIDENT).unwrap();
        for i in 0..MAX_RESIDENT {
            let c = Chunk { x: -2048 + 31 * i as i32, y: i as i32 };
            f.admit(Field::empty(&h, c).unwrap()).unwrap();
        }
        let mut count = 0;
        f.begin(&h, true, |_, _| { count += 1; Some(stone()) }).unwrap();
        assert_eq!(count, MAX_RESIDENT * AREA);
        for prepared in (16..MAX_RESIDENT).step_by(16) {
            assert_eq!(f.advance_budget(16), Ok(EpochProgress::Pending {
                from_epoch: 0, prepared, total: MAX_RESIDENT,
            }));
            assert_eq!(f.epoch(), 0);
        }
        assert_eq!(f.advance_budget(16), Ok(EpochProgress::Published {
            epoch: 1, chunks: MAX_RESIDENT,
        }));
    }

    #[test]
    fn unloaded_empty_and_exhausted_epochs_fail_without_ground_reads(){
        let h=history(8);
        assert_eq!(ResidentFrontier::new(&h,0,0).unwrap_err(),FrontierError::InvalidLimit);
        assert_eq!(ResidentFrontier::new(&h,0,MAX_RESIDENT+1).unwrap_err(),FrontierError::InvalidLimit);
        let mut f=ResidentFrontier::new(&h,0,1).unwrap();
        assert_eq!(f.begin(&h,false,|_,_|panic!("no ground reads")),Err(FrontierError::NoResidents));
        let mut saturated=ResidentFrontier::new(&h,u64::MAX,1).unwrap();
        saturated.admit(Field::empty(&h,WEST).unwrap()).unwrap();
        assert_eq!(saturated.begin(&h,false,|_,_|panic!("no ground reads")),Err(FrontierError::EpochExhausted));
    }
}
