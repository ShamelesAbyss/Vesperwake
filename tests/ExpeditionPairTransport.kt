// SPDX-License-Identifier: Apache-2.0
import com.shamelessabyss.vesperwake.core.*
import kotlin.math.floor

fun main() {
    val world=Sandbox.begin(8)
    val sink=EidolithLiveSceneSource(companionRequired=true)
    val q=EidolithLiveSceneSource.Request(1,1,1,1,192,128,8)
    val q2=EidolithLiveSceneSource.Request(2,1,2,1,192,128,8)
    val cols=28; val rows=20
    val l=floor(world.x).toInt()-14;val t=floor(world.y).toInt()-10
    val cells=IntArray(cols*rows){world.tile(l+it%cols,t+it/cols).ordinal}
    val light=CaveLight.sample(world,l,t,cols,rows,placedOnly=true)
    val strata=StrataWindow().sample(world,l,cols)
    val ore=ByteArray(cells.size){OreVisibility.appearance(world,light,l+it%cols,t+it/cols)}
    val visibility=PrismaVisibilityMask(BooleanArray(cells.size){light.at(l+it%cols,t+it/cols)>0})
    val target=checkNotNull(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine)
    fun emit(request:EidolithLiveSceneSource.Request,pose:Int?) {
        val visual=pose?.let { ExpeditionVisual(light,strata,it,false,false,Tile.AIR,false,0f,0,0,0,0) }
        sink.publish(request.viewport,l,t,cols,rows,cells,ore,visibility,world.x,world.y,world.x,world.y,
            target.x,target.y,3,3,EidolithQaEditWitness.Mode.MINE,visual)
    }
    check(sink.bind(q))
    emit(q,null);check(sink.take(q)==null)
    emit(q,0)
    val first=checkNotNull(sink.take(q));val pair=checkNotNull(first.expeditionFrame)
    check(first.editTarget==EidolithQaEditWitness.Target(EidolithQaEditWitness.Mode.MINE,
        target.x,target.y,world.tile(target.x,target.y).ordinal))
    check(pair.visualBytes().size==1812 && pair.sceneBytes().contentEquals(first.packet))
    emit(q,0);val next=checkNotNull(sink.take(q)?.expeditionFrame)
    check(next.key.frameRevision>pair.key.frameRevision && pair.sameRenderedInput(next))
    emit(q,1);val moved=checkNotNull(sink.take(q)?.expeditionFrame)
    check(!next.sameRenderedInput(moved))
    val leftScene=next.sceneBytes(); val rightScene=moved.sceneBytes()
    check(leftScene.indices.all { it in 32..39 || leftScene[it]==rightScene[it] })
    check(EidolithExpeditionFrame.freeze(next.key,next.sceneBytes(),moved.visualBytes())==null)
    check(EidolithExpeditionFrame.freeze(next.key,next.sceneBytes(),next.visualBytes().copyOf(1811))==null)
    val malformed=next.visualBytes().also { it[112]=1 }
    check(EidolithExpeditionFrame.freeze(next.key,next.sceneBytes(),malformed)==null)
    val s=next.sceneBytes();val c=next.visualBytes()
    val copied=checkNotNull(EidolithExpeditionFrame.freeze(next.key,s,c));s.fill(0);c.fill(0)
    check(copied.sameRenderedInput(next))
    emit(q,0);check(sink.bind(q2));check(sink.take(q)==null && sink.take(q2)==null)
    emit(q,0);check(sink.take(q2)==null)
    emit(q2,0);val other=checkNotNull(sink.take(q2)?.expeditionFrame)
    check(!next.sameRenderedInput(other))
    println("Expedition pair: fixed-size, exact scope, stale/absent refusal, copied storage and visual-only dedup passed.")
}
