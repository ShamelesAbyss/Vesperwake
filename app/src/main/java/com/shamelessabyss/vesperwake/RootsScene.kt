// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.RainWindow
import kotlin.math.*

/** Paint in stable world order, including crowns rooted outside the viewport. */
internal fun RootsPanel.canopy(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,tick:Long,rain:RainWindow?=null):Boolean {
    if(!b.artReady || u<=0f || forest.size%28!=0)return false
    var wing=false
    for(i in forest.indices step 7){
        if(forest[i+2]==0)continue
        val x=mx+(forest[i]+.5-cx).toFloat()*u
        val y=my+(forest[i+1]-cy).toFloat()*u
        val reach=if(forest[i+2]==4)16*u else 9*u
        if(x< -reach || x>mx*2+reach || y< -4*u || y>my*2+19*u)continue
        val j=b.count
        b.rect(x,y,u,(tick%240L).toFloat(),0,9)
        if(b.count==j)break
        for(a in 0..4)b.floats[j*16+4+a]=forest[i+2+a].toFloat()
        // RRT1 is expanded by drawTree before Vulkan sees any instances.
        // Leave the relay identity and the 16-bit GRV1 root exactly intact.
        b.floats[j*16+13]=if(rain?.wetRoot(forest[i])==true)1f else 0f
        b.floats[j*16+15]=1f
        if(forest[i+6] and (1 shl 22)!=0)wing=true
    }
    return wing
}
private val tint=intArrayOf(0,0x22578e5a,0x3a884637,0x386e4736,0x74412850,0x66544e68,0x98c15640.toInt(),0x98978491.toInt(),0x7ba9937c,0xf7e09349.toInt(),0x79956759,0x7651617a,0x63758394,0x7747446e,0xf0783732.toInt(),0xb44b3046.toInt(),0xc944334a.toInt(),0xbf373454.toInt(),0xff724234.toInt())
internal fun RootsPanel.soil(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,px:Double,py:Double,
                             tiles:IntArray,cols:Int,rows:Int,ox:Int,oy:Int,tick:Long,natural:ByteArray?=null,
                             rooms:List<Gatehouse> = emptyList()){
    b.waylights.clear()
    if(cols<1 || rows<1 || tiles.size/cols<rows)return
    // Trail can see an active CRB1 bed before RRT1 is active. The C4
    // raster and light field are sufficient to paint just those blooms.
    // Never index a partial geology page or request extra JNI columns.
    if(geology.size!=112) {
        if(geology.isEmpty() && blight!=null)
            b.waylights.stage(tiles,natural,cols,rows,ox,oy,px,py,tick,flowersOnly=true)
        return
    }
    b.waylights.stage(tiles,natural,cols,rows,ox,oy,px,py,tick)
    val left=floor(px).toInt()-8
    val top=floor(py).toInt()-12
    // Reserve real one-way contact surfaces before distant cosmetic soil.
    b.deckPaint.paint(b,geology,deckRows,left,top,tiles,cols,rows,ox,oy,mx,my,cx,cy,u)
    // The immutable C4 field aligns with the same masked Prisma raster.
    // Its first byte plane alone identifies the existing wet and natural
    // faces. Never ask a live world to resolve a foreground decoration.
    val field=natural?.takeIf { it.size>=cols*rows }
    fun air(x:Int,y:Int)=x in 0 until cols && y in 0 until rows && tiles[y*cols+x]==0
    fun panel(c:Int,r:Int):Boolean{
        if(c !in 0..15 || r !in 0..27)return false
        val word=geology.getOrNull(c*7+r/4)?:return false
        return ((word ushr ((r%4)*8)) and 255) in 18..22
    }
    // At most three indices in three nine-bit fields, zero denotes empty.
    var roofs=0
    var clad=0
    for(i in geology.indices){
        val value=geology[i]
        if(value==0)continue
        val col=left+i/7
        val x=mx+(col-cx).toFloat()*u
        for(j in 0..3){
            val face=(value ushr (j*8)) and 255
            val mat=if(face in 19..22)18 else face
            if(mat !in 1..18)continue
            val row=top+i%7*4+j
            val y=my+(row-cy).toFloat()*u
            val h=((col*21377) xor (row*9389)) and 255
            val tx=col-ox
            val ty=row-oy
            if(tx !in 0 until cols || ty !in 0 until rows)continue
            val cell=ty*cols+tx
            if(tiles[cell]==4)continue
            val bed=((field?.get(cell)?.toInt() ?: 0) and 255) ushr 3
            // Installed backing and braces stay visible. Earth and hollow
            // cutaway washes must not cover a newly disturbed live pool.
            if(bed==1 && mat!=18 && mat!=14)continue
            val surface=air(tx,ty-1)
            val side=air(tx-1,ty) || air(tx+1,ty)
            val edge=minOf(col-left,15-(col-left))
            val cut=side || surface || air(tx,ty+1)
            val near=abs(col+.5-px)<3.5 && abs(row+.5-py)<4.5
            if(!cut && mat<=13 && !(near && mat==9 && page==2))continue
            if(mat>=15 && !near && mat!=18)continue
            if(edge<=0 && mat!=18)continue
            val color=tint[mat]
            if(mat==18){
                if(face>18 && roofs ushr 18==0 && x>=-2*u && x<=2*mx+2*u && y>=-2*u && y<=2*my+3*u)
                    roofs=(roofs shl 9) or (i*4+j+1)
                // Continuous boards, end posts and lintels follow the
                // installed backing, independent of the foreground tile.
                val c=col-left
                val r=row-top
                // Keep the roof queue above intact even when one continuous
                // paid frontage replaces six individual timber panels.
                if(rooms.isNotEmpty() && field!=null) {
                    val id=GuildTimber.bay(rooms,col,row)
                    if(id>=0) {
                        val bit=1 shl id
                        if(clad and bit!=0)continue
                        val room=rooms[id]
                        if(col==room.center-1 && row==room.floor-2 &&
                            GuildTimber.draw(b,room.kind,geology,c,r,tiles,field,cols,rows,tx,ty,x,y,u)) {
                            clad=clad or bit
                            continue
                        }
                    }
                }
                val post=!panel(c-1,r) || !panel(c+1,r)
                val head=!panel(c,r-1)
                b.gradient(x,y,x+u,y+u,0xff864433.toInt(),0xff532e31.toInt())
                for(d in 0..2){
                    val yy=y+(d+.91f)*u/3f
                    b.rect(x,yy,x+u,yy+.045f*u,0xff391f2c.toInt())
                }
                if(post){
                    val xx=if(panel(c-1,r))x+.79f*u else x
                    b.gradient(xx,y,xx+.21f*u,y+u,0xffb87849.toInt(),0xff87462d.toInt())
                    b.rect(xx+.07f*u,y+.12f*u,xx+.16f*u,y+.21f*u,0xff312037.toInt())
                }else if(head && GatehousePaint.window(rooms,col,row)){
                    // A broken upper panel must not move its window to the sill.
                    b.gradient(x+.14f*u,y+.22f*u,x+.86f*u,y+.85f*u,0xfffaac51.toInt(),0xffffdd89.toInt())
                    b.rect(x+.46f*u,y+.2f*u,x+.54f*u,y+.85f*u,0xff563139.toInt())
                    b.rect(x+.12f*u,y+.48f*u,x+.88f*u,y+.56f*u,0xff563139.toInt())
                }
                if(head)b.rect(x,y,x+u,y+.15f*u,0xffd18b50.toInt())
            }else if(mat==14){
                b.rect(x,y,x+u,y+u,color)
                for(d in 0..2)b.rect(x+u*d/3f,y,x+u*(d+.24f)/3f,y+u,0xff381e30.toInt())
                b.rect(x,y+.05f*u,x+u,y+.18f*u,0xffd19051.toInt())
                b.rect(x+.1f*u,y+.09f*u,x+.18f*u,y+.16f*u,0xff21192f.toInt())
            }else if(mat==9){
                // Loose sand needs a warning tint. Keep
                // the native grain and wetness visible even in the Dig tab.
                val loose=if(bed>0)0x32f8bd62 else 0x96e09349.toInt()
                b.gradient(x,y,x+u,y+u,loose,if(bed>0)0x15954233 else 0x817e402f.toInt())
                if(near && page==2) b.rect(x,y,x+u,y+.08f*u,0xadffce7d.toInt())
                val chips=if(bed>0)1+h%2 else 3
                for(d in 0 until chips){
                    val hash=(h*2179+d*137) xor (h ushr 2)
                    val xx=x+((hash ushr 4)%73)*u*.011f
                    val yy=y+u*(.12f+((hash ushr 8)%11)*.063f)
                    b.rect(xx,yy,xx+.115f*u,yy+.075f*u,if(d%2==0)0xc5ffe7a2.toInt() else 0x997c3840.toInt())
                }
            }else if(mat>=15){
                b.gradient(x,y,x+u,y+u,if(field==null)color else (color and 0xffffff) or 0x35000000,
                    if(field==null)0xd2252039.toInt() else 0x47252039)
                if(mat==15)b.fen(FenArt.ROOTS,h%5,x,y,u,u,0x96df9465.toInt())
                else if(mat==17 && h%4==0)b.fen(FenArt.FRACTURE,0,x,y,u,u,0x7791bfde)
                else {
                    // Staggered sediment bands in the excavated cell only.
                    val yy=y+u*(.3f+(h%9)*.046f)
                    b.rect(x,yy,x+u,yy+.06f*u,if(mat==16)0x73897766 else 0x6664658b)
                    if(h%3==0)b.rect(x+.18f*u,yy-.11f*u,x+.64f*u,yy-.04f*u,0x6974869c)
                }
            }else{
                // The local cut overlay used to replace an entire tile as
                // soon as the Surveyor approached it. Preserve bed color.
                val ink=if(bed>0)(color and 0xffffff) or 0x18000000 else color
                b.rect(x,y,x+u,y+u,ink)
                if(surface && mat in 1..2 && h%3==0){
                    // Rootlets belong to exposed soil. Removing the lip
                    // removes the fray, and a wall always wins the slot.
                    b.fen(FenArt.ROOTS,h%5,x,y+u*.07f,u,.55f*u,0xaac58777.toInt(),h%2==0)
                }
                if(side && mat in 1..13){
                    val xx=if(air(tx-1,ty))x else x+u*.87f
                    b.gradient(xx,y,xx+.13f*u,y+u,if(bed>0)0x48db9378 else 0xafdb9378.toInt(),
                        if(bed>0)0x23705b60 else 0x80705b60.toInt())
                    if(!surface && mat<=5 && h%2==0)b.fen(FenArt.ROOTS,h%5,x,y,u,u,0x889e7955.toInt())
                }
                if(bed==0 && mat>1 && h%3!=0){
                    val yy=y+(h%8+1)*u*.1f
                    b.rect(x,yy,x+u*.73f,yy+.068f*u,if(mat==8)0xc3dac199.toInt() else 0x65998da7)
                }
            }
        }
    }
    // Finish after all three columns. Keep the actual blocks underneath
    // even if native declines a cosmetic command under load.
    while(roofs!=0){
        val index=(roofs and 511)-1
        roofs=roofs ushr 9
        val face=(geology[index/4] ushr ((index%4)*8)) and 255
        val col=left+index/28
        val row=top+index%28
        if((col-1..col+1).any { !air(it-ox,row-oy) })continue
        val n=b.count
        b.rect(mx+(col+.5-cx).toFloat()*u,my+(row-cy).toFloat()*u,u,(tick%240L).toFloat(),0,10)
        if(b.count==n)return
        b.floats[n*16+4]=face.toFloat()
        b.floats[n*16+5]=((col*21377 xor row*9389) and 255).toFloat()
        if(face==20 || face==22) b.floats[n*16+6]=victories.toFloat()
        b.floats[n*16+15]=1f
    }
}
// Changing the field stance does not close a Journal tab. Share one
// decision between the Grove prop, the fallback pick and the actual kit.
internal fun RootsPanel.groveHands(armed:Boolean,duel:Boolean)=page==1 && !armed && !duel

