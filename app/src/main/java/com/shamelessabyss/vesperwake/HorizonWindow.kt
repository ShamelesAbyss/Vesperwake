// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Renderer coordinates never become destinations. Only WAY1 can register a map pin. */
internal data class HorizonMark(val slot:Int,val x:Int,val y:Int,val variant:Int,
    val known:Boolean,val restored:Boolean,val socket:Int,val bearing:Int=0,val home:Boolean=false,
    val linked:Boolean=false,val guarded:Boolean=false,val archived:Boolean=false) {
    val clue get()=SiteClue.entries.first { it.code=='1'+slot }
    val direction get()=when(bearing) { -1->"West"; 1->"East"; else->"Here" }
    // The view and discovery page can be one publication apart. Neither
    // a stale pin nor a newly sampled lamp should reveal the chamber early.
    fun forPage(recorded:Boolean)=if(recorded && known)this else
        copy(known=false,restored=false,home=false,socket=0,linked=false,guarded=false,archived=false)

    private val history get()=when(slot) {
        0 -> "The rope between the firs once carried sick travelers over the snow."
        1 -> "Seven cuts in the sandstone mark a descent. The masons called the third chamber their chapel."
        2 -> "A notch on the wheel marks the last flood before the channel went dry."
        3 -> "Fishers left a lamp on the dry side so late boats could find the shallows."
        4 -> "Crews stitched glass into their nets to catch the first rays of dawn."
        5 -> "Salvors tied bells to the ribs of the wreck. Divers followed their sound home."
        6 -> "The bell keeper carried stone uphill a block at a time to steady the vane."
        7 -> "The first miners cut a copper stair beside the flint seam."
        else -> "The glass posts once rang in sequence to guide the night caravans."
    }

    // A travel sketch records what was found. Only the live mark can
    // promise a service, show a repaired socket or name a household.
    private val returnNote get()=when(slot) {
        0 -> "Look for the suspended lodges between the twin firs. Bring Lumen for the seed keepers."
        1 -> "The pin marks the buried chamber. Approach from the seven cuts above it with two Lumen."
        2 -> "Trace the wheel back to the sluice. A clear channel matters as much as the gate."
        3 -> "Pack moss for the line. The first catch can light the boatshed."
        4 -> "Cast from the dry bank at the navigation gallery. One early catch can light its star."
        5 -> "The mast leans toward a pearl. Take earth and moss down to the pier."
        6 -> "Carry stone to the lowest bell. The climb begins beside its vane."
        7 -> "The pin is below the crane. Take four timber and two stone to the hoist."
        else -> "Follow the glass gate toward the opposite bank. Pack Lumen for both ends."
    }

    fun account():String {
        if(!known)return clue.note
        if(archived)return history+" "+returnNote+" Return to check its condition."
        val house=if(home)"Your cabin flies the gold crossbar. " else ""
        return history+" "+house+when {
            slot==0 && socket!=0 && restored -> "Refuge lit. Take the last logs from either fir three steps from the mark for two seeds, up to 99. Plant one at the stump and carry one away. Rest within two steps for up to 60 health outside trials."
            slot==0 && socket!=0 -> "Stand on the gold mark. Fit Lumen in the ring, two tiles "+(if(socket<0)"west" else "east")+" and four above the ground. Its light brings the seed keepers back to the two firs."
            slot==1 && restored -> "Twin lamps lit. Stand on the stone between the keepers to recover up to 60 health when the chamber is safe. Mining either lamp ends the refuge."
            slot==1 -> "Build → Plans → Twin lamps previews the empty gold brackets. Or place Lumen by hand, three above the floor and two steps either side of center."
            linked && restored && (slot==3 || slot==8) ->
                (if(slot==3)"The lit bank halves the wait for a bite. " else "")+
                "Prismway lit. Stand on the original level between the marks to soften patrol hits and wildlife lunges. Trials are outside its protection. Either lamp still shelters you up to 60 health."
            slot==8 && socket!=0 && restored -> "Rest by the light for up to 60 health outside trials. Find a second ring west across the water. Light both and keep the line between their lamps clear to guard the crossing."
            slot==8 && socket!=0 -> "Stand on the gold mark. Place Lumen two tiles "+(if(socket<0)"west" else "east")+" and four above the ground. The glassworkers paired this gate with a lamp across the water."
            slot==3 && socket!=0 && restored -> "Refuge lit. Cast from the green mark beside open water. Fish bite in half the time. Rest nearby for up to 60 health outside trials. Taking the lamp ends both benefits for future visits."
            slot==3 && socket!=0 -> "Stand on the gold mark. Fit Lumen in the ring, two tiles "+(if(socket<0)"west" else "east")+" and four above the ground. The lamp shelters travelers and draws fish to this bank."
            slot==4 && socket!=0 && restored -> "Starwell lit. Stand on the green mark, dismounted and off the hook. Field focus returns twice as fast. A staff shows two charges on Attack. Nearby ground still offers rest up to 60 health outside trials."
            slot==4 && socket!=0 -> "The pilots once caught stars in the nets here. Set Lumen in the gold ring two tiles "+(if(socket<0)"west" else "east")+" and four above the mark to restore the Starwell. A first bite at this bank can supply the light."
            socket!=0 && restored -> "Refuge lit. Rest on the ground within two steps of the green ground mark to recover up to 60 health outside trials. Mining the lamp ends its shelter."
            socket!=0 -> "Stand on the gold ground mark. Place a Lumen block in the gold ring, two tiles "+(if(socket<0)"west" else "east")+" and four above the ground. The lamp shelters wounded travelers."
            slot==7 && restored -> "The counterweights are set. Stand on the chamber floor and hold Mine on the west copper or east iron. The hoist helps lift the load. You still need the right tool."
            slot==7 -> "Build → Plans → Pit hoist previews the missing parts. Two steps either side of the center, keep a stone footing or its natural Lumen. Fit two back panels up from each foot. Place stone in the third space on each side. Bring four timber and two stone."
            restored && slot==2 -> "The aqueduct is repaired. Check the gate and clear the channel if the wheel stops."
            restored && slot==6 -> "The vane is braced. Ride its gust toward the high shelves."
            restored && slot==5 -> "The beacon shines offshore. Cast from the marked dry bank. A green line means the beacon pays for light. Haul on the late bite for one moss."
            else -> clue.note
        }
    }
}

