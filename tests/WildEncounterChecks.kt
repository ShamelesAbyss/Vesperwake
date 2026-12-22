// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Host replay of production WLD1 projection. No Activity, GPU or native session. */
fun main(){
    val river=IntArray(28).apply{this[9]=1;this[15]=-12;this[16]=8}
    val roots=RootsPanel(0,IntArray(28).apply{this[7]=100},IntArray(0),IntArray(0),river)
    val trail=IntArray(28).apply{this[27]=0x54524c31}
    val w=IntArray(28)
    val q=LumenQuadBatch(256)
    fun render(t:Long):Int{
        q.clear()
        WaterRoad(trail,9,w,roots).manifestation(q,390f,230f,0.5,7.0,28f,0.5,7.28,t)
        check(q.dropped==0)
        for(i in 0 until q.count){
            val pos=i*16
            check(q.floats[pos+2]>q.floats[pos] && q.floats[pos+3]>q.floats[pos+1])
        }
        return q.count
    }
    w[13]=0;w[15]=8;w[23]=6;w[25]=210
    val first=render(12)
    w[25]=100
    check(render(101)==first+5)
    w[25]=210
    check(render(0)==first+5)
    w[25]=0
    val bank=render(10)
    w[23]=5
    check(render(10)<bank)
    w[23]=6
    trail[10]=19
    check(render(10)>bank)
    trail[10]=15
    w[11]=5
    check(render(10)>bank)
    for(id in 1..10)for(effect in 1..11){
        w[11]=id;w[19]=effect;w[20]=3;w[18]=8;w[21]=0;w[22]=8
        for(state in 1..5){
            w[14]=state
            w[8]=if(state==3)88 else 0
            w[15]=72
            check(render(0)>0)
            check(render(121)>0)
            val slot=(0 until q.count).single { q.flags[it] == (14 or LumenQuadBatch.FLAG_CRITICAL) }
            val j=slot*16
            check(q.floats[j+12]==id.toFloat() && q.floats[j+13]==state.toFloat())
            check(q.floats[j+14]==72f && kotlin.math.abs(q.floats[j+15])==122f)
        }
    }
    // The same WLD1 sample must put the boss and aim cue at the
    // authoritative coordinate, independent of presentation time.
    w[4]=180;w[5]=1;w[6]=180;w[7]=-5
    w[11]=1;w[12]=58;w[13]=3;w[14]=1;w[19]=2
    w[2]=32;w[3]=100;w[8]=86
    for(t in listOf(0L,121L)){
        render(t)
        val slot=(0 until q.count).single { q.flags[it] == (14 or LumenQuadBatch.FLAG_CRITICAL) }
        val j=slot*16
        check((q.floats[j]+q.floats[j+2])*.5f==432f)
        check((0 until q.count).any {
            val k=it*16
            (q.floats[k]+q.floats[k+2])*.5f==432f &&
                (q.floats[k+1]+q.floats[k+3])*.5f==209f
        })
    }
    println("Sundering, reduced motion, post-claim bank/sky/gate, 1100 encounter projections, peak "+q.peak+" quads")
}
