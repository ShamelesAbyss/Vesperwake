// SPDX-License-Identifier: Apache-2.0
import com.shamelessabyss.vesperwake.core.EidolithStrictPixelProof as P
import com.shamelessabyss.vesperwake.core.EidolithStrictPixelProof.Verdict

fun main() {
    val t=LongArray(27).apply {
        this[0]=1; this[1]=9; this[2]=5; this[3]=24
        for(i in 4..8 step 2) {this[i]=192;this[i+1]=128}
        this[14]=37;this[15]=37;this[16]=0;this[17]=1;this[18]=8;this[20]=1
    }
    check(P.normalizedVulkan(t,9,5) && !P.normalizedVulkan(null,9,5) && !P.normalizedVulkan(t,9,6))
    for(i in intArrayOf(3,4,6,8,9,14,15,16,17,20,21,22,23,24,25)) {
        check(!P.normalizedVulkan(t.copyOf().apply {this[i]++},9,5))
    }
    val prior=IntArray(P.WIDTH*P.HEIGHT) { 0xff302020.toInt()+((it/P.WIDTH) shl 8) }
    val one=prior.copyOf().apply { this[0]++ }
    val two=prior.copyOf().apply { this[0]+=2 }
    fun c(e:IntArray,a:IntArray,l:Int=1,pe:IntArray?=null,pa:IntArray?=null,pl:Int=1)=P.compare(e,a,l,pe,pa,pl)
    check(c(prior,one)==Verdict.NEW && P.maxRgbDelta(prior,one)==1 && P.maxRgbDelta(prior,two)==2)
    check(c(prior,one,0)==Verdict.MISMATCH && c(prior,two)==Verdict.MISMATCH)
    check(c(prior,prior.copyOf().apply {this[5]=this[5] and 0x00ffffff})==Verdict.MISMATCH)
    check(c(prior,IntArray(prior.size){0xff000000.toInt()})==Verdict.MISMATCH)
    val flip=IntArray(prior.size) { i -> prior[(P.HEIGHT-1-i/P.WIDTH)*P.WIDTH+i%P.WIDTH] }
    check(c(prior,flip)==Verdict.MISMATCH)
    check(c(one,prior,pe=prior,pa=prior)==Verdict.PRIOR_ONLY)
    check(c(two,one,pe=prior,pa=prior)==Verdict.AMBIGUOUS)
    check(c(two,two,pe=prior,pa=prior)==Verdict.NEW)
    check(c(two,prior,pe=prior,pa=prior)==Verdict.MISMATCH)
    check(c(prior,prior.copyOf(prior.size-1))==Verdict.MISMATCH)
    println("EIDOLITH strict normalized consumer policy and overlap gate pass")
}