internal fun RootsPanel.hands(b:LumenQuadBatch,mx:Float,my:Float,cx:Double,cy:Double,u:Float,px:Double,py:Double,tick:Long,work:WorkStroke?=null,grove:Boolean=page==1){
    val x=mx+(px-cx).toFloat()*u
    val foot=my+(py+.72-cy).toFloat()*u
    val t=(tick%120)*.05236f
    fun sx(i:Int)=mx+(i+.5-cx).toFloat()*u
    fun sy(i:Int)=my+(i-cy).toFloat()*u
    if(river.size==28 && river[9] in 1..4 && river[10] and 0x600000!=0){
        val ox=sx(river[21])
        val oy=sy(river[16]+if(river[10] and 0x200000!=0)0 else 1)
        if(ox in -u..(2*mx+u) && oy in -u..(2*my+u)){
            // Split, pale edges of blue flint. The cut advances one face at a
            // time. Never outline a buried tile or a replacement from stock.
            b.gradient(ox-u*.49f,oy,ox+u*.49f,oy+u*.87f,0xff353960.toInt(),0xdf151930.toInt())
            for(i in -1..1){
                val xx=ox+u*i*.29f
                val yy=oy+u*abs(i)*.19f
                b.rect(xx-.13f*u,yy+.07f*u,xx+.09f*u,yy+.44f*u,0xff87b5bb.toInt())
                b.rect(xx-.04f*u,yy,xx+.13f*u,yy+.21f*u,0xffd2fafa.toInt())
                b.rect(xx+.02f*u,yy+.2f*u,xx+.14f*u,yy+.34f*u,0xff43749c.toInt())
            }
            val edge=ox+.32f*u*cos(t)
            b.rect(edge-.08f*u,oy-.27f*u,edge+.08f*u,oy-.21f*u,-1)
            b.rect(edge-.03f*u,oy-.33f*u,edge+.03f*u,oy-.15f*u,-1)
        }
    }
    if(grove && page==1){
        val dir=if(p[15]+.5<px)-1 else 1
        if(p[9]>0){
            val pivot=x+dir*u*.6f
            val bite=work?.axe==true && work.x==p[15] && work.y==p[16] &&
                work.pose(tick).toolStep in 3..4
            if(work==null) {
                b.fen(FenArt.HALO,0,pivot-1.3f*u,foot-2.2f*u,2.6f*u,2.6f*u,0x49ffdd9b)
                b.fen(FenArt.HATCHET,0,pivot-u*.55f,foot-u*2.13f,u*1.13f,u*1.74f,if(p[9]>1)0xffb6fbde.toInt() else -1,dir<0)
            }
            if(p[17] in 2..3){
                val tx=sx(p[15])
                val ty=sy(p[16])
                // Bracket the exact GRV1 cut and expose remaining bites.
                // No frame clock can predict or duplicate a successful hit.
                val mark=ty-u*1.12f
                val accent=if(p[9]>1)0xffb6fbde.toInt() else 0xffffc875.toInt()
                for(side in -1..1 step 2){
                    val edge=tx+side*u*.52f
                    b.rect(edge-u*.045f,mark-u*.18f,edge+u*.045f,mark+u*.18f,accent)
                }
                val bites=p[20].coerceIn(1,7)
                val step=.87f*u/bites
                b.rect(tx-.46f*u,mark-.13f*u,tx+.46f*u,mark+.13f*u,0xe424192c.toInt())
                for(i in 0 until bites){
                    val xx=tx-.435f*u+i*step
                    b.rect(xx,mark-.07f*u,xx+.74f*step,mark+.07f*u,if(i<p[19])accent else 0xff754859.toInt())
                }
                if(bite)for(i in 1..5){
                    val xx=tx+dir*sin(i+t*7)*i*u*.22f
                    val yy=ty-u*(.33f+i*.32f)
                    b.rect(xx,yy,xx+.24f*u,yy+.08f*u,0xfff2bb72.toInt())
                }
            }
        }else for(i in 0..2)if(p[23] and (1 shl i)==0)
            b.fen(FenArt.FIND,when(i){0->0;1->7;else->1},x+(i-1.5f)*u,foot-u,u*.74f,u)
    }
    if(page==6){
        if(p[26] and 2!=0){
            val tx=sx(p[15])+.32f*u
            val ty=sy(p[16])
            b.fen(FenArt.HALO,0,tx-.85f*u,ty-1.25f*u,1.7f*u,1.7f*u,0x85ffaf49.toInt())
            for(i in -1..1){
                val xx=tx+u*i*.11f
                b.rect(xx-u*.06f,ty-(.29f+.07f*sin(8*t+3*i))*u,xx+u*.06f,ty-.1f*u,
                    if(i==0)0xffffe087.toInt() else 0xfffc813e.toInt())
            }
            b.rect(tx-.24f*u,ty-.11f*u,tx+.24f*u,ty,0xff643821.toInt())
        }
        if((3..6).any { p[it]==265 }){
            val tx=sx(p[15]); val ty=sy(p[16]-2)
            for(i in -1..1) {
                val left=tx+(i-.5f)*u
                b.strokeRect(left,ty,left+u,ty+.22f*u,.05f*u,0xc57df6d6.toInt())
            }
        }
        if((3..6).any { p[it]==222 || p[it]==223 }){
            val tx=sx(p[24]);val ty=sy(p[25])
            b.strokeRect(tx-u*.5f,ty,tx+u*.5f,ty+u,.07f*u,0xffffce77.toInt())
        } else if((3..6).any { p[it]==215 }){
            val tx=sx(p[15]);val ty=sy(p[16])
            for(side in -1..1 step 2){
                val xx=tx+side*1.5f*u
                b.rect(xx-.04f*u,ty-u*2f,xx+.04f*u,ty,0xa792f4bf.toInt())
            }
            b.rect(tx-u*1.5f,ty-u*2f,tx+u*1.5f,ty-u*1.91f,0xa792f4bf.toInt())
        }
    }
    if(page==2){
        val live=p[17] in 3..4
        val tx=sx(if(live)p[26] else p[15])
        val ty=sy(if(live)p[27] else p[16])
        if(p[17] in 2..5)b.fen(FenArt.FRACTURE,1,tx-u*.5f,ty,u,u,0xfff4af60.toInt())
        if(p[17] in 2..4)for(i in 0..9){
            val xx=tx+sin(i*17f)*u*.45f
            val yy=ty+((t*2+i*.23f)%2f)*u
            b.rect(xx,yy,xx+.12f*u,yy+.1f*u,0xffffd980.toInt())
        }
    }
    if(page==8)drawLoft(b,sx(p[15]),sy(p[16]),u)
    if(page==3){
        val tx=sx(p[19]);val ty=sy(p[20])
        val reserve=(if(p[13]>0)2 else 0)+(if(p[27] and 512!=0)21 else 0)
        if(p[27] and 8==0 && u>0f && tx in -2*u..2*mx+2*u && ty in 0f..2*my+3*u &&
            b.canFitScene(11+reserve)){
            val clinic=p[27] and 128!=0
            for(d in -1..1 step 2)b.rect(tx+d*u,ty-2.6f*u,tx+d*u+.13f*u,ty,0xff98643e.toInt())
            for(i in -3..3){
                val xx=tx+i*u*.4f
                val hem=if(clinic) {
                    if(i%2==0)0xff407f7a.toInt() else 0xff24445a.toInt()
                } else if(i%2==0)0xffb44142.toInt() else 0xff734366.toInt()
                b.gradient(xx,ty-u*2.9f,xx+.41f*u,ty-u*(if(i%2==0)2.15f else 2.26f),
                    if(clinic)0xffbbe6bf.toInt() else 0xfffdbd6c.toInt(),hem)
            }
            b.fen(FenArt.FIND,8,tx-.87f*u,ty-1.49f*u,u,u)
            if(b.artReady) {
                if(b.canFitScene(2+reserve))keeper(b,tx,ty,u,x,tick,clinic,reserve)
            } else if(b.canFitScene(44+1+reserve))attendant(b,tx,ty,u,x,tick)
            b.rect(tx-u,ty-u*.62f,tx+u,ty-u*.43f,0xffcd824a.toInt())
        }
        if(p[13]>0){
            val xx=sx(p[21]);val yy=sy(p[22])
            b.fen(FenArt.HALO,0,xx-2*u,yy-3*u,4*u,4*u,0xa3ffcd68.toInt())
            b.fen(FenArt.FIND,9,xx-.65f*u,yy-1.5f*u,1.3f*u,1.5f*u)
        }
    }
}

