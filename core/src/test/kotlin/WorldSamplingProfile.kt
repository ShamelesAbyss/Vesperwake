// SPDX-License-Identifier: Apache-2.0
import com.shamelessabyss.vesperwake.core.*
import java.lang.management.ManagementFactory
import java.io.File
import kotlin.math.floor
import kotlin.math.roundToInt

private data class WorldProfileStats(
    val tile:MutableList<Long> = mutableListOf(),
    val index:MutableList<Long> = mutableListOf(),
    val light:MutableList<Long> = mutableListOf(),
    val appearance:MutableList<Long> = mutableListOf(),
    val publish:MutableList<Long> = mutableListOf(),
    val whole:MutableList<Long> = mutableListOf(),
    val allocated:MutableList<Long> = mutableListOf(),
) {
    private fun percentiles(values:List<Long>):String {
        val sorted=values.sorted()
        fun at(q:Double)=sorted[((sorted.size-1)*q).toInt()]
        return "n=${sorted.size} p50=${at(.50)} p95=${at(.95)}"
    }
    fun print(label:String) {
        println("PROFILE $label tile_ns ${percentiles(tile)}")
        println("PROFILE $label raster_index_ns ${percentiles(index)}")
        println("PROFILE $label cave_light_ns ${percentiles(light)}")
        println("PROFILE $label ore_visibility_ns ${percentiles(appearance)}")
        println("PROFILE $label scene_publish_take_ns ${percentiles(publish)}")
        println("PROFILE $label whole_producer_ns ${percentiles(whole)}")
        println("PROFILE $label producer_alloc_bytes ${percentiles(allocated)}")
    }
}

private data class WorldProfileFrame(val packet:ByteArray,val expedition:ByteArray,val target:EidolithQaEditWitness.Target?)
private data class RasterSnapshot(val world:Sandbox,val epoch:Long,val left:Int,val top:Int,
                                  val cols:Int,val rows:Int,val cells:IntArray,val terrain:FrameTerrainRaster,
                                  val index:RasterIndex)

