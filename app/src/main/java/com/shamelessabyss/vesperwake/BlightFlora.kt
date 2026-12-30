// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.LightField
import kotlin.math.abs

/** CRB1 is an observation, including the actual occupied tile. The
 * renderer cannot start a colony or infer a reward from local geology. */
internal object BlightFlora {
    private fun valid(p:IntArray):Boolean {
        if(p.size!=28 || p[0]!=0x43524231 || p[1] !in 1..2 || p[2] !in 0..1 || p[3] !in 1..8) return false
        for(i in 0 until p[3]) {
            val k=4+i*3
            if(p[k] !in -1_000_096..1_000_096 || p[k+1] !in -65536..65535 || p[k+2] !in 1..15) return false
            for(j in 0 until i) if(p[4+j*3]==p[k] && p[5+j*3]==p[k+1]) return false
        }
        return true
    }

    // A station can name its boss before a call. Word 11 alone cannot
    // distinguish a garden from a duel. Use the same idle guard as the Journal.
    fun wax(p:IntArray?):Boolean = p!=null && p.size==28 && p[0]==0x574c4431 &&
        p[14]==0 && p[16]==98 && p[24] in 2..3 && p[26]!=90 &&
        p[12]==RootsPanel.victoryMask(p) && Integer.bitCount(p[12] and 255)==p[23]

    // A local field entry, never a prediction that the next shot will miss.
    fun ripeVine(p:IntArray?):Boolean {
        if(p==null || !valid(p) || p[1]!=2)return false
        for(i in 0 until p[3])if(p[6+i*3]>=8)return true
        return false
    }

    /** Rust publishes a single row, west to east. Select before culling so
     * a wall or camera edge never moves a visitor to another flower. */
    fun shuttle(p:IntArray?):Int =
        if(p==null || !valid(p) || p[1]!=1) -1 else perch(p)

    fun pip(p:IntArray?):Int =
        if(p==null || !valid(p) || p[1]!=2) -1 else perch(p)

    private fun perch(p:IntArray):Int {
        var first=-1
        for(i in 0 until p[3]) {
            val k=4+i*3
            if(i>0 && (p[k]<=p[k-3] || p[k+1]!=p[5]))return -1
            if(first>=0 || p[k+2]!=15)continue
            // Pip needs a second ripe vine touching the perch. A gap
            // between two consecutive observations isn't a neighbour.
            if(p[1]==1 || (i>0 && p[k-3]==p[k]-1 && p[k-1]>=8) ||
                (i+1<p[3] && p[k+3]==p[k]+1 && p[k+5]>=8))first=i
        }
        for(k in 4+p[3]*3 until p.size)if(p[k]!=0)return -1
        return first
    }

    fun occupied(p:IntArray?,mask:Int,x:Int,y:Int):Boolean {
        if(p==null || mask==0) return false
        for(i in 0 until p[3]) if(mask and (1 shl i)!=0 && p[4+i*3]==x && p[5+i*3]==y) return true
        return false
    }

    // The entire flower, right down to its roots, stays inside the lit
    // air tile. A wall can occlude a lamp behind it even in a lit tunnel.
    private fun sight(tiles:IntArray,cols:Int,x:Int,y:Int,dx:Int,dy:Int):Boolean {
        if(abs(dx)>10 || abs(dy)>6) return false
        val steps=maxOf(abs(dx),abs(dy))
        for(i in 1 until steps) {
            val col=x+(dx*i+if(dx<0)-steps/2 else steps/2)/steps
            val row=y+(dy*i+if(dy<0)-steps/2 else steps/2)/steps
            if(tiles[row*cols+col]!=0) return false
        }
        return true
    }