// FG 15 carries a single existing Market attendant. Only the Rust page
// can offer a lamp or a paid treatment. The glint stays while the service
// remains available even after the one-shot gesture settles.
private fun RootsPanel.keeper(
    b:LumenQuadBatch, tx:Float, ty:Float, u:Float, player:Float, tick:Long, clinic:Boolean, reserve:Int
) {
    val near=p[27] and 1!=0 && !dead
    val service=if(clinic)172 else 164
    val offered=near && (3..6).any { p[it]==service }
    val pose=when {
        offered -> 2f
        near && (!clinic || p[7]<100) -> 1f
        else -> 0f
    }
    // The home stall is directly under the Surveyor. Keep the attendant
    // on the right and the service mark above the Surveyor's head.
    val x=tx+.64f*u
    b.textured(x,ty,u,(tick%240L).toFloat(),if(clinic)1f else 0f,if(player<x)-1f else 1f,
        pose,if(tick!=0L)1f else 0f,-1,15)
    if(offered && b.canFitScene(3+reserve)){
        val cx=tx-.4f*u
        val cy=ty-1.78f*u
        val tint=if(clinic)0xff94ffd5.toInt() else 0xffffd771.toInt()
        b.rect(cx-.04f*u,cy-.17f*u,cx+.04f*u,cy+.17f*u,tint)
        b.rect(cx-.14f*u,cy-.04f*u,cx+.14f*u,cy+.04f*u,-1)
    }
}

