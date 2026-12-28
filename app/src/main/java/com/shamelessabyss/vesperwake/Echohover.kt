// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Rust identifies the passage. The bat traces its open air, never the sealed room below. */
internal class Echohover private constructor(val plug:Int,val floor:Int,val side:Int,val lamp:Int,
    val landing:Int,val exit:Int,val roof:Int,val phase:Int,val ready:Boolean) {
    val hint:String get() {
        val ledge=if(exit>0)"right" else "left"
        val start=if(ready)"Cut the singing stone at $plug, $floor."
            else "Stand between the lamp and the ringing stone at $plug, $floor."
        val climb=if(landing-floor<=4 && (plug-lamp)*side==2)
            "For a flat, dry room, try Lumen two steps either side of the gap before cutting. Jump between the bats."
            else "Keep your grapple ready for the climb out."
        return "$start The drop is ${landing-floor} blocks. Walk two steps $ledge at the bottom. $climb"
    }

    // Never call on a new observation, another passage, a paused frame or a long jump in time.
    fun callsAfter(old:Echohover?):Boolean = old!=null && old.plug==plug && old.floor==floor &&
        old.lamp==lamp && old.roof==roof && old.phase<120 && phase>=120 && phase-old.phase<=12

    fun draw(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,animate:Boolean):Boolean {
        if(!b.artReady || !b.canFitScene(LIMIT) || u !in 1f..2048f || !mx.isFinite() ||
            !my.isFinite() || mx<=0 || my<=0)return false
        val t=if(animate)phase else 128
        val travel=when {
            t<40 -> 0
            t<112 -> t-40
            t<176 -> 72
            else -> (240-t)*72/64
        }
        val down=smooth(travel,40)
        val cross=smooth(travel-40,32)
        val frame=when {
            t<40 -> t/10
            travel<16 -> 4+travel/4
            else -> 8+((t+16)/4)%8
        }
        val x=mx+(plug+.5-cx).toFloat()*u
        val y=my+(floor-cy).toFloat()*u
        val scale=.64f+.36f*cross
        val flutter=if(animate && frame>=8)(kotlin.math.abs(frame-12)-2)*.04f else 0f
        val bx=x+u*((lamp+side-plug)*(1f-cross)-side*.25f*cross)
        val by=y+u*((roof-floor+.32f)*(1-down)+(-1.60f+flutter)*down)
        if(!(bx> -u && bx<2*mx+u && by> -u && by<2*my+u))return false
        if(!EchohoverArt.draw(b,bx,by,u*scale,(side<0) xor (t>=176),frame))return false

        // Downstroke, spreading wave, then a tiny answer from the two edges of the plug.
        // No underground outline. The rim goes gold only inside actual pick reach.
        if(t in 112..175) {
            val ink=if(ready)0xffffdf86.toInt() else 0xff9bedf5.toInt()
            val age=(t-88)%32
            val flare=if(age in 12..20)0xfffffcda.toInt() else ink
            fun fleck(dx:Float,dy:Float,w:Float,h:Float,color:Int) {
                val l=x+dx*u
                val top=y+dy*u
                b.gradient(l,top,l+w*u,top+h*u,color,color)
            }
            for(d in -1..1 step 2) {
                fleck(d*.365f-.105f,-.055f,.21f,.07f,flare)
                fleck(d*.44f-.03f,-.14f,.06f,.10f,flare)
            }
            if(age<=20) {
                val distance=if(age<=12)age/12f else 1f-(age-12)/16f
                val wave=-1.28f+1.18f*distance
                val mid=-side*.12f*(1-distance)
                val span=.08f+.14f*distance
                val color=if(age<=12)0xffa4f6fa.toInt() else 0xffefc9ff.toInt()
                fleck(mid-span,wave,2*span,.056f,color)
                for(d in -1..1 step 2) {
                    fleck(mid+d*(span+.05f)-.05f,wave-.05f,.10f,.056f,color)
                    fleck(mid+d*(span+.13f)-.03f,wave-.118f,.06f,.07f,color)
                }
            }
        }
        return true
    }

    companion object {
        const val LIMIT=EchohoverArt.LIMIT+9
        private fun smooth(at:Int,span:Int):Float {
            val f=at.coerceIn(0,span).toFloat()/span
            return f*f*(3-2*f)
        }
        fun read(p:IntArray):Echohover? {
            if(p.size!=28 || p[15]!=0x45434831)return null
            val x=p[16]
            val y=p[17]
            val d=p[18]
            val e=p[22]
            if(x !in -65536..65535 || y !in -4096..4095 || d!=1 && d!= -1 ||
                p[19] !in -65536..65535 || (x-p[19])*d !in 2..4 || p[20]!=y-1 ||
                p[21] !in -4096..4095 || p[21]-y !in 3..8 || e!=1 && e!= -1 ||
                p[23] !in -65536..65535 || p[23]!=x+2*e || p[24] !in -4096..4095 ||
                y-p[24] !in 3..10 || p[25]!=0 || p[26] !in 0..239 || p[27] !in 0..1)return null
            return Echohover(x,y,d,p[19],p[21],e,p[24],p[26],p[27]==1)
        }
    }
}
