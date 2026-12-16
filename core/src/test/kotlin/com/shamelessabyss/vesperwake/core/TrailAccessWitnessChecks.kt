package com.shamelessabyss.vesperwake.core

fun main() {
    val b=TrailAccessWitness.Box(0,0,10,11)
    val start=TrailAccessWitness.Cell(1,3)
    val air=RegionBlueprint.Stratum.AIR; val rock=RegionBlueprint.Stratum.BEDROCK
    val lumen=RegionBlueprint.Stratum.LUMEN_POCKET
    fun fixture(drop:Int,roof:Boolean,profile:TrailAccessWitness.Profile):TrailAccessWitness.Evidence {
        val target=TrailAccessWitness.Cell(7,3+drop)
        var count=0
        val result=TrailAccessWitness.assess(b,start,target,profile){x,y->
            check(x in 0..9 && y in 0..10); count++
            when {
                x==target.x && y==target.y -> lumen
                roof && x==2 && y==2 -> rock
                y>=(if(x<2) 4 else 4+drop) -> rock
                else -> air
            }
        }
        check(count==110)
        return result
    }
    val short=TrailAccessWitness.Profile.SHORT_STEP
    val level=TrailAccessWitness.Profile.LEVEL_ONLY
    val round=TrailAccessWitness.Verdict.GEOMETRIC_ROUND_TRIP
    val none=TrailAccessWitness.Verdict.NO_OUTBOUND
    check(fixture(0,false,level).verdict==round)
    val step=fixture(1,false,short)
    check(step.verdict==round && step.outbound.first()==start && step.returnLeg.last()==start)
    check(step.outbound.last()==TrailAccessWitness.Cell(6,4) && step.returnLeg.first()==step.outbound.last())
    check(fixture(1,false,level).verdict==none)
    check(fixture(1,true,short).verdict==none)
    val chute=fixture(3,false,short)
    check(chute.verdict==TrailAccessWitness.Verdict.OUTBOUND_ONLY && chute.returnLeg.isEmpty())
    check(chute.outbound.take(2)==listOf(start,TrailAccessWitness.Cell(2,6)))
    check(fixture(4,false,short).verdict==none && fixture(3,false,short)==chute)
    check(TrailAccessWitness.assess(b,TrailAccessWitness.Cell(Int.MIN_VALUE,0),start,short){_,_->error("bounds")}.verdict==
        TrailAccessWitness.Verdict.INVALID_START)
    check(TrailAccessWitness.assess(b,start,TrailAccessWitness.Cell(7,3),short){_,y->if(y>=4)rock else air}.verdict==
        TrailAccessWitness.Verdict.INVALID_TARGET)
    println("TRAIL_ACCESS_PASS: level/short-step round trips, clipped headroom, one-way and over-budget drops")
}