// Keep the original procedural attendants when the texture is unavailable.
private fun RootsPanel.attendant(
    b:LumenQuadBatch, tx:Float, ty:Float, u:Float, player:Float, tick:Long
) {
    val healer=p[27] and 128!=0
    val open=(3..6).any { p[it]==172 }
    val near=p[27] and 1!=0 && !dead
    val beat=(tick%180)*.034906585f
    val lift=if(near)(1.5f-1.5f*cos(beat*2)).roundToInt() else 0
    val nod=if(sin(beat)>.57f)1 else 0
    val unit=u/16f
    val x=tx+8*unit
    val y=ty-33*unit
    val look=if(player<x)-1 else 0
    val ink=0xff211932.toInt()
    val cream=0xffffefce.toInt()
    val gold=0xffffbf5b.toInt()
    val cloth=if(healer)0xff276166.toInt() else 0xff673563.toInt()
    val silk=if(healer)0xff5bc9ae.toInt() else 0xffdb715b.toInt()
    val skin=if(healer)0xffefb784.toInt() else 0xffc87853.toInt()
    fun block(l:Int,t:Int,w:Int,h:Int,c:Int) {
        b.rect(x+unit*l,y+unit*t,x+unit*(l+w),y+unit*(t+h),c)
    }
    // Boots beneath the counter, mantle and a bright front pleat.
    block(-5,22,10,6,cloth)
    for(side in -1..1 step 2){
        block(side*3-1,28,3,4,ink)
        block(side*3-2,31,5,2,ink)
    }
    block(-6,12,12,12,ink)
    block(-7,15,14,8,ink)
    b.gradient(x-6*unit,y+15*unit,x+6*unit,y+24*unit,cloth,ink)
    block(-5,15,3,5,silk)
    block(-1,15,2,8,cloth)
    block(-1,15,1,7,gold)
    block(4,16,2,5,silk)
    // A blink and a glance toward the player under a heavy brow.
    fun head(l:Int,t:Int,w:Int,h:Int,c:Int)=block(l,t+nod,w,h,c)
    head(-5,4,10,10,ink)
    head(-4,7,8,5,skin)
    head(-4,8,6,2,if(healer)0xffffd496.toInt() else 0xffe89d63.toInt())
    head(4,9,1,2,skin)
    head(5,11,1,2,gold)
    for(side in -1..1 step 2) {
        val eye=2*side+look
        head(eye,9,2,if(tick%180 in 154..159)1 else 2,ink)
    }
    head(-4,12,8,2,silk)
    head(-3,14,5,1,cream)
    head(2,13,3,2,cloth)
    head(0,15,2,2,gold)
    if(healer) {
        // Green sprig tucked into a wrapped linen hood.
        head(-4,2,8,3,ink)
        head(-5,4,10,3,cream)
        head(-3,3,6,2,cream)
        head(-5,6,4,2,0xffc4d5b7.toInt())
        head(2,6,3,2,0xffc4d5b7.toInt())
        head(3,3,1,4,cloth)
        head(2,1,2,3,silk)
        head(4,2,2,2,0xffa7e07f.toInt())
        head(3,5,2,2,gold)
    } else {
        // Stepped plum cap with a knotted sash and a brass clasp.
        head(-4,2,9,4,ink)
        head(-3,3,7,2,cloth)
        head(1,1,4,2,silk)
        head(-6,5,12,3,ink)
        head(-5,5,10,2,silk)
        head(-5,6,8,1,gold)
        head(3,5,2,2,cream)
        head(4,7,1,2,cloth)
        head(-2,11,4,1,0xff824452.toInt())
    }
    // The vial brightens only while a paid treatment is actually offered.
    val hand=20-lift
    block(-7,hand,5,3,ink)
    block(-6,hand,3,2,skin)
    block(2,21,3,2,skin)
    if(healer) {
        block(-6,hand-5,2,3,cream)
        block(-7,hand-3,4,4,ink)
        block(-6,hand-3,2,3,if(open)0xff8effbf.toInt() else 0xff57a8a4.toInt())
        block(-6,hand-2,1,1,cream)
        block(-6,hand-6,2,1,gold)
        if(open) {
            block(-7,hand-9,1,3,cream)
            block(-8,hand-8,3,1,cream)
        }
    } else {
        val spin=if(near && cos(beat*6)<0)1 else 3
        block(-7,hand-4,4,5,ink)
        block(-6,hand-3,spin,3,gold)
        block(-6,hand-3,1,2,cream)
        block(2,19,3,2,gold)
        block(2,19,2,1,cream)
    }
}

