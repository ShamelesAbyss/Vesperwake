// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** One immutable reading of a local cave. Rust owns light, tool tier,
 * line of sight and mineral depletion. No retargeting or retained scratch. */
internal class Chandelier private constructor(private val x:Int,private val y:Int,
    val stage:Int,private val variation:Int,private val mineral:Int,
    private val dx:Int,private val dy:Int,private val phase:Int,private val interval:Int=0,
    val well:Int=0,private val remaining:Int=0) {
    fun drawWell(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,
                 heroY:Double,animate:Boolean) {
        if(!pan || well==0)return
        Wellrise.draw(b,well,remaining,phase,dx,mx+((x+.5-cx)*u).toFloat(),
            my+((y-cy)*u).toFloat(),mx,my,u,my+((heroY-cy)*u).toFloat(),animate)
    }
    val tuned get()=interval!=0
    val overtoneHint get()="Three empty copper sockets are singing. Follow the sparks to the "+
        (if(dx>0)"right" else "left")+" and mine iron at "+(x+dx)+", "+(y+dy)+
        ". Keep the lamp lit and the pit dry to recover one copper with the iron."
    val reef get()=variation==3
    val sun get()=variation==4
    val fossil get()=variation==5
    val pan get()=variation==6
    val mural get()=sun || fossil || pan
    fun sealAt(tx:Int,ty:Int)=pan && stage==3 && x==tx && y==ty
    val washHint:String get() {
        val toward=if(dx>0)"left" else "right"
        when(well) {
            1 -> return "Light the brass corners at "+(x+dx)+", "+(y-4)+
                " with one Lumen. Fish the wash with one moss for oil. Stand in the middle of the wet bank."
            2 -> return "Jump from the wet bank to ride the light. Steer onto a rim as daylight breaks. Jump again to brake."
            3 -> return "Keep to the shaft. Step onto either rim at the crest. Jump again to brake."
        }
        if(mineral==1)return "The bank screens the loose sand. Edge a little $toward until the marked cut is clear."
        return when(stage) {
            0 -> "Keep the clay beneath the shell intact. Dig the marked cup beside it. Bring one stone to line the bottom."
            1 -> "Cut one layer deeper beneath the cup. Keep the bank under your feet."
            2 -> "Set one stone at the bottom of the cup. Leave the space above it open to catch the wash."
            3 -> "Cut the seal under the shell to the $toward. Stand back on the bank. The first wash carries two flint."
            4 -> "The pan is filling. Follow the blue line to see the water rise."
            else -> "Stand in the wash with one moss. Choose Fish and wait for the golden scale. Recover the lining for stone and make a knife with two flint."
        }
    }
    val whaleHint:String get() {
        val ore=if(mineral==2)"copper" else "iron"
        val tool=if(mineral==2)"flint knife" else "copper pick"
        val side=if(dx>0)"right" else "left"
        return when(stage) {
            2 -> "Mine the $ore under the falling tear. Keep space for one Lumen. The eye goes dark for good when the stone comes away."
            1 -> "Use a $tool or better. Stand between the lamp and the eye to reach the $ore. Keep the chamber open."
            else -> "Follow the skull down to the $ore. Set one Lumen on the floor two steps to the $side. Leave one space to stand between them."
        }
    }
    val solarHint get()=when(stage) {
        2 -> "Cut under the gold arrow for stone and crystal. To keep the lift, leave the crystal intact. Fire a Yew or Marrow bow straight down while falling over it."
        1 -> "Stand between lamp and crystal to line up a cut. Or jump over the crystal and aim a Yew or Marrow bow straight down as you fall. A fresh shot lifts you once before landing."
        else -> "Look for a crystal in the floor below the wheel. Set a Lumen two steps to one side, on the same ledge. Leave one stone between them."
    }
    companion object {
        const val PAGE=126
        fun read(p:IntArray):Chandelier? {
            if(p.size!=28 || p[7] !in 0..239)return null
            if(p[0]==0x53494c31) {
                val stage=p[3]
                if(p[1] !in -65536..65535 || p[2] !in -4096..4095 || stage !in 0..5 ||
                    p[4]!=1 && p[4]!=-1 || p[8] !in 0..1000 || p[9] !in 0..1000 ||
                    p[11] !in 0..1 || p[11]==1 && stage!=0 && stage!=1 && stage!=3)return null
                if(stage<4) {
                    val tx=if(stage==3)p[1] else p[1]+p[4]
                    val ty=if(stage==1 || stage==2)p[2]+1 else p[2]
                    if(p[5]!=tx || p[6]!=ty || p[8]!=0 || p[9]!=0)return null
                } else if(p[5]!=0 || p[6]!=0 || (stage==5)!=(p[9]==1000))return null
                val well=p[12]
                if(well !in 0..3 || well!=0 && (stage!=5 || p[8]!=1000 || p[9]!=1000) ||
                    (if(well==3)p[13] !in 1..63 else p[13]!=0))return null
                return Chandelier(p[1],p[2],stage,6,p[11],p[4],p[9],p[7],well=well,remaining=p[13])
            }
            if(p[3] !in 0..2)return null
            if(p[0]==0x57484c31) {
                if(p[1] !in -65536..65535 || p[2] !in -4096..4095 || p[8] !in 2..3 ||
                    (p[4]!=1 && p[4]!=-1) || p[5]!=p[1]+2*p[4] || p[6]!=p[2]-1)return null
                return Chandelier(p[1],p[2],p[3],5,p[8],p[4],0,p[7])
            }
            if(p[0]==0x53554e31) {
                if(p[1] !in -65536..65535 || p[2] !in -4096..4095 || p[8]!=0 ||
                    (if(p[3]==0)p[4]!=0 else p[4]!=1 && p[4]!=-1))return null
                if(p[3]==2) {
                    if(p[5]!=p[1]+p[4] || p[6]!=p[2])return null
                } else if(p[5]!=0 || p[6]!=0)return null
                return Chandelier(p[1],p[2],p[3],4,0,p[4],0,p[7])
            }
            if(p[0]!=0x43484e31 || p[8] !in 0..3)return null
            val link=p[9]
            if(link!=0 && (p[3]!=2 || p[4]!=3 || p[8]==3 || link!=8 && link!= -8 ||
                p[1] !in -65536..65535 || p[2] !in -4096..4095))return null
            if(p[3]!=2) {
                if(p[4]!=0 || p[5]!=0 || p[6]!=0)return null
                return Chandelier(p[1],p[2],p[3],p[8],0,0,0,p[7])
            }
            val dx=p[5].toLong()-p[1]
            val dy=p[6].toLong()-p[2]
            if(p[4] !in 1..3 || dx !in -4L..4L || when {
                dx==0L -> dy!= -1L && dy !in 3L..6L
                else -> dy!=2L && (dy!=1L || dx in -1L..1L)
            })return null
            if(link!=0 && (dy!=1L || dx*link>=0))return null
            return Chandelier(p[1],p[2],2,p[8],p[4],dx.toInt(),dy.toInt(),p[7],link)
        }
    }

    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean,glow:Boolean=false) {
        if(u !in 1f..2048f || !b.canFitScene(1))return
        val px=mx+((x+.5-cx)*u).toFloat()
        val py=my+((y-cy)*u).toFloat()
        if(mural) {
            val span=if(fossil)7*u else 5*u
            if(!(px> -span && px<mx*2+span && (py>0 || pan && py> -2*u) && py<my*2+10*u))return
            val i=b.count*16
            b.rect(px,py,u,phase.toFloat(),0,8)
            b.floats[i+4]=stage.toFloat()
            b.floats[i+5]=dx.toFloat()
            b.floats[i+8]=if(animate)1f else 0f
            if(pan)b.floats[i+6]=dy.toFloat()
            b.floats[i+15]=(if(pan)14f else if(fossil)12f else 10f)+(if(glow)1f else 0f)
            return
        }
        if(!(px> -1.5f*u && px<mx*2+1.5f*u && py<my*2 && py+3*u>0))return
        val i=b.count*16
        b.rect(px,py,u,phase.toFloat(),0,8)
        b.floats[i+4]=stage.toFloat()
        b.floats[i+5]=variation.toFloat()
        b.floats[i+6]=mineral.toFloat()
        b.floats[i+7]=interval.toFloat()
        b.floats[i+8]=if(animate)1f else 0f
        b.floats[i+9]=dx.toFloat()
        b.floats[i+10]=dy.toFloat()
        b.floats[i+15]=9f
    }
}
