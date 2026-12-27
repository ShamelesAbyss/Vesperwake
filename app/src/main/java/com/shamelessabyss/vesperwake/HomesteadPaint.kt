// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** A distant elevation of the player's registered house. Only connected
 * roof columns and actual lights participate. The playable house always
 * comes from the terrain, with no duplicate geometry near the player. */
internal object HomesteadPaint {
    private const val KEEP=384 // Later verge, canopy and wildlife.
    private const val BASE=72
    private const val JOINERY=112
    private const val GLAZE=144
    private val slate=longArrayOf(0,0x478084,0xc06949,0x47736a,0x799cbc,
        0xb85e41,0x855898,0x804850,0x6176a1)
    private val edge=longArrayOf(0,0x98c291,0xf0b367,0xacc38c,0xdbf4ff,
        0xf3bf71,0xdbb0ff,0xf39b6a,0x98d7ef)

    private fun ease(x:Float):Float {
        val f=x.coerceIn(0f,1f)
        return f*f*(3f-2f*f)
    }

    fun draw(b:LumenQuadBatch,house:Homestead?,mx:Float,my:Float,cx:Double,cy:Double,
             u:Float,tick:Long,day:Float,rain:Boolean,budget:Int,playerX:Double,marks:Int=0) {
        val keep=KEEP+LandmarkPaint.reservation(marks,budget)
        if(house==null || !b.artReady || !b.canFitScene(keep+BASE) ||
            house.region !in 1..8 || house.boards !in 0..6 || house.roof.size!=13 ||
            house.lamps.size!=13 || !mx.isFinite() || !my.isFinite() || !u.isFinite() ||
            mx<=0 || my<=0 || u<8f || !cx.isFinite() || !cy.isFinite() ||
            !playerX.isFinite() || !day.isFinite())return
        val roof=house.roof
        val lamps=house.lamps
        for(i in 0..12) {
            if(roof[i] !in 0..12 || lamps[i] !in 0..12 || i in 5..7 && roof[i]<3)return
        }
        var left=5
        var right=7
        while(left>0 && roof[left-1]>0)left--
        while(right<12 && roof[right+1]>0)right++
        // A lantern just beyond an eave can stand on a post. A torch on
        // the next building or across a gap must never move this outline.
        val west=if(left>0 && lamps[left-1]>0)left-1 else left
        val east=if(right<12 && lamps[right+1]>0)right+1 else right
        val dx=house.x+.5-cx
        val camera=abs(dx).toFloat()
        val player=abs(house.x+.5-playerX).toFloat()
        val d=max(camera,player)
        val half=mx/u
        val near=half+(if(dx<0)east-6 else 6-west)+.5f
        if(d>=128f || min(camera,player)<=near || (dx<0)!=(house.x+.5<playerX))return
        val approach=ease((min(camera,player)-near)/7)
        val opacity=approach*ease((128f-d)/24f)
        if(opacity<1f/255)return

        var peak=0
        for(i in west..east)peak=max(peak,max(roof[i],lamps[i]))
        // Positive angular travel even as the roof shrinks. The outer edge
        // never parks at a fixed screen coordinate. Spare the centre lane
        // and leave a little room for the crossbar under a short HUD.
        val radius=max(6-west,east-6)+.5f
        val retreat=((camera-near)/(128f-near)).coerceIn(0f,1f)
        val air=min(my*.24f,u*3f)
        val ground=((house.y-cy)*u).toFloat()
        val base=my+(.16f*ground).coerceIn(-air*.5f,air*.35f)-air*(.36f+.64f*retreat)
        val tile=minOf(.68f*u,mx*.26f/radius,(my*.48f)/(peak+1.6f))*(1f-.52f*retreat)
        if(tile<1f)return
        val bearing=mx*(.765f+.19f*retreat)-radius*tile
        val x=if(dx<0)mx-bearing else mx+bearing
        val px=tile/8f
        val detail=budget>=1600 && d<104 && b.canFitScene(keep+JOINERY)
        val fine=detail && budget>=2048 && d<82 && b.canFitScene(keep+GLAZE)
        val join=ease((104-d)/18)
        val glaze=ease((82-d)/16)
        val sun=day.coerceIn(0f,1f)*(if(rain).68f else 1f)
        val haze=(if(rain).28f else .12f)+.29f*retreat
        val mist=ClassicVista.tint(0x343459,if(rain)0x71849b else 0xb793a0,sun)
        val alpha=(opacity*(255-36*retreat)).toInt() shl 24
        fun fade(c:Int,f:Float)=(c and 0xffffff) or (((c ushr 24)*f).toInt() shl 24)
        fun tone(a:Long,z:Long):Int {
            val rgb=ClassicVista.tint(a,z,sun)
            return alpha or (ClassicVista.tint(rgb.toLong(),mist.toLong(),haze) and 0xffffff)
        }
        val shade=tone(0x15162f,0x382337)
        val beam=tone(0x363358,0x824455)
        val wall=tone(0x564071,0xc07552)
        val oak=tone(0x996580,0xf7ba72)
        val cap=tone(0x433b69,slate[house.region])
        val rim=tone(0x9580ac,edge[house.region])
        val brass=alpha or 0xffcd55
        val fire=alpha or (ClassicVista.tint(0xffe093,0xffab4d,sun) and 0xffffff)

        // Eight architectural pixels per surveyed tile. The upper edge of
        // the flashing follows the exact measured height, even on a sawtooth.
        fun cut(l:Float,bottom:Float,r:Float,top:Float,c:Int,low:Int=c) {
            b.gradient(x+l*px,base-top*px,x+r*px,base-bottom*px,c,low)
        }
        val l=(left-6)*8f-4
        val r=(right-6)*8f+4
        val foot=min(my*2f,max(my+u*1.8f,base+tile*2))
        b.gradient(x+(l-3)*px,base,x+(r+3)*px,foot,fade(shade,.75f),shade and 0xffffff)
        cut(l-2,-1.6f,r+2,0f,shade)
        cut(l-1,0f,r+1,1.1f,oak)
        for(i in left..right) {
            val a=(i-6)*8f-4
            val h=roof[i]*8f
            val lit=(i-left)%2==0
            cut(a,1f,a+8,h-2,if(lit)wall else beam,shade)
            cut(a,h-2,a+8,h,cap)
            if(detail){
                cut(a,h-1,a+8,h,fade(rim,join))
                cut(a,1f,a+1.3f,h-2,fade(shade,join))
            }
            if(fine) {
                val lower=if(i==left)0f else roof[i-1]*8f
                if(lower<h)cut(a,max(1f,lower),a+1.1f,h-2,fade(oak,glaze))
                else cut(a,h-3.2f,a+8,h-2,fade(shade,glaze))
                // Spend only the four unused lamp strokes. The registered
                // site's climate and the two connected shoulders shape the
                // trim, even when the player is in a different biome.
                if(lamps[i]==0 && h>=24){
                    val eastHeight=if(i==right)0f else roof[i+1]*8f
                    val tower=h>max(lower,eastHeight)
                    val inset=fade(shade,glaze)
                    val trim=fade(rim,glaze)
                    val eave=fade(cap,glaze)
                    if(h==24f) {
                        // Reserve the stock and door bays. On low outlying
                        // wetland walls the single available stroke is a pile.
                        if((house.region==1 || house.region>=7) && i !in 5..6)
                            cut(a+1,1f,a+3,h-2,trim,eave)
                        else cut(a+1,h-4,a+7,h-2,eave)
                    } else if(h<min(lower,eastHeight)) {
                        // Recessed bays vent sideways under their neighbours.
                        cut(a+1,h-12,a+7,h-3,inset)
                        cut(a+1,h-11,a+7,h-9,eave)
                        cut(a+1,h-8,a+7,h-6,eave)
                        cut(a+1,h-5,a+7,h-3,trim,eave)
                    } else when(house.region){
                        1,7,8 -> { // Tidal piles and a lashed, stepped rail.
                            val post=a+if(lower<h)1f else 5f
                            val start=if(i in 5..6)18f else 1f
                            cut(post,start,post+2,h-2,inset)
                            cut(post,start,post+1,h-3,trim,eave)
                            cut(a,start+4,a+8,start+6,eave)
                            cut(a,h-4,a+8,h-2,if(tower)trim else eave)
                        }
                        2,5 -> { // Grain vents and sunshades under fired clay.
                            val sill=max(19f,h-(if(tower)21f else 12f))
                            cut(a+1,sill,a+7,h-3,inset)
                            if(tower)cut(a+3,sill,a+5,h-3,eave)
                            else cut(a+1,h-9,a+7,h-7,eave)
                            cut(a,h-5,a+8,h-3,trim,eave)
                            cut(a+1,sill-1,a+7,sill,fade(oak,glaze))
                        }
                        3,4 -> { // Ridge timbers step down towards the eaves.
                            val post=a+when{tower->3f;lower>eastHeight->1f;else->5f}
                            cut(a,h-5,a+8,h-2,eave,inset)
                            cut(post-1,18f,post+3,h-4,inset)
                            cut(post,18f,post+2,h-3,trim,eave)
                            cut(post-1,h-7,post+3,h-5,fade(oak,glaze))
                        }
                        else -> { // Vitrial. Slender cut-glass insets.
                            val sill=max(19f,h-(if(tower)24f else 14f))
                            cut(a+1,sill,a+7,h-3,inset)
                            cut(a+2,sill+1,a+6,h-4,eave,trim)
                            cut(a+3,sill-1,a+5,h-2,trim,eave)
                            cut(a+1,sill,a+7,sill+1,trim)
                        }
                    }
                }
            }
        }
        // One level lintel ties the central room together. It may not
        // bridge any lower wings, gaps or detached outbuildings.
        if(detail){
            var a=5
            var z=7
            while(a>left && roof[a-1]>=3)a--
            while(z<right && roof[z+1]>=3)z++
            val start=(a-6)*8f-4
            val end=(z-6)*8f+4
            cut(start,16f,end,18f,fade(shade,join))
            cut(start,17.5f,end,18.5f,fade(oak,join*.72f))
            if(fine){
                cut(-7f,15f,7f,17f,fade(shade,glaze))
                cut(-6f,16f,6f,17f,fade(oak,glaze))
            }
        }
        // Dark door and stowed boards, one stripe per actual supply.
        cut(-4f,1f,4f,15f,shade)
        cut(-3f,1f,2f,13f,beam,shade)
        cut(-5f,14f,5f,16f,oak)
        cut(.5f,6f,2f,7.5f,brass)
        if(house.boards>0){
            cut(-12f,1f,-5f,2f,shade)
            for(i in 0 until house.boards){
                val y=2f+i*1.65f
                cut(-11.5f,y,-5.5f,y+1.1f,if(i%2==0)oak else wall)
            }
        }
        val phase=if(tick==0L)0f else (tick%240L)*.02617994f
        for(i in west..east) {
            if(lamps[i]==0)continue
            val a=(i-6)*8f
            val z=lamps[i]*8f-4
            if(lamps[i]>roof[i])cut(a-.7f,roof[i]*8f,a+.7f,z,shade)
            if(fine) {
                val pulse=if(tick==0L).5f else .5f+.5f*sin(phase*3+i)
                val glow=fade(fire,glaze*(.15f+.13f*pulse))
                cut(a-4,z-4,a+4,z+4,glow)
            }
            cut(a-2,z-2.5f,a+2,z+2.5f,alpha or 0xfff1c1,fire)
            if(detail)cut(a-.5f,z-2.5f,a+.5f,z+2.5f,fade(beam,join))
        }
        // Only a gold crossbar. No second destination pennant or socket.
        val mast=max(roof[6],lamps[6])*8f
        cut(-1f,mast,1f,mast+10,shade)
        cut(-4f,mast+7,4f,mast+9.5f,brass)
        cut(-.6f,mast+1,.6f,mast+10,brass)
        if(fine){
            cut(-4f,mast+9,2f,mast+10,fade(alpha or 0xfff3c7,glaze))
            cut(-4f,11f,3f,12f,fade(wall,glaze))
            cut(-4f,2f,3f,3f,fade(wall,glaze))
            if(rain && tick!=0L) {
                for(side in 0..1){
                    val post=if(side==0)l-.6f else r+.6f
                    val height=roof[if(side==0)left else right]*8f
                    val t=(phase*.31830989f+side*.47f)%1
                    val z=(height-2)*(1-t*t)
                    cut(post,z,post+.8f,z+1.7f,fade(rim,glaze*3.2f*t*(1-t)))
                }
            }
        }
    }
}
