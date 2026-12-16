package com.shamelessabyss.vesperwake.core

import kotlin.math.floor
private const val STARTER_DIG_BUDGET=12
private const val STARTER_TICK_LIMIT=550L

private data class StarterLumenResult(val seed:Long,val staticDepth:Int?,val legalDepth:Int?,
    val digs:Int,val workTicks:Int,val fixedTicks:Long,val stop:String)
private fun starterLumen(seed:Long):StarterLumenResult {
    val natural=Sandbox.begin(seed); val world=Sandbox.begin(seed)
    val column=floor(world.x).toInt()
    val ground=(-16..32).first{natural.tile(column,it)==Tile.MOSS}
    val static=(1..STARTER_DIG_BUDGET).firstOrNull{natural.tile(column,ground+it)==Tile.LUMEN}
    repeat(20){world.tick()}
    var work=0
    var digs=0
    fun result(legal:Int?,stop:String)=StarterLumenResult(seed,static,legal,digs,work,world.clockTicks,stop)
    while(digs<STARTER_DIG_BUDGET && world.clockTicks<STARTER_TICK_LIMIT) {
        val target=ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine
            ?:return result(null,"NO_DOWNWARD_RAY")
        if(target.x!=column) return result(null,"LEFT_COLUMN")
        val depth=target.y-ground
        if(depth !in 0..STARTER_DIG_BUDGET) return result(null,"OUTSIDE_DEPTH_BUDGET")
        val kind=world.tile(target.x,target.y)
        val effort=world.requiredMiningTicks(kind)
        if(effort<=0 || world.clockTicks+effort+20>STARTER_TICK_LIMIT) return result(null,"BLOCK_OR_TIME_LIMIT")
        for(i in 1..effort) {
            if(ToolRay.trace(world.x,world.y,0.0,1.0,1.0,world::tile).mine!=target)
                return result(null,"RAY_MOVED_DURING_WORK")
            val outcome=world.workMine(target.x,target.y); work++
            if(outcome!=(if(i==effort) MineResult.MINED else MineResult.WORKING))
                return result(null,"MINE_REJECTED:$outcome")
            world.tick()
        }
        digs++
        if(kind==Tile.LUMEN) {
            check(natural.tile(target.x,target.y)==Tile.LUMEN && world.count(Tile.LUMEN)==1 && !world.ownsMossboundPick)
            return result(depth,"NATURAL_LUMEN")
        }
        check(world.count(Tile.LUMEN)==0 && !world.ownsMossboundPick)
        repeat(20){world.tick()}
    }
    return result(null,"DIG_BUDGET")
}

fun checkStarterLumen() {
    val seeds=listOf(0L,4L,8L,9L,17L,42L,-7L,-19L,Long.MIN_VALUE,Long.MAX_VALUE)
    val runs=seeds.map(::starterLumen)
    check(runs==seeds.map(::starterLumen))
    check(runs.all{it.digs<=STARTER_DIG_BUDGET && it.fixedTicks<=STARTER_TICK_LIMIT})
    for(seed in listOf(0L,8L,9L)) check(runs.single{it.seed==seed}.let{
        it.staticDepth==5 && it.legalDepth==5 && it.digs==6 && it.workTicks==43 && it.fixedTicks==163L
    })
    check(runs.single{it.seed == -19L}.let{it.staticDepth==9 && it.legalDepth==9 && it.fixedTicks==303L})
    check(runs.count{it.legalDepth!=null}==4 && runs.count{it.staticDepth==null && it.legalDepth==null}==6)
    println("Starter Lumen: four legal first-ore routes, six without ore in the bounded starting column, all ten deterministic")
}
