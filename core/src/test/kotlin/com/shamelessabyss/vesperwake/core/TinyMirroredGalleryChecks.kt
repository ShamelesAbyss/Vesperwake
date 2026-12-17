package com.shamelessabyss.vesperwake.core
fun checkTinyMirroredGalleryReturn(){
    val air=RegionBlueprint.Stratum.AIR
    val ore=RegionBlueprint.Stratum.LUMEN_POCKET
    val size=LivingWorldDescriptor.Size.TINY;val seed=3L
    val blueprint=RegionBlueprint(seed)
    val caves=RegionCaves(blueprint)
    val plan=LivingWorldPlan(LivingWorldDescriptor(size,seed),galleryVersion=1)
    val found=GalleryEntranceSurvey.inspect(caves,96)
    val box=checkNotNull(found.box);val start=checkNotNull(found.start);val target=checkNotNull(found.ore)
    check(caves.mouthAt(96)==RegionCaves.Mouth(179,-1))
    check(box==TrailAccessWitness.Box(142,0,41,33) && start==TrailAccessWitness.Cell(180,4))
    check(target==TrailAccessWitness.Cell(143,24) && found.assessed==1 && found.exposed==1)
    fun approved(b:TrailAccessWitness.Box):Boolean =
        size.containsCell(b.left,b.top) && size.containsCell(b.left+b.width-1,b.top+b.height-1)
    check(approved(box))
    val requestedOutside=GalleryEntranceSurvey.inspect(RegionCaves(RegionBlueprint(42)), -250)
    check(size.containsCell(-250,0) && requestedOutside.start==TrailAccessWitness.Cell(-277,13))
    check(!approved(checkNotNull(requestedOutside.box)))
    var reads=0
    val legacy=Sandbox.begin(3)
    val old=legacy.encode()
    val cells=Array(box.width*box.height){i->
        val x=box.left+i%box.width;val y=box.top+i/box.width
        check(size.containsCell(x,y));reads++
        plan.tile(x,y).stratum.also{check(it==caves.stratum(x,y))}
    }
    fun inside(x:Int,y:Int)=x in box.left until box.left+box.width && y in box.top until box.top+box.height
    fun at(x:Int,y:Int):RegionBlueprint.Stratum {
        check(inside(x,y))
        return cells[(y-box.top)*box.width+x-box.left]
    }
    val direct=TrailAccessWitness.assess(box,start,target,TrailAccessWitness.Profile.SHORT_STEP,::at)
    check(direct==found.witness && direct.verdict==TrailAccessWitness.Verdict.GEOMETRIC_ROUND_TRIP)
    fun pair(x:Int,y:Int)=inside(x,y) && inside(x,y-1) && at(x,y)==air && at(x,y-1)==air
    fun stand(c:TrailAccessWitness.Cell)=pair(c.x,c.y) && inside(c.x,c.y+1) && at(c.x,c.y+1)!=air
    fun leg(points:List<TrailAccessWitness.Cell>){
        check(points.size==38 && points.all(::stand))
        for((a,b) in points.zipWithNext()){
            check(kotlin.math.abs(a.x-b.x)==1 && b.y-a.y in -1..3)
            val asc=b.y<a.y
            check((minOf(a.y,b.y)..maxOf(a.y,b.y)).all{pair(if(asc)a.x else b.x,it)})
        }
    }
    leg(direct.outbound);leg(direct.returnLeg)
    val face=direct.outbound.last()
    check(direct.outbound.first()==start && direct.returnLeg.first()==face && direct.returnLeg.last()==start)
    check(at(target.x,target.y)==ore &&
       kotlin.math.abs(target.x-face.x)+minOf(kotlin.math.abs(target.y-face.y),kotlin.math.abs(target.y-(face.y-1)))==1)
    check(direct.outbound==direct.returnLeg.asReversed())
    check(direct.outbound.zipWithNext().maxOf { (a,b)->kotlin.math.abs(a.y-b.y)}==1)
    val strict=TrailAccessWitness.assess(box,start,target,TrailAccessWitness.Profile.LEVEL_ONLY,::at)
    check(strict.verdict==TrailAccessWitness.Verdict.NO_OUTBOUND)
    check(reads==1353 && legacy.encode().contentEquals(old))
    fun sha(bytes:ByteArray)=java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}
    check(sha(ByteArray(cells.size){cells[it].ordinal.toByte()})=="8bc26cfff5fed8e388eaaddf70b980a88ef428ccb4fab1994c9c29712e25e0c9")
    check(sha(old)=="a57b559f666dd3a74633f78d3361f140d67cfcb780b98a09f1c75686fafa437a")
    println("LIVING_TINY_MIRRORED_RETURN: seed=3 start=$start face=$face ore=$target; ${direct.outbound.size-1} steps each way, max rise/drop 1, cells=$reads; level-only negative, Tiny external anchor refused; legacy unchanged")
}