// The two rows line up exactly with the three roof and three floor cells.
// Filled recesses mirror the authoritative WALL mask in the loft packet.
private fun RootsPanel.drawLoft(b:LumenQuadBatch,x:Float,y:Float,u:Float){
    if(p[13]!=1 || u<=0f || !b.canFitScene(48)) return
    val edge=0xff36212c.toInt()
    val iron=0xffb7c8b2.toInt()
    for(i in 0..5) {
        val cellX=x+(i%3-1)*u
        val cellY=y+(if(i<3)-2.5f else .5f)*u
        val l=cellX-.46f*u
        val r=cellX+.46f*u
        val t=cellY-.23f*u
        val bottom=cellY+.23f*u
        b.gradient(l,t,r,bottom,0xff181628.toInt(),0xff432f39.toInt())
        b.rect(l,bottom,r,bottom+.07f*u,0xff865d45.toInt())
        val filled=p[10] and (1 shl i)!=0
        if(filled) {
            b.gradient(l+.05f*u,t+.04f*u,r-.05f*u,bottom-.03f*u,0xfff3bd71.toInt(),0xff91502f.toInt())
            b.rect(l+.05f*u,t+.04f*u,r-.05f*u,t+.1f*u,0xffffe7a6.toInt())
            b.rect(l+.19f*u,cellY,r-.11f*u,cellY+.055f*u,0xffa15834.toInt())
            b.rect(l+.29f*u,cellY+.11f*u,r-.31f*u,cellY+.16f*u,edge)
        }
        for(sign in -1..1 step 2){
            val clip=cellX+sign*.32f*u
            b.gradient(clip-.04f*u,t,clip+.04f*u,bottom,if(filled)iron else 0xff796271.toInt(),edge)
        }
    }
}
