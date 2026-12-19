// SPDX-License-Identifier: Apache-2.0
import com.shamelessabyss.vesperwake.core.*
import java.io.File
import kotlin.math.floor

fun main(args:Array<String>) {
    val dir=File(args.single()).apply { mkdirs() }
    val world=Sandbox.begin(8)
    val source=EidolithLiveSceneSource()
    val oracle=EidolithLiveSceneSource()
    var q=EidolithLiveSceneSource.Request(1,1,1,1,192,128,8)
    check(source.bind(q))
    var aimX=0.0
    var aimY=1.0
    fun ray()=ToolRay.trace(world.x,world.y,aimX,aimY,1.0,world::tile)
    fun shot(name:String, mode:Tile=Tile.AIR, walking:Boolean=false, shift:Double=0.0) {
        val camera=world.x+shift
        val l=floor(camera).toInt()-14
        val t=floor(world.y).toInt()-10
        val light=CaveLight.sample(world,l,t,28,20,placedOnly=true)
        val cells=IntArray(28*20){world.tile(l+it%28,t+it/28).ordinal}
        val ore=ByteArray(cells.size){OreVisibility.appearance(world,light,l+it%28,t+it/28)}
        check(ore.indices.any { cells[it]==Tile.LUMEN.ordinal && ore[it]==OreVisibility.HIDDEN })
        val visible=PrismaVisibilityMask(BooleanArray(cells.size){light.at(l+it%28,t+it/28)>0})
        val aim=if(mode==Tile.AIR) ray().mine else ray().build
        val progress=aim?.let { world.miningFractionAt(it.x,it.y) } ?: 0f
        val visual=ExpeditionVisual(light,StrataWindow().sample(world,l,28),
            SurveyorAnimation.frame(world.clockTicks,walking,!world.isGrounded,progress>0,true),
            false,world.ownsMossboundPick,mode,mode!=Tile.AIR && aim!=null &&
                world.placementCheck(aim.x,aim.y,mode)==PlacementStatus.READY,progress,
            world.count(Tile.MOSS),world.count(Tile.EARTH),world.count(Tile.STONE),world.count(Tile.LUMEN))
        fun emit(sink:EidolithLiveSceneSource):EidolithLiveSceneSource.Offered {
            sink.publish(q.viewport,l,t,28,20,cells,ore,visible,world.x,world.y,camera,world.y,
                aim?.x,aim?.y,3,3,visual=visual)
            return checkNotNull(sink.take(q))
        }
        val f=emit(source)
        File(dir,"$name.ews").writeBytes(f.packet)
        File(dir,"$name.exp").writeBytes(checkNotNull(f.expedition))
        // Rebuild from a stone-only substitute at every concealed ore location.
        var hidden=0
        for(i in cells.indices) if(cells[i]==Tile.LUMEN.ordinal && ore[i]==OreVisibility.HIDDEN) {
            cells[i]=Tile.STONE.ordinal
            hidden++
        }
        check(oracle.bind(q))
        val rebuilt=emit(oracle)
        fun same(a:ByteArray,b:ByteArray)=a.size==b.size && a.indices.all { it in 32..39 || a[it]==b[it] }
        check(same(f.packet,rebuilt.packet) && same(f.expedition!!,rebuilt.expedition!!))
        println("$name ${world.x} ${world.y} $aim hidden=$hidden")
    }
    fun mine(show:Boolean=false):Tile {
        val a=checkNotNull(ray().mine)
        val tile=world.tile(a.x,a.y)
        val old=world.count(tile)
        val epoch=world.terrainEpoch
        val neighbor=world.tile(a.x-1,a.y)
        repeat(world.requiredMiningTicks(tile)) { i ->
            if(i>0) world.tick()
            check(ray().mine==a)
            val result=world.workMine(a.x,a.y)
            if(result==MineResult.WORKING) {
                check(world.workMine(a.x,a.y)==MineResult.ALREADY_WORKED)
                if(show && i==0) shot("07-descent-00-swing")
            } else check(result==MineResult.MINED)
        }
        check(world.tile(a.x,a.y)==Tile.AIR && world.tile(a.x-1,a.y)==neighbor)
        check(world.terrainEpoch==epoch+1 && world.count(tile)==old+1)
        return tile
    }
    repeat(20){ world.tick() }
    shot("00-surface")
    val seam=checkNotNull(ray().mine)
    check(seam.x==0)
    val tile=mine()
    val stock=world.count(tile)
    val epoch=world.terrainEpoch
    shot("02-open",tile)
    val restored=Sandbox.decode(world.encode())
    check(restored.tile(seam.x,seam.y)==Tile.AIR && restored.count(tile)==stock)
    check(ray().build==seam)
    check(world.place(seam.x,seam.y,tile))
    check(!world.place(seam.x,seam.y,tile))
    check(world.terrainEpoch==epoch+1 && world.count(tile)==stock-1)
    shot("03-restored")
    val previous=q
    q=EidolithLiveSceneSource.Request(1,1,2,1,160,112,10)
    check(source.bind(q) && source.take(previous)==null)
    shot("04-zoom",shift=.7)
    q=EidolithLiveSceneSource.Request(1,1,3,1,192,128,8)
    check(source.bind(q))
    repeat(4){world.tick(Input(move=1))}
    shot("05-walk",walking=true)
    world.tick(Input(jump=true))
    repeat(6){world.tick()}
    shot("06-jump")
    repeat(64){world.tick()}
    repeat(4){world.tick(Input(move=-1))}
    repeat(11) { i ->
        mine(i==1)
        repeat(22){world.tick()}
        shot("07-descent-"+i.toString().padStart(2,'0'))
    }
    check(world.y>20)
    // Seed 8 has an unmodified open chamber east of the shaft.
    check(world.tile(5,19)==Tile.AIR)
    repeat(45) {
        world.tick(Input(move=1))
        if(it%9==8) shot("08-cave-${(it+1).toString().padStart(2,'0')}",walking=true)
    }
    repeat(22){world.tick()}
    check(world.x>4 && world.y>21 && world.isGrounded)
    shot("09-chamber")
    aimX=1.0
    aimY=-.45
    val lamp=checkNotNull(ray().build)
    val before=world.count(Tile.LUMEN)
    shot("10-aim",Tile.LUMEN)
    check(world.place(lamp.x,lamp.y,Tile.LUMEN))
    check(world.count(Tile.LUMEN)==before-1 && world.tile(lamp.x,lamp.y)==Tile.LUMEN)
    shot("11-light")
    check(world.craftMossboundPick())
    shot("12-equipped")
}
