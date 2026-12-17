package com.shamelessabyss.vesperwake.core

fun main() {
    val base=RegionBlueprint(42L); val c=RegionCaves(base)
    val air=RegionBlueprint.Stratum.AIR
    val soil=RegionBlueprint.Stratum.SILT
    val solid=RegionBlueprint.Stratum.BEDROCK
    val ore=RegionBlueprint.Stratum.LUMEN_POCKET
    val mouth=c.corridorTop(-276)!!
    check(mouth==base.column(-276).surfaceY-2)
    check(c.corridorTop(-277)==null && c.corridorTop(-212)==null)
    for(x in -276..-213) {
        val top=c.corridorTop(x)!!
        check((top..top+2).all{y->c.stratum(x,y)==air})
        if(x< -213) {
            val next=c.corridorTop(x+1)!!
            check(next-top in 0..1 && minOf(top+2,next+2)-maxOf(top,next)+1>=2)
        }
    }
    for(x in -192..-97) {
        check(c.corridorTop(x)==null)
        for(y in 5..44) check(base.stratum(x,y)==c.stratum(x,y))
    }
    val surveyed=RegionAnchors.sample(-264,{base.column(it).surfaceY},c::stratum)
    check(surveyed.spawn==RegionAnchors.Cell(-264,15))
    check(surveyed.airConnectedLumen==RegionAnchors.Cell(-240,33))
    check(RegionAnchors.choose(base,-264).airConnectedLumen==null)
    val ids=listOf(-9 to 0,-8 to 0,-8 to 1,-7 to 1,-6 to 1,0 to 0,
        RegionBlueprint.MIN_CHUNK to RegionBlueprint.MIN_DEPTH_CHUNK,
        RegionBlueprint.MAX_CHUNK to RegionBlueprint.MAX_DEPTH_CHUNK)
    val chunks=ids.associateWith{(x,y)->c.depthChunk(x,y)}
    val fresh=RegionCaves(RegionBlueprint(42))
    for((cx,cy) in ids.asReversed()) {
        val actual=fresh.depthChunk(cx,cy)
        check(actual==chunks[cx to cy]); check(actual.size==1024)
        for(i in actual.indices) check(actual[i]==fresh.stratum(cx*32+i%32,cy*32+i/32))
    }
    check(runCatching{fresh.depthChunk(Int.MAX_VALUE,0)}.exceptionOrNull() is IllegalArgumentException)
    check(runCatching{RegionCaves(base,2)}.exceptionOrNull() is IllegalArgumentException)

    fun trial(open:Boolean):RegionAnchors.Survey {
        var queries=0
        val surveyed=RegionAnchors.sample(0,{0}){x,y->
            queries++
            when {
                x==2 && y==15 -> ore
                y<0 -> air
                x==1 && y<=16 && (open || y!=6) -> air
                y<=3 -> soil
                else -> solid
            }
        }
        check(queries<=49*39+25*3)
        return surveyed
    }
    val target=RegionAnchors.Cell(2,15)
    check(trial(true)==RegionAnchors.Survey(RegionAnchors.Cell(0,-1),false,target,target))
    check(trial(false)==RegionAnchors.Survey(RegionAnchors.Cell(0,-1),false,null,target))
    println("REGION_GALLERY_PASS: seed 42 geometric ore continuity, closed districts, sealed passage, 8192 chunk cells")
}
