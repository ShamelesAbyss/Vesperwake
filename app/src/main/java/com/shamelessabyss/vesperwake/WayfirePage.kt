// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** FIR1 is a read-only RRT1 page. Rust owns placement, admission, combat and pay. */
internal class WayfirePage private constructor(
    val total:Int, val earned:Int, val sites:List<Wayfire>, val bearings:List<NightHeading>,
    private val nearby:Int, private val bounty:Int, private val full:Boolean
) {
    val receipt=if(earned>0) "Wayfire lit   /   +$earned copper   /   $total lit" else null
    fun hint(drawn:Boolean):String? {
        val site=sites.getOrNull(nearby) ?: return null
        return when {
            site.stage==2 -> "Wayfire   /   $total lit   /   Pack to use kiln"
            full -> "Wayfire   /   Make room in your purse"
            site.stage==1 -> "Defend the flame   /   Clear the patrol"
            drawn -> "Strike to challenge   /   $bounty copper"
            else -> "Wayfire   /   Hold Target lock to draw"
        }
    }
    companion object {
        const val PAGE=101
        fun decode(p:IntArray):WayfirePage? {
            if(p.size!=28 || p[0]!=0x46495231 || p[1] !in 0..2048 ||
                p[2] !in 0..999 || p[2]>0 && p[1]==0 || p[3] !in 0..3) return null
            val sites=ArrayList<Wayfire>(p[3])
            val bearings=ArrayList<NightHeading>(p[3])
            var near=-1
            var pay=0
            var full=false
            repeat(p[3]) { i ->
                val n=4+i*6
                val x=p[n];val floor=p[n+1];val kind=p[n+2];val stage=p[n+3]
                if(x !in -65536..65535 || floor !in -4095..4096 || kind !in 0..2 || stage !in 0..2 ||
                    p[n+4] !in 1..999 || p[n+5] !in -1..1 ||
                    i>0 && x-sites.last().x<32 || stage==2 && p[1]==0) return null
                sites+=Wayfire(x,floor,kind,stage)
                if(stage!=2) {
                    val place=when(kind){1->"Waterside";2->"Clifftop";else->"Stone gate"}
                    bearings+=NightHeading("$place wayfire",'F',x,floor-1,0xffffac64.toInt())
                }
                if(p[n+5]!=0) {
                    if(near>=0)return null
                    near=i
                    pay=p[n+4]
                    full=p[n+5]<0
                }
            }
            return WayfirePage(p[1],p[2],sites,bearings,near,pay,full)
        }
    }
}

/** World lane only. A new session, edit or time reversal always invalidates the sample. */
internal class WayfireReader {
    private val words=IntArray(28)
    private val prior=IntArray(28)
    private var page:WayfirePage?=null
    private var session=0L
    private var tick=0L
    private var epoch=0L
    fun sample(sid:Long,now:Long,revision:Long,read:(IntArray)->Boolean):WayfirePage? {
        if(sid<=0)return null
        val reuse=session==sid && now>=tick
        if(reuse && epoch==revision && now-tick<6L)return page
        tick=now; epoch=revision; session=sid
        if(!read(words)){
            page=null
            return null
        }
        if(reuse && page!=null && words.contentEquals(prior))return page
        words.copyInto(prior)
        return WayfirePage.decode(words).also { page=it }
    }
}
