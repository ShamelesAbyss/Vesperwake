// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Only addresses already disclosed by Rust. Never derive proximity or
 * discover a site from the camera, map coverage, a seed or a route preset. */
internal class SiteSurvey(
    val mask:Int,
    val current:NightHeading?,
    val places:List<NightHeading>
)

/** World lane only. The mutable JNI page never crosses into the UI.
 * At rest one scratch array and the last immutable report are sufficient. */
internal class SitePage {
    companion object {
        const val PAGE=98
        const val MAGIC=0x57415931
        private val names=arrayOf("Moonfir Grove","Honey Saint","Spring Hollow",
            "Lantern Supper","Auroral Net","Dreadtide Salvage","Wind Bells",
            "First Light Below","Vitrial Road")
        val count get()=names.size
        private const val COLOR=0xff9ce6ff.toInt()
    }
    private val words=IntArray(28)
    private var session=0L
    private var tick=Long.MIN_VALUE
    private var unsupported=false
    private var published:SiteSurvey?=null

    inline fun sample(sid:Long,time:Long,read:(IntArray)->Boolean):SiteSurvey? {
        if(sid<=0L) return null
        if(session!=sid || time<tick) {
            session=sid
            tick=Long.MIN_VALUE
            published=null
            unsupported=false
        }
        if(unsupported || tick==time) return published
        tick=time
        if(!read(words)) return published
        return decode()
    }

    private fun decode():SiteSurvey? {
        val last=published
        if(words[0]!=MAGIC) {
            // Older profiles may answer with a different roots page.
            // A transient bad read must not erase a verified profile.
            if(last==null) unsupported=true
            return last
        }
        val mask=words[1]
        val at=words[2]
        if(mask !in 0 until (1 shl names.size) || at !in 0..names.size ||
            at>0 && mask and (1 shl (at-1))==0) return last
        if(last!=null && mask==last.mask && at==(last.current?.code?.minus('0') ?: 0)) return last
        // Native sites are fixed within a session. Changing the current
        // site does not replace the map's guide destinations.
        val places=if(last!=null && mask==last.mask) last.places else {
            val result=ArrayList<NightHeading>(Integer.bitCount(mask))
            for(i in names.indices) {
                if(mask and (1 shl i)==0) continue
                val x=words[3+i*2]
                val y=words[4+i*2]
                if(x !in -1_000_096..1_000_096 || y !in -1024..1024) return last
                val code='1'+i
                val prior=last?.places?.firstOrNull { it.code==code && it.x==x && it.y==y }
                result.add(prior ?: NightHeading(names[i],code,x,y,COLOR))
            }
            result
        }
        val current=if(at==0) null else places.first { it.code=='0'+at }
        return SiteSurvey(mask,current,places).also { published=it }
    }
}
