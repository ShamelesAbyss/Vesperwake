use eidolith::chunk::{Chunk, Viewport, CHUNK_SIDE};
use eidolith::genesis::{Size, World};
use eidolith::worldforge::{
    scheduling::{CompletionError, Error, Priority, Scheduler},
    WorldKey,
};

fn world(id: u8) -> WorldKey {
    WorldKey { id: [id; 16], seed: -29, size: Size::Tiny }
}

fn view(left: i32, top: i32, right: i32, bottom: i32) -> Viewport {
    Viewport { left, top, right, bottom }
}

#[test]
fn visible_then_prefetch_are_budgeted_and_deterministically_ordered() {
    let mut s = Scheduler::new(1, 4).unwrap();
    s.retarget(world(1), view(-32, 64, 31, 95)).unwrap();
    assert!(s.dispatch(0, &[]).unwrap().is_empty());
    let first = s.dispatch(1, &[]).unwrap();
    assert_eq!(first.len(), 1);
    assert_eq!(first[0].priority(), Priority::Visible);
    assert_eq!(first[0].chunk(), Chunk { x: -1, y: 2 });
    let rest = s.dispatch(99, &[]).unwrap();
    assert_eq!(rest.len(), 3);
    assert_eq!(rest[0].priority(), Priority::Visible);
    assert_eq!(rest[0].chunk(), Chunk { x: 0, y: 2 });
    assert!(rest[1..].iter().all(|job| job.priority() == Priority::Prefetch));
    assert!(s.dispatch(99, &[]).unwrap().is_empty());

    let direct = World { seed: -29, size: Size::Tiny };
    // Completion order need not equal issue order; pure base cells are invariant.
    for job in rest.into_iter().chain(first).rev() {
        let prepared = s.finish(job.prepare().unwrap()).ok().unwrap();
        assert_eq!(*prepared.into_cells(), direct.generate(job.chunk()).unwrap());
    }
    assert_eq!(s.in_flight(), 0);
    let a = Chunk { x: 0, y: 2 };
    let b = Chunk { x: -1, y: 2 };
    let ordered = s.dispatch(4, &[a, b]).unwrap();
    for job in &ordered {
        s.abandon(*job).unwrap();
    }
    let swapped = s.dispatch(4, &[b, a]).unwrap();
    assert_eq!(ordered.iter().map(|j| j.chunk()).collect::<Vec<_>>(),
        swapped.iter().map(|j| j.chunk()).collect::<Vec<_>>());
}

#[test]
fn same_seed_world_and_view_epoch_reject_delayed_work_and_bound_backlog() {
    let mut s = Scheduler::new(0, 1).unwrap();
    let v = view(0, 63, 0, 63);
    s.retarget(world(1), v).unwrap();
    let old = s.dispatch(1, &[]).unwrap()[0];
    let payload = old.prepare().unwrap();
    s.retarget(world(2), v).unwrap();
    assert!(!s.is_current(old));
    assert_eq!(s.in_flight(), 1);
    assert!(s.dispatch(1000, &[]).unwrap().is_empty());
    assert_eq!(s.finish(payload).err(), Some(CompletionError::Stale));
    let second = s.dispatch(1, &[]).unwrap()[0];
    assert_eq!(second.world(), world(2));
    assert!(s.is_current(second));

    // Moving inside one chunk doesn't invalidate it; moving away and back does.
    s.retarget(world(2), view(12, 58, 14, 60)).unwrap();
    assert!(s.is_current(second));
    s.retarget(world(2), view(0, 64, 0, 64)).unwrap();
    s.retarget(world(2), v).unwrap();
    assert_eq!(s.abandon(second), Err(CompletionError::Stale));
    assert_eq!(s.abandon(second), Err(CompletionError::ForeignOrDuplicate));
    let returned = s.dispatch(1, &[]).unwrap()[0];
    assert_ne!(returned, second);
    assert_eq!(returned.chunk(), second.chunk());
}

#[test]
fn ocean_edge_clips_invalid_chunks_and_foreign_results_cannot_publish() {
    let mut a = Scheduler::new(2, 8).unwrap();
    let mut b = Scheduler::new(2, 8).unwrap();
    let key = world(2);
    let (width, _) = key.size.dimensions();
    let x = -width / 2;
    let viewport = view(x, 0, x + 2, 2);
    a.retarget(key, viewport).unwrap();
    b.retarget(key, viewport).unwrap();
    let jobs = a.dispatch(8, &[]).unwrap();
    assert!(jobs.iter().all(|j| j.chunk().x * CHUNK_SIDE >= x && j.chunk().y >= 0));
    let foreign = jobs[0];
    let own = b.dispatch(1, &[]).unwrap()[0];
    assert_eq!(own.chunk(), foreign.chunk());
    assert_eq!(b.finish(foreign.prepare().unwrap()).err(), Some(CompletionError::ForeignOrDuplicate));
    assert!(b.is_current(own));

    assert_eq!(b.retarget(key, view(x - 1, 0, x, 1)), Err(Error::InvalidTarget));
    assert!(b.is_current(own));
    assert_eq!(b.dispatch(1, &[Chunk { x: i32::MAX, y: 1 }]), Err(Error::InvalidResidency));
    assert!(b.is_current(own));
    assert!(b.finish(own.prepare().unwrap()).is_ok());
    assert_eq!(b.finish(own.prepare().unwrap()).err(), Some(CompletionError::ForeignOrDuplicate));
}

#[test]
fn owner_publishes_continental_worker_results_without_losing_edits() {
    use eidolith::worldforge::{Profile, WorldSession};
    use eidolith::genesis::Matter;
    let key = WorldKey { id: [11; 16], seed: -17, size: Size::Tiny };
    let mut source = WorldSession::new_with_profile(key, 1, 32, Profile::Continental).unwrap();
    let y = source.surface(0).unwrap();
    let view = Viewport { left: 0, top: y, right: 0, bottom: y };
    assert_eq!(source.advance(view, 1), Some(true));
    source.edit(0, y, Matter::Air).unwrap();
    let saved = source.snapshot();
    let mut restored =
        WorldSession::reopen_with_profile(key, 1, 32, Profile::Continental, &saved).unwrap();

    let mut scheduler = Scheduler::new(0, 2).unwrap();
    scheduler.retarget(key, view).unwrap();
    let old = scheduler.dispatch(1, &[]).unwrap()[0];
    scheduler.retarget_with_profile(key, Profile::Continental, view).unwrap();
    let current = scheduler.dispatch(1, &[]).unwrap()[0];
    let worker = std::thread::spawn(move || current.prepare().unwrap());
    assert_eq!(
        restored.publish_prepared(&mut scheduler, old.prepare().unwrap()),
        Err(CompletionError::Stale)
    );
    assert!(restored.publish_prepared(&mut scheduler, worker.join().unwrap()).unwrap());
    assert_eq!(restored.sample(0, y).unwrap().cell.matter, Matter::Air);
    assert_eq!(restored.resident_keys().count(), 1);
    assert_eq!(restored.snapshot(), saved);
}
