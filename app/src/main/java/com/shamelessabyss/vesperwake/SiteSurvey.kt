// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Only addresses already disclosed by Rust. Never derive proximity or
 * discover a site from the camera, map coverage, a seed or a route preset. */
internal class SiteSurvey(
    val mask:Int,
    val current:NightHeading?,
    val places:List<NightHeading>,
    private val profiles:Int=0
) {
    // Ask only for an address from this publication. No local seed or
    // guesses about the condition of buildings outside the live horizon.
    fun sketch(place:NightHeading?):HorizonMark? {
        if(profiles==0 || place==null || place.code !in '1'..'9')return null
        val slot=place.code-'1'
        if(mask and (1 shl slot)==0 || places.none { it===place })return null
        return HorizonMark(slot,place.x,place.y,profiles ushr (3*slot) and 7,
            known=true,restored=false,socket=0,archived=true)
    }

    // Only rename already disclosed entries. This projection is shared
    // by all camera publications for this immutable survey snapshot.
    val convergence:SiteSurvey by lazy(LazyThreadSafetyMode.NONE) {
        if(mask and 3==0) this else {
            val named=places.map { place -> when(place.code) {
                '1' -> place.copy(title="Amber Orchard")
                '2' -> place.copy(title="Crystal Chamber")
                else -> place
            } }
            SiteSurvey(mask,named.firstOrNull { it.code==current?.code },named,profiles)
        }
    }
}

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
                if(!NightHeading.inBounds(x,y)) return last
                val code='1'+i
                val prior=last?.places?.firstOrNull { it.code==code && it.x==x && it.y==y }
                result.add(prior ?: NightHeading(names[i],code,x,y,COLOR))
            }
            result
        }
        val current=if(at==0) null else places.first { it.code=='0'+at }
        return SiteSurvey(mask,current,places,profiles(mask)).also { published=it }
    }

    // Ignore a legacy, malformed or unredacted extension without losing
    // valid WAY1 addresses. The top five bits carry the profile revision.
    private fun profiles(mask:Int):Int {
        val packed=words[21]
        if(mask==0 || packed ushr 27!=4)return 0
        for(i in 0..8)if(mask and (1 shl i)==0 && (packed ushr (3*i)) and 7!=0)return 0
        return packed
    }
}

/** Field notes name a landscape sign, never an undiscovered site or an
 * unobserved tile. The two horizontal cues use the live River report. */
internal enum class SiteClue(val code:Char,val sign:String,val short:String,val note:String) {
    SEAM('8',"Paired flint seams","Flint",
        "Look near the landing for pale blue flint. Mine two flakes and a stone for a knife. Leave a stair down to the copper in the west wall."),
    WHEEL('3',"The idle waterwheel","Wheel",
        "Find a sluice among the reeds. Repair the intake and bring the Marsh Seal to release the water and collect bright marl."),
    FIR('1',"Twin firs","Cloudpine",
        "Look for a stand of mature trees on level forest ground. Cut timber in Grove and plant a seed for your return."),
    MARSH('4',"A pool beside the steppe","Lanternfen",
        "Follow the steppe west into the marsh. Cast with moss from the dry bank. Sell a fresh catch with an empty timber stack, cook with a log or reel for Lumen."),
    GLASS('9',"The singing verge","Glass",
        "Walk east from the narrow fishing pool. Listen as reeds give way to glass along the rising road."),
    DAWN('5',"The dawn shore","Dawn sea",
        "Fish with moss from a shallow ocean shelf. Net the first bite for two Lumen. If you see a drowned beacon, try the opposite coast."),
    WRECK('6',"A drowned beacon","Beacon",
        "Dive under the broken mast. Bind the pearl with one earth for two Lumen. Cast from the marked bank with moss. A green line saves one Lumen. On a late bite, watch for a Brineglass crab. Haul when it raises its pearl for two copper ore."),
    WIND('7',"The low vane","Rimepeak",
        "Search the high snowy ridge for a low bell. Brace the vane with one block, then ride the gust toward the floating shelves."),
    VAULT('2',"The chambered shaft","Sunscar",
        "Walk across seven stone faces edged with sand. The guide remembers their middle on this journey. Dig there with a copper pick, past roots and spores to the crystal chamber. Check the Journal for the local offering. The chamber listens when you bring it.")
}
