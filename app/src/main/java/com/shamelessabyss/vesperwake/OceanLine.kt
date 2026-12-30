// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.sin

/** Optional art below the admitted float. Rust selects the sea, offer and
 * timing. The animation clock only moves fins, light and slack on the hook. */
internal object OceanLine {
    private const val AURORA=1 shl 17
    private const val DREAD=2 shl 17
    private const val SEA=AURORA or DREAD
    private const val LATE=1 shl 19
    private const val DARK=1 shl 20
    private const val FULL=1 shl 21
    private const val BAIT=2048
    private const val BITE=1024
    private const val CAST=512
    private const val BANK=256
    private const val CRAB=1 shl 27
    private const val PEARL=1 shl 28
    private const val CLIMB=CRAB or CAST or BITE or BAIT or LATE

    // The hook follows the exact cast. Animation time never selects a reward.
    // Require an admitted Dredge verb and a real, nonzero float offset.
    private fun climbing(f:Int):Boolean {
        val dx=(f ushr 12 and 7)-2
        return beacon(f) && f and CLIMB==CLIMB && f and (FULL or (1 shl 25))==0 &&
            dx in -2..2 && dx!=0 && (f ushr 15 and 3)<3
    }

    private fun offered(p:IntArray)=p.size==28 && p[0]==RootsPanel.QUERY &&
        p[7] in 1..100 && (3..6).any { p[it]==175 }
    fun crab(p:IntArray)=offered(p) && climbing(p[27])
    fun pearl(p:IntArray)=crab(p) && p[27] and PEARL!=0
    fun tagged(f:Int)=f and (CRAB or PEARL)!=0

    // Called only on the detached, accepted pre-haul page. The refreshed
    // page already has an empty line and cannot identify a two-ore haul.
    fun receipt(p:IntArray):String?=when {
        !offered(p) || tagged(p[27]) && !crab(p) -> null
        pearl(p) -> "Brineglass   /   +2 copper ore"
        else -> "Salvaged   /   +1 copper ore"
    }

    // Market bit 25 comes from Rust. Bits 22..24 still describe the loft.
    fun lantern(f:Int)=f and BANK!=0 && f and (1 shl 25)!=0 && f and SEA==0

    // Market bit 19 is LATE at sea. Only inland, outside the Siltbell
    // pan, does it describe shade locked to this offered or active cast.
    private const val SHADE=1 shl 19
    private const val OTHER_CATCH=SEA or DARK or FULL or (1 shl 26) or CRAB or PEARL or (1 shl 29) or (1 shl 30)
    // A resident on the bank is not a promise to watch every cast. Pair
    // BAN1 with the live inland cast and let all bite prompts take priority.
    fun watched(p:IntArray,stage:Int):Boolean {
        if(stage!=1 || p.size!=28 || p[0]!=RootsPanel.QUERY || p[7] !in 1..100)return false
        val f=p[27]
        return f>=0 && f and (BANK or CAST or BITE or BAIT or OTHER_CATCH)==(BANK or CAST or BAIT) &&
            (f ushr 12 and 7).let { it==1 || it==3 } && (f ushr 15 and 3)<3
    }

    fun shaded(p:IntArray):Boolean {
        if(p.size!=28 || p[0]!=RootsPanel.QUERY || p[7] !in 1..100)return false
        val f=p[27]
        if(f<0 || f and (BANK or SHADE or OTHER_CATCH)!=(BANK or SHADE))return false
        if(f and CAST==0)return f and BAIT!=0 && f and (BITE or (31 shl 12))==0 &&
            (3..6).any { p[it]==169 }
        val dx=(f ushr 12 and 7)-2
        return dx in -2..2 && dx!=0 && (f ushr 15 and 3)<3 && (3..6).none { p[it]==169 }
    }

    // Bit 26 is quoted by the exact surveyed bank when its two piers
    // and the lamp are intact. No drawing state can grant the saving.
    fun beacon(f:Int)=f and BANK!=0 && f and SEA==DREAD && f and DARK==0 && f and (1 shl 26)!=0

    fun present(f:Int)=f and BANK!=0 && (f and SEA==AURORA || f and SEA==DREAD)

    // Read the exact TerrainLayers word sent to Vulkan. In eidolith_beds.hpp
    // bit 13 marks an edge, water is bed 1 and 255 is an uncut full cell.
    // A solid foreground, another bed or a cropped row cannot support a float.
    fun fill(ids:ShortArray,left:Int,top:Int,cols:Int,x:Int,y:Int):Int {
        if(cols !in 1..128 || ids.size !in cols..cols*128 || ids.size%cols!=0)return 0
        val col=x-left
        val row=y-top
        if(col !in 0 until cols || row !in 0 until ids.size/cols)return 0
        val id=ids[row*cols+col].toInt()
        if(id and 0xdf00!=0x4100)return 0
        val sprite=id and 255
        return when(sprite) {
            255 -> 15
            in 240..254 -> sprite-239
            else -> 0
        }
    }

