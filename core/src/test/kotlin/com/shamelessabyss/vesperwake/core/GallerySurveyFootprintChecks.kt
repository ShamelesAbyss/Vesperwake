package com.shamelessabyss.vesperwake.core

/** Preview-only footprint gate; existing V1 samples and field saves do not move. */
fun checkGallerySurveyFootprint() {
    val tiny=LivingWorldDescriptor.Size.TINY
    val small=LivingWorldDescriptor.Size.SMALL
    val medium=LivingWorldDescriptor.Size.MEDIUM
    fun plan(size:LivingWorldDescriptor.Size,seed:Long,enabled:Boolean=true)=
        LivingWorldPlan(LivingWorldDescriptor(size,seed),galleryVersion=if(enabled) 1 else null)
    fun read(seed:Long,size:LivingWorldDescriptor.Size,x:Int):Pair<GalleryEntranceSurvey.Preview,Int> {
        val p=plan(size,seed)
        var reads=0
        val r=GalleryEntranceSurvey.inspectPreview(RegionCaves(RegionBlueprint(seed)),size,x){cx,cy->
            check(size.containsCell(cx,cy));reads++
            check(reads<=41*33+9)
            p.tile(cx,cy).stratum
        }
        check(p.surveyGallery(x)==r)
        return r to reads
    }
    val outside=GalleryEntranceSurvey.Preview.OutsideFootprint
    check(plan(tiny,3,false).surveyGallery(96)==GalleryEntranceSurvey.Preview.Disabled)
    check(plan(tiny,3,false).surveyGallery(Int.MAX_VALUE)==outside)
    check(read(3,tiny,256)==outside to 0)
    // Requested column is inside, but its west edge district's intended entrance is outside Tiny.
    check(tiny.containsCell(-250,0) && read(42,tiny,-250)==outside to 0)
    // Both request and mouth are inside Small; the requested full westward study would cross its crop.
    check(small.containsCell(-512,0) && small.containsCell(-493,0) && read(1,small,-512)==outside to 0)
    val noMouth=read(42,tiny,-130)
    check(noMouth==GalleryEntranceSurvey.Preview.Surveyed(GalleryEntranceSurvey.Report(GalleryEntranceSurvey.Status.NO_MOUTH)) to 0)
    val legacy=Sandbox.begin(3)
    val legacyBytes=legacy.encode()
    for((seed,size,x) in listOf(Triple(3L,tiny,96),Triple(42L,medium,-264))) {
        val (actual,reads)=read(seed,size,x)
        val old=GalleryEntranceSurvey.inspect(RegionCaves(RegionBlueprint(seed)),x)
        check(reads==1356 && actual==GalleryEntranceSurvey.Preview.Surveyed(old))
        check(old.status==GalleryEntranceSurvey.Status.GEOMETRIC_RETURN &&
            old.assessed in 1..GalleryEntranceSurvey.MAX_TARGETS && old.witness?.returnLeg?.last()==old.start)
    }
    val west=(plan(tiny,3).surveyGallery(96) as GalleryEntranceSurvey.Preview.Surveyed).report
    check(west.start==TrailAccessWitness.Cell(180,4) && west.ore==TrailAccessWitness.Cell(143,24))
    check(west.witness?.outbound?.size==38 && west.witness?.returnLeg?.size==38)
    var disabledReads=0
    check(GalleryEntranceSurvey.inspectPreview(null,tiny,96){_,_->disabledReads++;error("disabled sample")}==GalleryEntranceSurvey.Preview.Disabled)
    check(disabledReads==0)
    check(legacy.encode().contentEquals(legacyBytes))
    println("GALLERY_FOOTPRINT_PASS: Tiny and Medium V1 witnesses exact (1356 reads each); request, mouth, and crop negatives zero reads; legacy bytes unchanged")
}

