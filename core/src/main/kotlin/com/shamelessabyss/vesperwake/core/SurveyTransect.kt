package com.shamelessabyss.vesperwake.core

/** Immutable ordering: take footprint endpoints first, then the largest-level gaps. */
class SurveyTransect(private val plan:LivingWorldPlan,val resolution:Resolution) {
    enum class Resolution(val columns:Int) { FIELD_48(48), DETAIL_96(96) }
    data class Column(val index:Int,val x:Int,val surfaceY:Int,val belt:RegionBlueprint.Belt,
                      val shallow:LivingWorldPlan.Cell?,val deep:LivingWorldPlan.Cell?)
    private val size=plan.descriptor.size
    private val edge=RegionBlueprint.CHUNK_COLUMNS
    private val minX=size.left*edge
    private val maxX=(size.right+1)*edge-1
    private val order=order(resolution.columns)

    private fun order(n:Int):IntArray {
        val result=IntArray(n)
        result[0]=0; result[1]=n-1
        val gaps=ArrayDeque<Pair<Int,Int>>()
        gaps.addLast(0 to n-1)
        var out=2
        while(gaps.isNotEmpty()) {
            val (lo,hi)=gaps.removeFirst()
            if(hi-lo<=1) continue
            val mid=(lo+hi)/2
            result[out++]=mid
            gaps.addLast(lo to mid); gaps.addLast(mid to hi)
        }
        check(out==n)
        return result
    }

    fun xAt(index:Int):Int {
        require(index in order.indices)
        return minX+(((maxX-minX).toLong()*index)/(order.size-1)).toInt()
    }

    fun slice(after:Int,count:Int):List<Column> {
        require(after in 0..order.size && count in 0..order.size-after)
        return List(count){i->
            val index=order[after+i]
            val x=xAt(index); val terrain=plan.surveyColumn(x)
            fun actual(depth:Int)=if(size.containsCell(x,terrain.surfaceY+depth)) plan.tile(x,terrain.surfaceY+depth) else null
            Column(index,x,terrain.surfaceY,terrain.belt,actual(4),actual(28))
        }
    }
}
