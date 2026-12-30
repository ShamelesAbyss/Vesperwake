// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/** One small tussock per vacant Rust VRG1 root. The seedheads, blades and
 * flowers share a silhouette, a contact line and a single background quad. */
internal object GroundCover {
    // Two rows of five bends per habitat in the unused end of the Sailstep
    // row. Keep the two-texel margin on all four sides of every cut.
    const val X=720
    const val Y=468
    const val DX=30
    const val DY=26
    private const val W=DX-4
    private const val H=DY-4
    private const val BENDS=5
    private val beds=arrayOf(
        // shadow, blade, sunlit edge, petal, heart
        intArrayOf(0x224455,0x418775,0xa0d990,0xffae65,0xffefad), // Lanternfen
        intArrayOf(0x3f4c44,0x7a9952,0xd9d684,0xf78489,0xffedb0), // Windgrass
        intArrayOf(0x23394b,0x407b72,0x91c798,0xe2c4fc,0xffefbc), // Cloudpine
        intArrayOf(0x3c4264,0x6f91bc,0xc3def0,0xa899e3,0xf5ffff), // Rimepeak
        intArrayOf(0x6c3947,0xb16d43,0xedb44f,0xf35b49,0xffdf8b), // Sunscar
        intArrayOf(0x26304f,0x447980,0x96c6c7,0xce687f,0xffb291), // Dreadtide
        intArrayOf(0x403459,0x666da7,0xa0e1d9,0xd392cf,0xfff0ff)  // Auroral Sea
    )
    val endX get()=X+beds.size*BENDS*DX

    /** Run after dressing and baking the real sheet. Reject a future pose
     * even if its overlapping pixels are transparent. Never erase a cut. */
    fun install(sheet:ByteArray):Boolean {
        if(endX>TrailSheet.WIDTH || Y+DY*2>TrailSheet.HEIGHT ||
            sheet.size!=TrailSheet.WIDTH*TrailSheet.HEIGHT*4)return false
        for(p in TrailPose.entries)if(p!=TrailPose.NORMAL && TrailSheet.top(p)+50>Y &&
            TrailSheet.left(p)+34>X && TrailSheet.left(p)-2<endX)return false
        for(y in Y until Y+DY*2) {
            val start=y*TrailSheet.WIDTH
            for(i in (start+X)*4 until (start+endX)*4)if(sheet[i]!=0.toByte())return false
        }
        for(bed in beds.indices)for(flower in 0..1)for(bend in -2..2)
            tuft(sheet,bed,flower,bend)
        return true
    }

