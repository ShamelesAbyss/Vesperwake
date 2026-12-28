// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object SpindleChecks {
    fun verify() {
        val rod=1 shl 27
        val wild=IntArray(28).apply { this[0]=0x574c4431 }
        fun frame(r:Int):LeviathanScene {
            val a=intArrayOf(0x4c455631,0,0,0,0,r shl 16,0,0)
            return checkNotNull(LeviathanScene.decode(a,8,wild))
        }
        fun kit(amount:Int=120,spell:Int=0,worn:Int=rod,guard:Int=0)=RootsPanel(
            1,IntArray(28).apply { this[7]=100 },IntArray(28),IntArray(28),worn=worn,
            guarding=guard,focusWord=0x600 or amount,castWord=spell)
        val vec=(-80 shl 16) or (-60 and 65535)
        val s=checkNotNull(SpellSpindle.paid(9,30,16,vec,30,kit()))
        check(s.left==true && SpellSpindle.facing(0,s,false))
        check(SpellSpindle.paid(9,30,16,0,30,kit())==null)
        check(SpellSpindle.paid(9,30,16,vec,30,kit(59))==null)
        check(SpellSpindle.paid(9,30,16,vec,27,kit())==null)
        check(SpellSpindle.paid(9,30,16,vec,30,kit(worn=2))==null)
        val fromRim=checkNotNull(SpellSpindle.paid(9,30,16,vec,29,kit(58)))
        check(fromRim.current(9,30,16,frame(14),kit(8192)))
        check(!s.current(10,30,16,frame(14),kit(60)))
        check(!s.current(9,30,17,frame(14),kit(60)))
        check(!s.current(9,30,16,frame(14),kit()))
        check(!s.current(9,30,16,frame(13),kit(60)))
        check(!s.current(9,44,16,frame(14),kit(74)))
        fun volley(speed:Int,flag:Int=0,counter:Int=0):LeviathanScene {
            val a=IntArray(26)
            a[0]=0x4c455631
            a[1]=3
            a[5]=(14 shl 16) or (counter shl 8)
            for(i in 8..20 step 6) {
                a[i]=1539 or (if(i==20)flag else 0)
                a[i+3]=speed
                a[i+4]=(i-14)*4
            }
            return checkNotNull(LeviathanScene.decode(a,26,wild))
        }
        val narrow=volley(-1305)
        check(narrow.needleRelease(0.0,0.0) && !volley(845).needleRelease(0.0,0.0))
        check(!volley(1305,1 shl 16).needleRelease(0.0,0.0) && !volley(1305,1 shl 24).needleRelease(0.0,0.0))
        check(!volley(1305,counter=1).needleRelease(0.0,0.0) && !volley(Int.MIN_VALUE).needleRelease(0.0,0.0))
        val needle=checkNotNull(SpellSpindle.paid(9,30,16,vec,30,kit(),narrow,0.0,0.0))
        check(!narrow.needleRelease(.05,0.0) && !narrow.needleRelease(0.0,-.1))
        check(!narrow.needleRelease(Double.NaN,0.0))
        check(SpellSpindle.paid(9,30,16,vec,30,kit(),narrow)?.needle==false)
        val shield=kit(60,guard=8)
        check(needle.needle && !s.needle && needle.current(9,30,16,narrow,shield))
        check(SpellSpindle.layer(TrailPose.BRACE,shield,true,false,needle,narrow)==TrailPose.CHANNEL_0)
        check(SpellSpindle.layer(TrailPose.BRACE,shield,true,false,s,narrow)==TrailPose.BRACE)
        check(SpellSpindle.layer(TrailPose.BRACE,shield,false,false,needle,narrow)==TrailPose.BRACE)
        val seen=mutableSetOf<Int>()
        val b=LumenQuadBatch(90,15)
        val small=LumenQuadBatch(20,15)
        fun paint(body:TrailPose,word:Int) {
            seen.add(body.slot)
            for(left in listOf(false,true)) {
                b.clear()
                SpellSpindle.thread(b,body,word,0f,0f,32f,left)
                check(b.count==when(body.spellStep){in 0..4->10;in 6..9->9;else->0})
                SpellSpindle.thread(small,body,word,0f,0f,32f,left)
                check(small.count==0)
            }
        }
        for(i in 0..13) {
            val f=frame(14-i)
            val body=if(i<11)TrailPose.LUNGE else TrailPose.COIL
            for(rate in 1..2) {
                val gear=kit(60+i*rate)
                check(s.current(9,30L+i,16,f,gear))
                val a=SpellSpindle.layer(body,gear,true,false,s,f)
                check(a.slot in 122..127)
                paint(a,0)
                check(SpellSpindle.layer(body,gear,false,false,s,f)==body)
                check(SpellSpindle.layer(body,gear,true,false,null,f)==body)
            }
            for(kind in 6..11) {
                val word=(0xe5 shl 16) or (i shl 4) or kind
                val h=kit(spell=word,worn=if(kind==6)rod else 1)
                val p=SpellSpindle.layer(TrailPose.NORMAL,h,true,true,null,null)
                check(SpellSpindle.facing(word,null,false))
                check(p.slot in (if(kind==6)122..127 else 116..121))
                paint(p,word)
                val jump=TrailPose.AIR_LAUNCH
                check(SpellSpindle.layer(jump,h,true,true,null,null)==jump)
            }
        }
        check(seen==(116..127).toSet())
        val bloom=(36 shl 16) or (6 shl 12) or (1 shl 4) or 7
        val guard=kit(spell=bloom,guard=9)
        check(SpellSpindle.huntAge(bloom)==7)
        check(SpellSpindle.layer(TrailPose.BRACE,guard,true,true,null,null)==TrailPose.CAST_3)
        for(w in listOf(0,bloom-2,bloom+5,bloom or (15 shl 12),7,6 shl 12 or 7))
            check(SpellSpindle.huntAge(w)<0)
    }
}