    /** Return exactly the drawn anchors so the soil pass cannot overlap them. */
    fun paint(b:LumenQuadBatch,p:IntArray?,tiles:IntArray,tags:ByteArray,lit:LightField,
              x:Int,y:Int,ox:Float,oy:Float,u:Float,width:Int,height:Int,time:Long,wax:Boolean=false):Int {
        if(p==null || !valid(p)) return 0
        val cols=lit.width
        val kind=p[1]
        val guest=perch(p)
        var mask=0
        var ripe=0
        for(i in 0 until p[3]) {
            val k=4+i*3
            val col=p[k]-lit.left
            val row=p[k+1]-lit.top
            if(col !in 0 until cols || row !in 1 until lit.height) continue
            val base=row*cols+col
            val head=base-cols
            val tile=tiles[base]
            if((tags[base].toInt() and 7)!=tile || tiles[head]!=0 || tags[head].toInt()!=0) continue
            if(kind==1 && tile!=3 || kind==2 && tile !in 1..2 && !(p[2]==1 && tile==3)) continue
            if(lit.at(p[k],p[k+1]-1)<=0 || !sight(tiles,cols,x,y,col-x,row-1-y)) continue
            val sx=ox+col*u
            val sy=oy+(row-1)*u
            if(sx<0f || sy<0f || sx+u>width || sy+u>height) continue
            mask=mask or (1 shl i)
            if(p[k+2]>=8)ripe++
        }
        // A crowded Wax garden can cost 56 + 24. Keep every plant,
        // gold star, Wax mark and the whole visitor within the same 64.
        // Spend ground shadows first, then loose dust, only where needed.
        val stars=wax && kind==2
        val visible=Integer.bitCount(mask)
        var trim=if(stars && guest>=0 && mask and (1 shl guest)!=0)
            3*visible+4*ripe+ButtonMouse.QUADS-Waylights.LIMIT else 0
        var dust=(trim-visible).coerceAtLeast(0)
        for(i in 0 until p[3]) {
            if(mask and (1 shl i)==0)continue
            val k=4+i*3
            val sx=ox+(p[k]-lit.left)*u
            val sy=oy+(p[k+1]-lit.top-1)*u
            val phase=((time/8+p[k].toLong()*3+p[k+1]) and 7L).toInt()
            val mouse=i==guest && kind==2
            bloom(b,sx,sy,u,kind,p[k+2],phase,trim<=0,dust<=0,mouse)
            trim--
            dust--
            // Paired stars mark the combination. They never promise a miss.
            if(stars && p[k+2]>=8) {
                val q=u/24f
                val cx=sx+7*q
                val cy=sy+13*q
                b.rect(cx-3*q,cy-q,cx+3*q,cy+q,0xff65d6ca.toInt())
                b.rect(cx-q,cy-3*q,cx+q,cy+3*q,0xffcbffed.toInt())
            }
            if(mouse)ButtonMouse.draw(b,sx,sy,u,time)
            else if(i==guest)ShuttleMoth.draw(b,sx,sy,u,time)
        }
        return mask
    }

    private fun bloom(b:LumenQuadBatch,x:Float,y:Float,u:Float,kind:Int,strength:Int,phase:Int,
                      shadow:Boolean,dust:Boolean,mouse:Boolean) {
        val p=u/24
        val ripe=strength>=8
        val atlas=BlightSheet
        val sx=atlas.left(ripe,phase/4)
        val sy=atlas.top(kind)
        // Integer texel endpoints match Surveyor's NEAREST quad convention.
        if(shadow)b.rect(x+3*p,y+22*p,x+21*p,y+u,0x7b231731)
        b.textured(x,y+2*p,x+u,y+u,sx*BlightSheet.U,sy*BlightSheet.V,
            (sx+BlightSheet.W)*BlightSheet.U,(sy+BlightSheet.H)*BlightSheet.V,-1,LumenQuadBatch.TEX_SURVEYOR)
        if(dust) {
            val sway=abs(phase-4)
            val dustX=x+p*(if(kind==1)18+sway else if(mouse)1 else 6-sway)
            val dustY=y+p*(if(ripe)8-phase else 13-phase)
            b.rect(dustX,dustY,dustX+p,dustY+p,if(kind==1)0xff92efd9.toInt() else 0xffffce66.toInt())
        }
        if(!ripe) return
        val size=if(phase==1 || phase==2)3f else 2f
        val cx=x+p*(if(kind==1)14 else 16+phase/4)
        val cy=y+p*(if(kind==1)8 else 9)
        b.rect(cx-size*p,cy,cx+(size+1)*p,cy+p,if(kind==1)0xffb8faff.toInt() else 0xffffec99.toInt())
        b.rect(cx,cy-size*p,cx+p,cy+(size+1)*p,-1)
    }
}