    fun title(p:IntArray):String {
        val f=p[27]
        val sea=if(f and SEA==AURORA)"Auroral Sea" else "Dreadtide"
        val phase=when {
            pearl(p) -> "Pearl raised"
            crab(p) -> "Crab climbing"
            f and BITE!=0 -> if(f and LATE==0)"First bite" else "Late bite"
            f and CAST!=0 -> "Line out"
            else -> "Life "+p[7]
        }
        return "$sea   /   $phase"
    }

    fun hint(p:IntArray):String {
        val f=p[27]
        val aurora=f and SEA==AURORA
        return when {
            f and BAIT==0 -> "Bring 1 moss per catch"
            f and FULL!=0 -> if(aurora)"Net needs room for 2 Lumen" else "No room for copper ore"
            f and DARK!=0 -> "Reel once for light, then cast again"
            pearl(p) -> "Haul 2 copper ore   /   1 moss"
            crab(p) -> "1 moss   /   Wait for the pearl"
            (3..6).any { p[it]==174 } -> "Net the shoal now for 1 moss"
            (3..6).any { p[it]==175 } -> if(beacon(f))"Beacon lit   /   Haul for 1 moss"
                else "Haul copper ore for 1 moss + 1 Lumen"
            f and BITE!=0 && aurora -> "Shoal gone   /   Reel for 1 Lumen"
            f and BITE!=0 && f and LATE!=0 -> "Check your pack before hauling"
            aurora -> "Net at first bite for 2 Lumen"
            beacon(f) -> "Beacon lit   /   Wait for late bite"
            else -> "Wait for late bite   /   1 moss + 1 Lumen"
        }
    }

    // One split-tail minnow noses toward the float opposite a fallen leaf.
    // Stay within the top quarter of the tile even at the minimum 4/15 fill.
    // Draw behind the float and leave its five remaining quads untouched.
    fun drawMinnow(p:IntArray,b:LumenQuadBatch,x:Float,y:Float,u:Float,tick:Long):Boolean {
        if(!shaded(p) || p[27] and CAST==0 || tick<0L || !b.canFitScene(13+5) ||
            !x.isFinite() || !y.isFinite() || u !in 1f..2048f)return false
        val f=p[27]
        val bite=f and BITE!=0
        val step=u/32f
        val dir=if((f ushr 12 and 7)<2)-1f else 1f
        val sway=if(tick==0L)0f else sin((tick%120L)*.05235988f)
        val ink=0xff192445.toInt()
        val glint=if(lantern(f))0xffffd575.toInt() else 0xffc1ffcf.toInt()
        fun pixel(l:Float,t:Float,w:Float,h:Float,c:Int) {
            val left=if(dir<0f)-l-w else l
            b.rect(x+left*step,y+t*step,x+(left+w)*step,y+(t+h)*step,c)
        }
        val leaf=-14f+.65f*sway
        pixel(leaf,1f,6f,3f,0xff1b635b.toInt())
        pixel(leaf-1f,0f,4f,2f,glint)
        pixel(leaf+2f,1f,4f,2f,0xff6fdf96.toInt())
        pixel(leaf+5f,3f,2f,1f,glint)
        val l=if(bite)2f else 3f+sway
        val t=if(bite).5f else 2f
        val fin=if(bite)0xffff9a58.toInt() else 0xff55cab8.toInt()
        pixel(l+9f,t+.5f+.5f*sway,3f,2f,fin)
        pixel(l+9f,t+3.5f+.5f*sway,3f,2f,fin)
        pixel(l+8f,t+2f,2f,2f,ink)
        pixel(l,t+1f,9f,4f,ink)
        pixel(l+2f,t,5f,6f,ink)
        pixel(l+1f,t+1f,7f,3f,fin)
        pixel(l+2f,t+4f,5f,1f,0xffffefd1.toInt())
        pixel(l+4f,t+2f,5f,1f,glint)
        pixel(l+1f,t+2f,1.5f,1.5f,ink)
        return true
    }

