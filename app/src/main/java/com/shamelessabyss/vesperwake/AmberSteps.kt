// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.LightField
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/** The masons' third chapel. WAY1 supplies the discovered floor. HZN1 has
 * its surface mouth and twin-lamp state. Art never places a block. */
internal object AmberSteps {
    private const val KEEP=384
    private const val LOW=72
    private const val HIGH=136

    fun draw(b:LumenQuadBatch,road:WaterRoad?,cells:IntArray,field:ByteArray?,light:LightField?,
             left:Int,top:Int,cols:Int,px:Double,py:Double,ox:Float,oy:Float,u:Float,tick:Long,budget:Int) {
        val survey=road?.sites ?: return
        val place=survey.current ?: return
        if(place.code!='2' || survey.mask and 2==0 || !road.expedition || road.session<=0 ||
            !b.artReady || !b.canFitScene(KEEP+LOW) || !NightHeading.inBounds(place.x,place.y))return
        val wild=road.wild ?: return
        // During a hunt the same words report HP and arena coordinates.
        if(wild.size!=28 || wild[0]!=0x574c4431 || wild[14]!=0 || wild[26]==90 || wild[24] !in 0..3)return
        val marks=road.landmarks
        var slot=0
        while(slot<marks.size && marks[slot].slot!=1)slot++
        val mouth=marks.getOrNull(slot) ?: return
        if(!mouth.known || mouth.x!=place.x || mouth.y>=place.y || !px.isFinite() || !py.isFinite() ||
            abs(floor(px)-place.x)>4 || abs((py+.72).roundToInt().toLong()-place.y)>3)return
        if(light==null || field==null || !ox.isFinite() || !oy.isFinite() || !u.isFinite() || u<12f ||
            cols !in 3..96 || light.width!=cols || light.height !in 4..64 || light.left!=left ||
            light.top!=top || cells.size!=cols*light.height || field.size!=2*cells.size)return
        val cx=floor(px).toInt()-left
        val cy=floor(py).toInt()-top
        val base=place.y-top
        if(cx !in 0 until cols || cy !in 0 until light.height || base !in 3 until light.height ||
            cells[cy*cols+cx]!=0 || field[cy*cols+cx].toInt()!=0 || light.at(cx+left,cy+top)<=0)return

        // In Convergence this chamber belongs to the violet Choir. The
        // warm stone remembers only what the player has already achieved.
        val violet=wild[24]==1 || wild[24]==3
        val awake=wild[24]!=0 && wild[22] and 1!=0
        val crowned=awake && RootsPanel.victoryMask(wild) and (if(violet)64 else 128)!=0
        val centre=place.x-left
        // A delayed page must never light empty or mined sockets. The C4
        // first plane distinguishes installed Lumen from natural ore.
        val sockets=(base-3)*cols+centre
        val lit=mouth.restored && centre in 2 until cols-2 &&
            cells[sockets-2]==4 && cells[sockets+2]==4 &&
            field[sockets-2].toInt()==4 && field[sockets+2].toInt()==4
        val copper=if(violet)0xaf8adc else 0xd68755
        val flame=if(violet)0xafeaf1 else 0xffdc86
        val fine=budget>=1600 && b.canFitScene(KEEP+HIGH)
        val floor=oy+base*u
        val p=u/16
        for(offset in -2..2) {
            val col=centre+offset
            if(col !in 0 until cols)continue
            val at=base*cols+col
            // Read the camouflaged tile. Stone with concealed ore and plain
            // natural stone are identical. Player infill has no bed tag.
            if(cells[at]!=3 || (field[at].toInt() and 255) ushr 3!=4)continue
            var rise=0
            val cap=if(abs(offset)==2)2 else 3
            while(rise<cap && visible(cells,field,light,cx,cy,col,base-rise-1))rise++
            if(rise==0)continue
            val dir=if(offset<0)-1 else 1
            val anchor=ox+col*u
            val level=light.at(left+col,place.y-1).coerceIn(1,5)
            val alpha=(135+17*level) shl 24
            val dark=alpha or 0x1e1938
            val rock=alpha or 0x4d3a62
            val ash=alpha or 0x82617a
            val trim=alpha or copper
            val glow=alpha or (if(lit)0x8bf9dc else if(awake)flame else copper)
            val pale=alpha or (if(crowned)0xfff6dc else if(awake)flame else 0xe1ae87)
            // A 16-pixel cell mirrored around the central walkway.
            fun cut(l:Int,bottom:Int,r:Int,high:Int,c:Int,low:Int=c){
                val x=if(dir<0)16-r else l
                b.gradient(anchor+x*p,floor-high*p,anchor+(x+r-l)*p,floor-bottom*p,c,low)
            }
            if(offset==0) {
                // Seven chiselled notches echo the seven flint faces at
                // the mouth. Keep the middle two cells clear for the hero.
                if(rise<3)continue
                cut(0,43,16,48,rock,dark)
                cut(0,47,16,48,ash)
                for(i in 1..13 step 2)cut(i,if(i==7)43 else 45,i+1,47,if(crowned)pale else trim)
                cut(7,40,9,44,trim)
                cut(5,38,11,41,dark)
                cut(6,36,10,42,glow,trim)
                cut(7,34,9,41,if(lit)0xffeafff2.toInt() else if(crowned)pale else dark)
                if(fine){
                    cut(4,39,6,40,trim)
                    cut(10,39,12,40,trim)
                    cut(7,38,8,41,pale)
                    if(crowned){
                        cut(2,36,4,38,glow)
                        cut(12,36,14,38,glow)
                    }
                }
                continue
            }
            if(abs(offset)==2) {
                // Broken outer balustrades. A shorter one remains where a
                // player or cave-in has closed the upper part of the bay.
                cut(0,0,16,3,rock,dark)
                cut(2,3,12,13,rock,dark)
                cut(0,13,14,15,ash,dark)
                if(fine){
                    cut(3,4,5,12,ash,rock)
                    cut(7,3,9,13,dark)
                    cut(1,14,7,15,trim)
                }
                if(rise==2){
                    // A toe under each empty socket. Never outline hidden,
                    // wet or occupied cells. Stay below the lamp once placed.
                    val socket=(base-3)*cols+col
                    if(cells[socket]==0 && field[socket].toInt()==0){
                        // The gold cradle sits in the two lit cells below
                        // the block. Its lips point at the exact grid edges.
                        val gold=alpha or 0xffcc60
                        cut(5,15,9,30,trim,rock)
                        cut(0,30,16,32,gold,trim)
                    } else {
                        cut(4,15,10,19,rock)
                        cut(5,19,9,24,trim,rock)
                        cut(6,24,8,26,if(lit)glow else trim)
                    }
                    if(fine){
                        cut(6,17,8,22,if(lit)glow else dark)
                        cut(2,15,12,16,trim)
                    }
                }
                continue
            }
            // A pair of bent, hooded stone keepers, facing one another.
            cut(0,0,16,3,ash,dark)
            cut(13,3,16,minOf(35,rise*16),rock,dark)
            if(fine){
                cut(14,4,15,minOf(34,rise*16),ash,rock)
                cut(11,3,16,6,ash,dark)
                cut(0,0,7,1,rock)
            }
            cut(7,3,14,16,rock,dark)
            cut(4,6,9,12,ash,rock)
            cut(2,11,10,13,trim,dark)
            cut(3,13,8,15,ash)
            if(fine){
                cut(1,2,14,3,trim)
                cut(11,4,13,15,dark)
                cut(8,8,9,16,trim)
                cut(4,13,7,14,pale)
                cut(2,5,5,7,rock)
            }
            if(rise>=2){
                cut(8,16,14,21,ash,rock)
                cut(6,19,12,25,ash,dark)
                cut(3,22,10,28,rock,dark)
                cut(4,27,8,30,trim,ash)
                cut(2,23,7,26,dark)
                cut(4,19,7,23,dark)
                cut(5,22,6,24,pale)
                cut(5,15,11,17,ash)
                cut(0,15,5,17,trim)
                cut(1,17,4,18,glow)
                if(awake || lit)cut(2,18,3,20,if(lit)glow else pale)
                if(fine){
                    cut(12,16,14,19,rock)
                    cut(6,26,10,27,trim)
                    cut(3,25,5,27,trim)
                    cut(7,18,10,19,trim)
                    cut(5,16,7,17,pale)
                    cut(10,20,11,23,ash)
                }
            }
            if(rise>=3) {
                cut(12,32,16,37,rock,dark)
                cut(9,35,16,40,rock,dark)
                cut(6,38,16,43,rock,dark)
                cut(0,42,16,46,rock,dark)
                cut(0,45,13,46,trim)
                cut(13,40,15,45,ash)
                if(fine){
                    cut(6,39,9,40,trim)
                    cut(9,36,12,37,trim)
                    cut(12,33,14,34,trim)
                    cut(2,36,3,42,ash)
                    cut(1,35,4,37,glow)
                    if(budget>=2048){
                        cut(12,31,16,33,ash,dark)
                        cut(13,29,16,30,trim)
                        cut(11,44,13,46,ash)
                        cut(7,40,9,43,rock,dark)
                        val wave=if(tick<=0)0f else sin((tick%216)*.02908882f)*dir
                        cut(4,33,5,34,((150+wave*73).toInt() shl 24) or (glow and 0xffffff))
                    }
                }
            }
        }
    }

    // A conservative supercover ray through current dry, lit air. Crossing
    // a grid corner tests both sides. A lantern behind a wall is not enough.
    internal fun visible(cells:IntArray,field:ByteArray,light:LightField,
                        x:Int,y:Int,a:Int,b:Int):Boolean {
        val dx=abs(a-x)
        val dy=abs(b-y)
        val sx=a.compareTo(x)
        val sy=b.compareTo(y)
        fun open(c:Int,r:Int):Boolean {
            val i=r*light.width+c
            return cells[i]==0 && field[i].toInt()==0 && light.at(light.left+c,light.top+r)>0
        }
        var ix=0
        var iy=0
        while(ix<dx || iy<dy) {
            val decision=(1+2*ix)*dy-(1+2*iy)*dx
            if(decision==0 && (!open(x+sx*(ix+1),y+sy*iy) || !open(x+sx*ix,y+sy*(iy+1))))return false
            if(decision<=0)ix++
            if(decision>=0)iy++
            if(!open(x+sx*ix,y+sy*iy))return false
        }
        return open(a,b)
    }
}