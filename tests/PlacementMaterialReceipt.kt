import com.shamelessabyss.vesperwake.core.*
import kotlin.math.floor

object PlacementMaterialReceipt {
 @JvmStatic fun main(args:Array<String>) {
  val g=Sandbox(8L)
  val x=0; val y=g.groundElevation(x)
  check(g.mine(x,y) && g.mine(x,y+1))
  check(g.tile(x,y)==Tile.AIR)
  val moss=g.count(Tile.MOSS);val earth=g.count(Tile.EARTH)
  check(moss>=1 && earth>=1)
  val source=EidolithLiveSceneSource(companionRequired=true)
  val scope=EidolithLiveSceneSource.Request(3,1,9,1,192,128,8)
  val witnessScope=EidolithQaEditWitness.Scope(scope.surface,scope.world,scope.viewport,scope.art)
  val gate=EidolithQaEditWitness()
  check(source.bind(scope));gate.bind(witnessScope)
  val ox=floor(g.x).toInt()-14; val oy=floor(g.y).toInt()-10
  fun typed(material:Tile)=EidolithQaEditWitness.Target(EidolithQaEditWitness.Mode.PLACE,x,y,g.tile(x,y).ordinal,material)
  fun frame(material:Tile):EidolithLiveSceneSource.Offered {
   val cells=IntArray(28*20){g.tile(ox+it%28,oy+it/28).ordinal}
   val lights=CaveLight.sample(g,ox,oy,28,20,placedOnly=true)
   val ore=ByteArray(cells.size){OreVisibility.appearance(g,lights,ox+it%28,oy+it/28)}
   val vis=PrismaVisibilityMask(BooleanArray(cells.size){lights.at(ox+it%28,oy+it/28)>0})
   val visual=ExpeditionVisual(lights,StrataWindow().sample(g,ox,28),0,false,false,material,true,0f,moss,earth,0,0)
   source.publish(9,ox,oy,28,20,cells,ore,vis,g.x,g.y,g.x,g.y,x,y,3,3,
     EidolithQaEditWitness.Mode.PLACE,visual)
   return checkNotNull(source.take(scope))
  }
  fun tryPlace(material:Tile):Boolean=
   gate.permits(9,typed(material)) && g.placeWithResult(x,y,material)==PlacementResult.Placed
  val shown=frame(Tile.MOSS)
  check(shown.editTarget==typed(Tile.MOSS))
  gate.offered(witnessScope,1,shown.editTarget);check(gate.acknowledge(witnessScope,1))
  check(gate.permits(9,typed(Tile.MOSS)) && !tryPlace(Tile.EARTH))
  check(g.count(Tile.MOSS)==moss && g.count(Tile.EARTH)==earth && g.tile(x,y)==Tile.AIR)
  val proposed=frame(Tile.EARTH)
  check(proposed.editTarget==typed(Tile.EARTH))
  check(!checkNotNull(shown.expeditionFrame).sameRenderedInput(checkNotNull(proposed.expeditionFrame)))
  gate.offered(witnessScope,2,proposed.editTarget)
  check(!tryPlace(Tile.MOSS) && !tryPlace(Tile.EARTH) && !gate.acknowledge(witnessScope,1))
  check(gate.acknowledge(witnessScope,2) && tryPlace(Tile.EARTH))
  check(!tryPlace(Tile.EARTH))
  check(g.count(Tile.MOSS)==moss && g.count(Tile.EARTH)==earth-1 && g.tile(x,y)==Tile.EARTH)
  val reopened=Sandbox.decode(g.encode())
  check(reopened.tile(x,y)==Tile.EARTH && reopened.count(Tile.MOSS)==moss && reopened.count(Tile.EARTH)==earth-1)
  println("Material receipt: refused same-cell wrong/queued/stale material; exact acknowledged Earth commit and saved reopen passed")
 }
}
