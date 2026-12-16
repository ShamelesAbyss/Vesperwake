package com.shamelessabyss.vesperwake.core

fun main() {
    val base=RegionBlueprint(42)
    val caves=RegionCaves(base)
    val positive=GalleryEntranceSurvey.inspect(caves,-264)
    check(RegionCaves.VERSION==1 && GalleryEntranceSurvey.VERSION==1)
    check(caves.mouthAt(-264)==RegionCaves.Mouth(-276,1))
    val start=TrailAccessWitness.Cell(-277,13)
    val box=TrailAccessWitness.Box(-279,9,41,33)
    check(positive.status==GalleryEntranceSurvey.Status.GEOMETRIC_RETURN && positive.start==start && positive.box==box) {
        positive
    }
    val exact=TrailAccessWitness.Cell(-240,33)
    val known=TrailAccessWitness.assess(box,start,exact,TrailAccessWitness.Profile.SHORT_STEP,caves::stratum)
    check(known.verdict==TrailAccessWitness.Verdict.GEOMETRIC_ROUND_TRIP)
    val old=TrailAccessWitness.assess(TrailAccessWitness.Box(-276,11,41,33),TrailAccessWitness.Cell(-264,15),
        exact,TrailAccessWitness.Profile.SHORT_STEP,caves::stratum)
    check(old.verdict==TrailAccessWitness.Verdict.OUTBOUND_ONLY)
    check(positive.assessed in 1..GalleryEntranceSurvey.MAX_TARGETS)
    check(positive.witness?.returnLeg?.last()==start)
    check(GalleryEntranceSurvey.inspect(caves,-130).status==GalleryEntranceSurvey.Status.NO_MOUTH)
    val ref=TrailAccessWitness.Cell(0,16)
    check(GalleryEntranceSurvey.orientedBox(ref,1).left==-2)
    check(GalleryEntranceSurvey.orientedBox(ref,-1).left==-38)
    check(GalleryEntranceSurvey.orientedBox(TrailAccessWitness.Cell(RegionBlueprint.MIN_X,RegionBlueprint.MIN_Y),1).left==
        RegionBlueprint.MIN_X)
    var compared=0
    for(seed in listOf(42L,0L,-1L,Long.MIN_VALUE,Long.MAX_VALUE)) {
        val ground=RegionBlueprint(seed)
        val revised=RegionCaves(ground)
        val previous=RegionCavesV1Reference(ground)
        for(x in -520..520) for(y in 0..64) {
            check(revised.stratum(x,y)==previous.stratum(x,y))
            compared++
        }
    }
    checkTinyMirroredGalleryReturn()
    checkGallerySurveyFootprint()
    println("ENTRANCE_POLICY_PASS: $compared unchanged V1 cells; intended entrance returns, inland approach still one-way")
}
