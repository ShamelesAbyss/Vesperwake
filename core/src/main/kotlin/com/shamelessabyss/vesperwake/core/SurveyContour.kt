package com.shamelessabyss.vesperwake.core

/** Immutable bounded input, not terrain, physics or renderer state. */
class SurveyContour private constructor(
    private val heights:IntArray,private val belts:IntArray,private val shallow:IntArray,private val deep:IntArray,
    private val minY:Int,private val maxY:Int,
) {
    val columns:Int get()=heights.size
    val hasShallow:Boolean=shallow.any{it>0}
    val hasDeep:Boolean=deep.any{it>0}
    fun sampled(column:Int)=heights[column]!=NO_HEIGHT
    fun height01(column:Int):Float {
        require(sampled(column)) { "No recognized sample in this column" }
        return (heights[column]-minY).toFloat()/(maxY-minY)
    }
    fun belt(column:Int):Int=belts[column]
    fun shallow(column:Int):Int=shallow[column]
    fun deep(column:Int):Int=deep[column]

    companion object {
        const val CINDER=0
        const val GLOAM=1
        const val VERDANT=2
        const val NOT_SAMPLED=-1
        const val NO_HEIGHT=Int.MIN_VALUE

        fun fromColumns(resolution:SurveyTransect.Resolution,rows:List<SurveyTransect.Column>,
                        minY:Int,maxY:Int):SurveyContour {
            val n=resolution.columns
            require(rows.size<=n)
            val h=IntArray(n){NO_HEIGHT}; val b=IntArray(n){NOT_SAMPLED}
            val s=IntArray(n){NOT_SAMPLED}; val d=IntArray(n){NOT_SAMPLED}
            for(row in rows) {
                val i=row.index
                require(i in 0 until n && h[i]==NO_HEIGHT && row.surfaceY!=NO_HEIGHT)
                h[i]=row.surfaceY
                b[i]=when(row.belt) {
                    RegionBlueprint.Belt.CINDER->CINDER
                    RegionBlueprint.Belt.GLOAM->GLOAM
                    RegionBlueprint.Belt.VERDANT->VERDANT
                }
                s[i]=row.shallow?.signal?.crustPotential?:NOT_SAMPLED
                d[i]=row.deep?.signal?.dampingPotential?:NOT_SAMPLED
            }
            return snapshot(h,b,s,d,minY,maxY)
        }

        fun snapshot(heights:IntArray,belts:IntArray,shallow:IntArray,deep:IntArray,minY:Int,maxY:Int):SurveyContour {
            val n=heights.size
            require(n==48 || n==96)
            require(belts.size==n && shallow.size==n && deep.size==n)
            require(minY in -1_000_000..1_000_000 && maxY in -1_000_000..1_000_000 && minY<maxY)
            for(i in 0 until n) {
                if(heights[i]==NO_HEIGHT) {
                    require(belts[i]==NOT_SAMPLED && shallow[i]==NOT_SAMPLED && deep[i]==NOT_SAMPLED)
                } else {
                    require(heights[i] in minY..maxY && belts[i] in CINDER..VERDANT)
                    require(shallow[i] in NOT_SAMPLED..100 && deep[i] in NOT_SAMPLED..100)
                }
            }
            return SurveyContour(heights.copyOf(),belts.copyOf(),shallow.copyOf(),deep.copyOf(),minY,maxY)
        }
    }
}