/** World lane only. At most one scratch page per sample, two fixed buffers per world lane.
 * Reuse the previous immutable list until Rust publishes a real change. */
internal class HorizonWindow {
    companion object {
        const val PAGE=119
        const val MAGIC=0x485a4e31
    }
    private val words=IntArray(28)
    private val last=IntArray(28)
    private var session=0L
    private var epoch=0L
    private var tick=-1L
    private var column=0
    private var seen=0
    private var onGround=false
    private var watching=false
    private var unsupported=false
    private var marks:List<HorizonMark> = emptyList()
    fun hasHoist(sid:Long)=sid==session && marks.any { it.slot==7 && it.known && it.restored }

    inline fun sample(sid:Long,time:Long,col:Int,revision:Long,mask:Int,grounded:Boolean=false,read:(IntArray)->Boolean):List<HorizonMark> {
        if(sid<=0L || time<0L) return emptyList()
        if(sid!=session || time<tick) {
            session=sid
            tick=-1L
            unsupported=false
            watching=false
            marks=emptyList()
            last.fill(0)
        }
        // No need for extra samples on most jumps. Once the two lamps
        // connect, a takeoff or landing can change protection on this tick.
        if(unsupported || tick>=0L && column==col && epoch==revision && seen==mask &&
            (!watching || onGround==grounded) && time-tick<6L)return marks
        onGround=grounded
        tick=time
        column=col
        epoch=revision
        seen=mask
        if(!read(words)) return missed()
        return decode()
    }

    private fun missed():List<HorizonMark> {
        if(!watching)return marks
        // A failed read may keep the skyline but cannot promise protection.
        tick=-1L
        if(marks.any { it.guarded }) {
            last.fill(0)
            marks=marks.map { if(it.guarded)it.copy(guarded=false) else it }
        }
        return marks
    }

    private fun decode():List<HorizonMark> {
        if(words[0]==0 && words.all { it==0 }) {
            unsupported=true
            marks=emptyList()
            return marks
        }
        if(words[0]!=MAGIC)return missed()
        if(words.contentEquals(last))return marks
        val shown=words[1]
        val connected=words[27] and 512!=0
        val guarded=words[27] and 1024!=0
        if(guarded && !connected)return missed()
        val homes=words[27] and (512 or 1024).inv()
        val pair=(1 shl 3) or (1 shl 8)
        // Only accept the extension with the two matching, visible lamps.
        if(connected && ((words[2] and words[23] and words[24] and pair)!=pair ||
            words[20].toLong()-words[10]!=10L || words[11]!=words[21]))return missed()
        if(shown !in 0..511 || words[2] and shown!=words[2] || words[3] ushr 27!=0 ||
            words[22] and words[23]!=words[22] || words[25] and words[26]!=0 || homes and words[24]!=homes)return missed()
        for(i in 23..26)if(words[i] and shown!=words[i])return missed()
        val next=ArrayList<HorizonMark>(Integer.bitCount(shown))
        for(i in 0..8) {
            val bit=1 shl i
            if(shown and bit==0)continue
            val x=words[4+2*i]
            val y=words[5+2*i]
            if(!NightHeading.inBounds(x,y))return missed()
            val side=when {
                words[23] and bit==0 -> 0
                words[22] and bit!=0 -> 1
                else -> -1
            }
            val direction=when {
                words[25] and bit!=0 -> -1
                words[26] and bit!=0 -> 0
                else -> 1
            }
            next.add(HorizonMark(i,x,y,words[3] ushr (3*i) and 7,
                words[24] and bit!=0,words[2] and bit!=0,side,direction,homes and bit!=0,
                connected && pair and bit!=0,guarded && pair and bit!=0))
        }
        words.copyInto(last)
        watching=connected
        marks=next
        return next
    }
}