    private fun tuft(sheet:ByteArray,bed:Int,flower:Int,bend:Int) {
        val ox=X+(bed*BENDS+bend+2)*DX+2
        val oy=Y+flower*DY+DY-3
        val colors=beds[bed]
        fun dot(x:Int,h:Int,ink:Int) {
            if(x !in 0 until W || h !in 0 until H)return
            val i=((oy-h)*TrailSheet.WIDTH+ox+x)*4
            val c=colors[ink]
            sheet[i]=(c shr 16).toByte()
            sheet[i+1]=(c shr 8).toByte()
            sheet[i+2]=c.toByte()
            sheet[i+3]=-1
        }
        // Delay bending at the heel. The outer leaves arch further out
        // and catch the light on their last few pixels.
        fun blade(root:Int,rise:Int,arc:Int,bud:Boolean) {
            var tip=root
            for(h in 0..rise) {
                val f=(h-2).coerceAtLeast(0).toFloat()/(rise-2)
                val x=root+((arc+bend*rise/10f)*f*f).roundToInt()
                val color=when {
                    h+2>=rise -> 2
                    h<(root+bed)%4 -> 0
                    else -> 1
                }
                if(h in 2 until rise/2 && root%2==0)dot(x-1,h,0)
                if(h>0 && abs(x-tip)>1)dot((tip+x)/2,h,color)
                dot(x,h,color)
                tip=x
            }
            if(!bud)return
            val out=if(arc<0)-1 else 1
            fun pin(dx:Int,dy:Int,ink:Int)=dot(tip+out*dx,rise+dy,ink)
            when {
                flower==0 -> { // A comb of pale awns.
                    pin(1,0,2);pin(0,1,2);pin(1,2,2)
                    if(bed==1 || bed==4){pin(-1,-1,2);pin(2,3,2)}
                }
                bed==0 -> { // Pendant cups on hooked stems.
                    pin(1,1,2);pin(2,0,3);pin(1,-1,3);pin(2,-1,4);pin(2,-2,3)
                }
                bed==1 || bed==4 -> { // The Sunscar fan opens wider than the poppies.
                    for(i in -1..1)pin(i,0,3)
                    pin(-1,1,3);pin(1,1,3);pin(0,1,4)
                    if(bed==4){pin(-2,1,3);pin(2,1,3);pin(0,2,4)}
                }
                bed==5 -> { // Paired coral beads.
                    pin(-1,-1,3);pin(0,0,3);pin(1,1,3);pin(1,2,4)
                }
                else -> { // Woodland stars, ice crystals and sea asters.
                    for(i in -1..1 step 2) {
                        pin(i,0,3);pin(0,i,3)
                        if(bed==3)pin(i,1,4)
                        if(bed==6)pin(i*2,1,3)
                    }
                    pin(0,0,4)
                }
            }
        }
        val height=when(bed) { 0,5 -> 18; 3,4 -> 12; else -> 16 }
        blade(13,height,if(bed%2==0)-1 else 2,true)
        blade(9,height-4,-3,true)
        blade(16,height-3,3,flower==1)
        for(i in 0..9) {
            val side=if(i%2==0)-1 else 1
            val root=13+side*(i/2+1)
            val rise=6+(i*7+bed*5+flower*2)%6-i/3
            blade(root,rise,side*(2+(i+bed)%4),false)
        }
    }

    fun draw(b:LumenQuadBatch,col:Int,bank:Int,climate:Int,key:Int,seed:Long,
             x:Float,ground:Float,u:Float,tick:Long,day:Float,rain:Boolean,px:Double,py:Double) {
        // The Vitrial thorns and all interactive sprigs have their own art.
        val bed=if(climate<6)climate-1 else climate-2
        val coast=climate>=7
        // A shared flowering band lasts several Rust roots. Leave a few
        // leafy gaps and vary the casting direction inside each band.
        val band=(Math.floorDiv(col,22)*0x1e35a7bd) xor seed.toInt() xor (seed ushr 32).toInt()
        val flowers=(((band xor (band ushr 13)) ushr 5) and 3)<2 && (key ushr 7) and 3!=0
        val flip=key and 32!=0
        var bend=0
        var press=0f
        if(tick>0L) {
            val distance=col+.5-px
            if(abs(distance)<.92 && abs(py+.72-bank)<.48)
                press=((1-abs(distance)/.92)*(1-abs(py+.72-bank)/.48)).toFloat()
            val wind=sin((tick%600)*.0314159265359-col*.31+((key ushr 3) and 3)*.17)
            // A missing Hero position leaves the wind alone. Do not feed
            // the optional NaN marker through a multiply or a pixel round.
            val brush=if(press>0f)distance*press*7 else 0.0
            bend=(wind*(if(rain)1.85 else 1.18)+brush).roundToInt().coerceIn(-2,2)
        }
        val width=u*(if(coast)1f else 1.14f)
        val height=u*(.68f+((key ushr 4) and 7)*.032f)*(1f-.38f*press)
        val l=(X+(bed*BENDS+2+if(flip)-bend else bend)*DX+2)*TrailSheet.U
        val r=l+W*TrailSheet.U
        val t=(Y+(if(flowers)DY else 0)+2)*TrailSheet.V
        val sun=day.coerceIn(0f,1f)*(if(rain).76f else 1f)
        val tint=0xff000000.toInt() or ((114+141*sun).toInt() shl 16) or
            ((133+122*sun).toInt() shl 8) or (181+74*sun).toInt()
        val before=b.count
        b.textured(x-width*.5f,ground-height,x+width*.5f,ground+.02f*u,
            if(flip)r else l,t,if(flip)l else r,t+H*TrailSheet.V,tint,LumenQuadBatch.TEX_SURVEYOR)
        if(b.count>before)b.groundCoverCuts++
    }
}