    fun drawCast(p:IntArray,b:LumenQuadBatch,x:Float,y:Float,u:Float,tick:Long,fill:Int) {
        if(!crab(p)) {
            draw(p[27],b,x,y,u,tick,fill)
            return
        }
        // Keep the second cell clear for the shell and put its command
        // after the chain. Never spend reserved HUD space on either part.
        if(!b.canFitScene(2) || !x.isFinite() || !y.isFinite() || u !in 1f..2048f ||
            fill !in 4..15 || tick<0L)return
        val f=p[27]
        val hook=y+u*(1f+fill/15f)*.60f
        b.rect(x-.022f*u,y,x+.022f*u,hook,0xffffce72.toInt())
        val i=b.count*16
        b.rect(x,y,u,(tick%240L).toFloat(),0,8)
        b.floats[i+4]=if(f and PEARL!=0)1f else 0f
        b.floats[i+5]=if((f ushr 12 and 7)<2)-1f else 1f
        b.floats[i+8]=if(tick==0L)0f else 1f
        b.floats[i+9]=fill.toFloat()
        b.floats[i+15]=8f
    }

    fun draw(f:Int,b:LumenQuadBatch,x:Float,y:Float,u:Float,tick:Long,fill:Int=15) {
        if(f and CAST==0 || !u.isFinite() || u<=0f || fill !in 4..15)return
        if(lantern(f)) {
            // y is the measured surface. The fish extends less than a quarter
            // tile below it, even at Rust's shallowest admitted depth (4/15).
            if(!b.canFitScene(7))return
            val bite=f and BITE!=0
            val drift=sin((tick%120)*.05235988f)
            val cx=x+drift*u*(if(bite).04f else .18f)
            val cy=y+u*(if(bite).086f else .15f)
            val teal=0xff31506a.toInt()
            val silver=if(bite)0xffffd675.toInt() else 0xff8de0cd.toInt()
            fun scale(l:Float,t:Float,r:Float,d:Float,ink:Int) =
                b.rect(cx+l*u,cy+t*u,cx+r*u,cy+d*u,ink)
            scale(-.15f,-.06f,.19f,.066f,teal)
            scale(-.11f,-.08f,.1f,-.04f,teal)
            scale(-.24f,-.075f,-.14f,.062f,silver)
            scale(-.13f,-.04f,.16f,.04f,silver)
            scale(-.055f,.02f,.09f,.058f,0xfffff2ce.toInt())
            scale(.084f,-.035f,.124f,.01f,0xff211f3f.toInt())
            scale(-.09f,-.018f,-.035f,.014f,0xff47abaf.toInt())
            return
        }
        if(!present(f) || !b.canFitScene(15))return
        val a=(tick%180)*.034906585f
        val late=f and LATE!=0
        val bite=f and BITE!=0
        val deep=0xff211f3f.toInt()
        val gold=0xffffd790.toInt()
        // Two-cell marine art starts at the float and ends above the seabed.
        val vertical=u*(1f+fill/15f)*.5f
        fun dot(l:Float,t:Float,w:Float,h:Float,color:Int) {
            b.rect(x+l*u,y+t*vertical,x+(l+w)*u,y+(t+h)*vertical,color)
        }
        // Every glyph fits within the two-cell shaft validated by Rust.
        if(f and SEA==AURORA) {
            val bright=bite && !late
            val scale=if(bright)0xff7bfce2.toInt() else 0xff5a8cac.toInt()
            repeat(3) { i->
                val pulse=sin(2*a+i*1.91f)
                val dir=if(i==1)-1f else 1f
                val fx=.17f*pulse
                val fy=(if(bright).26f else .84f)+i*.37f+sin(a+i)*.067f
                dot(fx-.17f,fy-.09f,.34f,.18f,deep)
                dot(fx-.12f,fy-.065f,.24f,.113f,scale)
                dot(fx-.22f*dir-.05f,fy-.087f,.1f,.173f,scale)
                dot(fx-.08f,fy-.13f,.12f,.06f,scale)
                dot(fx+.10f*dir-.036f,fy-.047f,.072f,.076f,if(bright)gold else deep)
            }
        } else {
            val lit=f and DARK==0
            val haul=lit && late
            val sway=sin(a*2f)*.07f
            val h=if(haul).76f else 1.49f
            val copper=if(haul)0xffff9563.toInt() else 0xff9c6263.toInt()
            val line=when {
                beacon(f) -> 0xff83ffe1.toInt()
                lit -> gold
                else -> 0xff897c93.toInt()
            }
            // Weighted hook and riveted wreck plate, drawn without a new entity.
            repeat(5) { i->dot(-.026f+i*sway/4,.07f+i*(h-.10f)/5,.052f,(h-.10f)/5,line) }
            dot(-.22f+sway,h-.10f,.44f,.29f,deep)
            dot(-.18f+sway,h-.057f,.36f,.20f,copper)
            dot(-.054f+sway,h-.065f,.108f,.21f,deep)
            for(d in -1..1 step 2) {
                dot(.116f*d+sway-.03f,h+.007f,.06f,.06f,line)
                val rise=((tick+if(d<0)17 else 0)%47)/47f
                dot(d*.31f+sway,h-.39f*rise,.053f,.05f,0xc789cfe0.toInt())
            }
        }
    }
}
