use eidolith::{genesis::Size,vesper_world::VesperWorld,worldforge::WorldKey};
#[test]
fn exercise_native_envelopes(){
 for version in [1,2]{
  for seed in [8,40101,40202,40303,-197] {
   let key=WorldKey{id:[6;16],size:Size::Tiny,seed};
   let mut w=VesperWorld::begin_continental_versioned(key,version,91).unwrap();
   for _ in 0..60{w.step_tick(0.,false);}
   for action in [120,121,122,123] {
    let f=w.roots_frame(1);
    assert!(w.roots_use(91,f[1] as u32,action),"seed {seed} {version} {action} {f:?}");
    let b=w.encode_save();
    assert_eq!(b[5],3);
    assert_eq!(u16::from_be_bytes(b[6..8].try_into().unwrap()),version);
    w=VesperWorld::decode_save(&b,91).unwrap();
    assert_eq!(w.encode_save(),b);
    assert_eq!(w.terrain_version(),version);
   }
   w.flint=2; w.iron=3; w.copper=7; w.tool_tier=2;
   w.wild.history=Some(eidolith::cataclysm::History::new(eidolith::wild::identity(key),eidolith::cataclysm::Difficulty::Medium,eidolith::cataclysm::Blight::GildedRot));
   w.wild.tools=1;
   let b=w.encode_save();
   assert_eq!(&b[42..46],&5u32.to_be_bytes());
   assert_eq!(b[5],3);
   let r=VesperWorld::decode_save(&b,91).unwrap();
   assert_eq!((r.flint,r.iron,r.copper,r.tool_tier,r.roots_frame(1)[9],r.wild.tools),(2,3,7,2,1,1));
   assert_eq!(r.encode_save(),b);
   println!("CRAFT through VPC1-v3 seed {seed} terrain {version} at {} {} axe {}",w.x,w.y,w.roots_frame(1)[9]);
  }
 }
}