private fun runWorldProfile(outputDir:File,optimized:Boolean,measure:Boolean=true):WorldProfileStats {
    val stats=WorldProfileStats()
    val bean=ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
    val tid=Thread.currentThread().id
    var world=Sandbox.begin(8)
    val source=EidolithLiveSceneSource(companionRequired=true)
    val lightWindow=CaveLightWindow()
    val terrainWindow=FrameTerrainWindow()
    var request=EidolithLiveSceneSource.Request(1,1,1,1,192,128,8)
    check(source.bind(request))
    var previous:RasterSnapshot?=null
    var aimX=0.0;var aimY=1.0
    fun ray()=ToolRay.trace(world.x,world.y,aimX,aimY,1.0,world::tile)
    var saved=0
    var hiddenSubstitutions=0
    val frames=linkedMapOf<String,WorldProfileFrame>()

    fun capture(name:String,mode:Tile=Tile.AIR,walking:Boolean=false,shift:Double=0.0) {
        val allocationStart=bean.getThreadAllocatedBytes(tid)
        val wholeStart=System.nanoTime()
        val areaCols=28;val areaRows=20
        val camera=world.x+shift
        val left=floor(camera).toInt()-areaCols/2
        val top=floor(world.y).toInt()-areaRows/2

        var start=System.nanoTime()
        val prior=previous
        val sameRaster=prior!=null && prior.world===world && prior.epoch==world.terrainEpoch &&
            prior.left==left && prior.top==top && prior.cols==areaCols && prior.rows==areaRows
        val terrain:FrameTerrainRaster
        val cells:IntArray
        if(optimized) {
            terrain=terrainWindow.sample(world,left,top,areaCols,areaRows)
            cells=terrain.visibleCells()
        } else {
            cells=if(sameRaster) prior!!.cells else
                IntArray(areaCols*areaRows) { world.tile(left+it%areaCols,top+it/areaCols).ordinal }
            terrain=if(sameRaster) prior!!.terrain else
                FrameTerrainRaster(world,world.terrainEpoch,left,top,areaCols,areaRows,cells)
        }
        if(measure) stats.tile+=System.nanoTime()-start

        start=System.nanoTime()
        val rasterIndex=if(sameRaster) prior!!.index else RasterIndex.build(cells,areaCols,areaRows)
        if(measure) stats.index+=System.nanoTime()-start
        previous=RasterSnapshot(world,world.terrainEpoch,left,top,areaCols,areaRows,cells,terrain,rasterIndex)

        val emitters=emptyList<WispEmitter>()
        start=System.nanoTime()
        val light=lightWindow.sampleWithRaster(world,left,top,areaCols,areaRows,terrain,emitters)
        if(measure) stats.light+=System.nanoTime()-start

        start=System.nanoTime()
        val ore=ByteArray(cells.size)
        for(i in 0 until rasterIndex.oreCount) {
            val at=rasterIndex.oreIndex(i)
            ore[at]=OreVisibility.appearance(world,light,left+at%areaCols,top+at/areaCols)
        }
        val visibility=PrismaVisibilityMask(BooleanArray(cells.size) { i -> light.at(left+i%areaCols,top+i/areaCols)>0 })
        if(measure) stats.appearance+=System.nanoTime()-start

        val target=if(mode==Tile.AIR) ray().mine else ray().build
        val progress=target?.let { world.miningFractionAt(it.x,it.y) } ?: 0f
        val visual=ExpeditionVisual(light,StrataWindow().sample(world,left,areaCols),
            SurveyorAnimation.frame(world.clockTicks,walking,!world.isGrounded,progress>0,true),
            false,world.ownsMossboundPick,mode,mode!=Tile.AIR&&target!=null&&
                world.placementCheck(target.x,target.y,mode)==PlacementStatus.READY,progress,
            world.count(Tile.MOSS),world.count(Tile.EARTH),world.count(Tile.STONE),world.count(Tile.LUMEN))
        val editMode=if(target==null) null else if(mode==Tile.AIR) EidolithQaEditWitness.Mode.MINE else EidolithQaEditWitness.Mode.PLACE
        start=System.nanoTime()
        source.publish(request.viewport,left,top,areaCols,areaRows,cells,ore,visibility,
            world.x,world.y,camera,world.y,target?.x,target?.y,3,3,editMode,visual)
        val offered=checkNotNull(source.take(request)) { "no scene at $name" }
        if(measure) {
            stats.publish+=System.nanoTime()-start
            stats.whole+=System.nanoTime()-wholeStart
            stats.allocated+=bean.getThreadAllocatedBytes(tid)-allocationStart
        }
        val expedition=checkNotNull(offered.expedition)
        frames[name]=WorldProfileFrame(offered.packet,expedition,offered.editTarget)
        check(ore.indices.any { cells[it]==Tile.LUMEN.ordinal && ore[it]==OreVisibility.HIDDEN })
        // Proof work intentionally follows the timer/allocation snapshots above.
        val substituted=cells.copyOf()
        var hiddenOreCount=0
        for(i in cells.indices) if(cells[i]==Tile.LUMEN.ordinal && ore[i]==OreVisibility.HIDDEN) {
            substituted[i]=Tile.STONE.ordinal; hiddenOreCount++
        }
        if(hiddenOreCount>0) {
            hiddenSubstitutions+=hiddenOreCount
            val originX=(request.width/2.0+(left-camera)*request.pitch).roundToInt()
            val originY=(request.height/2.0+(top-world.y)*request.pitch).roundToInt()
            val originalPacket=checkNotNull(EidolithCanonicalWsiPacket().build(left,top,areaCols,areaRows,
                cells,ore,visibility,request.width,request.height,originX,originY,request.pitch))
            val substitutedPacket=checkNotNull(EidolithCanonicalWsiPacket().build(left,top,areaCols,areaRows,
                substituted,ore,visibility,request.width,request.height,originX,originY,request.pitch))
            check(originalPacket.contentEquals(substitutedPacket)) { "hidden Lumen substitution changed EWS1 at $name" }
        }
        File(outputDir,"$name.ews").writeBytes(offered.packet)
        File(outputDir,"$name.exp").writeBytes(expedition)
        saved++
    }

    fun tick(input:Input=Input()) { world.tick(input) }
    fun mine():Pair<ToolRay.Cell,Tile> {
        val target=checkNotNull(ray().mine)
        val tile=world.tile(target.x,target.y);val count=world.count(tile);val epoch=world.terrainEpoch
        repeat(world.requiredMiningTicks(tile)) { i ->
            if(i>0) tick()
            check(ray().mine==target)
            val result=world.workMine(target.x,target.y)
            if(i==world.requiredMiningTicks(tile)-1) check(result==MineResult.MINED)
            else check(result==MineResult.WORKING)
        }
        check(world.count(tile)==count+1 && world.terrainEpoch==epoch+1)
        return target to tile
    }

    repeat(20) { tick() }
    capture("00-surface")
    val seam=checkNotNull(ray().mine);check(seam.x==0)
    val (mined,tile)=mine()
    capture("01-seam-mined")
    check(frames.getValue("01-seam-mined").target?.let { it.x==mined.x&&it.y==mined.y } != true)
    val minedSave=world.encode()
    val reopened=Sandbox.decode(minedSave)
    check(reopened.seed==world.seed&&reopened.x==world.x&&reopened.y==world.y)
    check(reopened.tile(mined.x,mined.y)==Tile.AIR&&reopened.count(tile)==world.count(tile))
    world=reopened
    val place=world.placeWithResult(mined.x,mined.y,tile)
    check(place==PlacementResult.Placed)
    val placedStock=world.count(tile)
    check(world.placeWithResult(mined.x,mined.y,tile) is PlacementResult.Rejected)
    check(world.tile(mined.x,mined.y)==tile&&world.count(tile)==placedStock)
    capture("02-seam-placed",tile)

    val previousRequest=request
    request=EidolithLiveSceneSource.Request(1,1,2,1,160,112,10)
    check(source.bind(request)&&source.take(previousRequest)==null)
    capture("03-resized",tile,shift=.7)
    request=EidolithLiveSceneSource.Request(1,1,3,1,192,128,8)
    check(source.bind(request))
    repeat(4) { tick(Input(move=1)) }
    capture("04-walk",walking=true)
    tick(Input(jump=true));repeat(6) { tick() }
    capture("05-jump")
    repeat(64) { tick() };repeat(4) { tick(Input(move=-1)) }
    repeat(11) { i ->
        mine()
        repeat(22) { tick() }
        capture("06-shaft-${i.toString().padStart(2,'0')}")
    }
    repeat(45) { i ->
        tick(Input(move=1))
        if(i%9==8) capture("07-cave-${(i+1).toString().padStart(2,'0')}",walking=true)
    }
    repeat(22) { tick() }
    check(world.x>4&&world.y>21&&world.isGrounded)
    capture("08-chamber")
    check(hiddenSubstitutions>0)
    aimX=1.0;aimY=-.45
    val lamp=checkNotNull(ray().build)
    val lumen=world.count(Tile.LUMEN)
    capture("09-lumen-aim",Tile.LUMEN)
    check(world.placeWithResult(lamp.x,lamp.y,Tile.LUMEN)==PlacementResult.Placed)
    check(world.count(Tile.LUMEN)==lumen-1&&world.tile(lamp.x,lamp.y)==Tile.LUMEN)
    capture("10-lumen-placed",Tile.LUMEN)
    if(measure) stats.print(if(optimized) "optimized" else "baseline")
    println("ROUTE mode=${if(optimized) "optimized" else "baseline"}${if(measure) "" else "-warmup"} samples=$saved seed=8 frames=${frames.size} finalTicks=${world.clockTicks} revision=${frames.values.size} hiddenLumenMasked=PASS hiddenOreSubstitutionCells=$hiddenSubstitutions saveReopen=PASS mineReceipt=PASS placeReceipt=PASS resize=PASS")
    return stats
}

fun main(args:Array<String>) {
    val root=File(args.singleOrNull() ?: "build/world-sampling-profile")
    val baseline=File(root,"baseline").apply { mkdirs() }
    val optimized=File(root,"optimized").apply { mkdirs() }
    runWorldProfile(File(root,"warmup-optimized").apply { mkdirs() },true,false)
    runWorldProfile(File(root,"warmup-baseline").apply { mkdirs() },false,false)
    runWorldProfile(baseline,false)
    runWorldProfile(optimized,true)
    val before=baseline.listFiles()!!.filter { it.extension in setOf("ews","exp") }.associateBy { it.name }
    val after=optimized.listFiles()!!.filter { it.extension in setOf("ews","exp") }.associateBy { it.name }
    check(before.keys==after.keys && before.isNotEmpty()) { "route capture set differs" }
    for(name in before.keys) check(before.getValue(name).readBytes().contentEquals(after.getValue(name).readBytes())) {
        "producer byte mismatch at $name"
    }
    println("ROUTE_BYTE_PARITY_PASS captures=${before.size/2} EWS1+Expedition=exact hiddenOreSubstitution=PASS")
}
