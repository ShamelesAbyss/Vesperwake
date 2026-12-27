// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** An inspection of one paused observation. A stroke is a request, never
 * an edit to this snapshot. A second finger can cancel the whole draft
 * until the final UP, even after the first has crossed several cells. */
internal class BuildCanvas(context:Context):View(context) {
    var onCursor:(Int,Int)->Unit={_,_->}
    var onStroke:(IntArray)->Unit={}
    var onCancelDraft:()->Unit={}
    val strokeOrigin:Int get()=if(mode==Mode.STROKE)first else -1
    var projectionOnly=false
    var pin=-1
        set(value){field=value;describe();invalidate()}
    var onSelection:(Int,Int,Int,Int)->Unit={_,_,_,_->}
    var grid=true
        set(value) { field=value; invalidate() }
    var selecting=false
        set(value) { if(field!=value)abort(); field=value }
    var panOnly=false
        set(value) { if(field!=value)abort(); field=value }

    private class Sheet(val x:Int,val y:Int,val w:Int,val h:Int,data:IntArray) {
        val tiles=data.copyOf()
        fun index(wx:Int,wy:Int):Int {
            val dx=wx-x
            val dy=wy-y
            return if(dx in 0 until w && dy in 0 until h)dy*w+dx else -1
        }
        fun wx(index:Int)=x+index%w
        fun wy(index:Int)=y+index/w
    }
    private var sheet:Sheet?=null
    private var plan:Sheet?=null
    private var status:IntArray?=null
    private var validPlan=true
    private var miniature=false
    private val selection=Rect()
    private var hasSelection=false
    private var cursor=-1
    private var player=-1
    private val density=resources.displayMetrics.density
    private val ink=Paint(0).apply { isFilterBitmap=false }
    private val src=Rect()
    private val dst=RectF()
    private var step=0f
    private var zoom=1f
    private var panX=0f
    private var panY=0f
    private var ox=0f
    private var oy=0f
    private var pad=0f

    private enum class Mode { IDLE, STROKE, BOX, PAN, ZOOM, CANCELLED }
    private var mode=Mode.IDLE
    private var first=-1
    private var last=-1
    private var prevX=0f
    private var prevY=0f
    private var span=0f
    private var trace=IntArray(0)
    private var visited=BooleanArray(0)
    private var count=0

    init {
        isFocusable=true
        isClickable=true
        contentDescription="Building cutaway"
    }
    companion object {
        fun thumbnail(context:Context,w:Int,h:Int,tiles:IntArray):View=BuildCanvas(context).apply {
            miniature=true
            isFocusable=false
            isClickable=false
            grid=false
            terrain(0,0,w,h,tiles)
            val boards=tiles.count { deck(it) }
            contentDescription="Design preview. $w by $h tiles."+
                if(boards>0)" Timber platforms: $boards." else ""
        }
        private fun fits(x:Int,y:Int,w:Int,h:Int,tiles:IntArray)=w>0 && h>0 &&
            w.toLong()*h==tiles.size.toLong() && x.toLong()+w-1<=Int.MAX_VALUE && y.toLong()+h-1<=Int.MAX_VALUE
        private fun front(code:Int)=if(code and 255 in 1..5)code and 255 else 0
        private fun wall(code:Int)=code and 256!=0 || code and 255==6
        private fun deck(code:Int)=code==BuildWindow.PLATFORM || code and BuildWindow.DECK_MARK!=0
    }

    fun terrain(x:Int,y:Int,w:Int,h:Int,tiles:IntArray) {
        val old=sheet
        val same=old!=null && old.x==x && old.y==y && old.w==w && old.h==h
        if(same && old!!.tiles.contentEquals(tiles))return
        abort()
        status=null
        if(!fits(x,y,w,h,tiles)) {
            sheet=null
            contentDescription="Building area unavailable"
            clearSelection()
            clearGhost()
            cursor=-1
            player=-1
            invalidate()
            return
        }
        sheet=Sheet(x,y,w,h,tiles)
        if(!same) {
            clearSelection()
            clearGhost()
            player=-1
            cursor=if(miniature)-1 else (h/2)*w+w/2
            if(!miniature)visited=BooleanArray(tiles.size)
            resetView()
            requestLayout()
        }
        describe()
        invalidate()
    }
    fun hero(x:Int,y:Int) {
        player=sheet?.index(x,y) ?: -1
        invalidate()
    }
    fun cursor(x:Int,y:Int) {
        cursor=sheet?.index(x,y) ?: -1
        if(mode==Mode.IDLE)reveal()
        describe()
        invalidate()
    }
    fun ghost(x:Int,y:Int,w:Int,h:Int,tiles:IntArray,valid:Boolean=true) {
        // 7 and RECLAIM are removal stencils only.
        plan=if(fits(x,y,w,h,tiles))Sheet(x,y,w,h,tiles) else null
        validPlan=valid
        describe()
        invalidate()
    }
    fun clearGhost() { plan=null;describe();invalidate() }
    fun feedback(flags:IntArray?) {
        status=flags?.takeIf { it.size==sheet?.tiles?.size }?.copyOf()
        describe()
        invalidate()
    }
    fun select(x:Int,y:Int,otherX:Int,otherY:Int) {
        // Inclusive world bounds, even for a one-cell selection.
        selection.set(min(x,otherX),min(y,otherY),max(x,otherX),max(y,otherY))
        hasSelection=true
        invalidate()
    }
    fun clearSelection() { hasSelection=false; invalidate() }
    fun resetView() {
        abort()
        zoom=1f; panX=0f; panY=0f
        arrange()
        invalidate()
    }
    private fun describe() {
        val s=sheet ?: return
        if(miniature)return
        if(cursor !in s.tiles.indices) {
            contentDescription="Building cutaway"
            return
        }
        val id=s.tiles[cursor]
        val name=when(front(id)) {
            1->"Moss";2->"Earth";3->"Stone";4->"Lumen";5->"Bedrock"
            else->when{deck(id)->"Timber platform";wall(id)->"Timber wall";else->"Air"}
        }
        val backed=if(wall(id) && (front(id)!=0 || deck(id)))" over timber" else ""
        val covered=if(deck(id) && front(id)!=0)" covering a platform" else ""
        val mark=plan?.let { it.tiles.getOrNull(it.index(s.wx(cursor),s.wy(cursor))) } ?: 0
        val intent=when {
            mark==BuildWindow.RECLAIM->" Lift platform."
            deck(mark)->" Place timber platform."
            else->""
        }
        val advice=when(status?.get(cursor)) {
            1->" Ready.";2->" Obstructed.";3->" Missing materials.";4->" Out of reach.";else->""
        }
        val start=if(cursor==pin)" Span starts here." else ""
        contentDescription="$name$covered$backed at ${s.wx(cursor)}, ${s.wy(cursor)}.$start$intent$advice"
    }
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
        val w=resolveSize((340*density).roundToInt(),widthMeasureSpec)
        val s=sheet
        val shape=if(s==null).75f else s.h.toFloat()/s.w
        val h=if(miniature)(w*shape).coerceIn(64*density,144*density)
            else (w*shape).coerceIn(184*density,350*density)
        setMeasuredDimension(w,resolveSize(h.roundToInt(),heightMeasureSpec))
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        abort()
        val oldStep=step
        arrange()
        if(oldStep>0 && step>0) {
            panX*=step/oldStep
            panY*=step/oldStep
            arrange()
        }
    }
    private fun arrange() {
        val s=sheet ?: return
        pad=min(density*(if(miniature)3 else 5),min(width,height)*.1f)
        val w=width-2*pad
        val h=height-2*pad
        step=min(w/s.w,h/s.h)*zoom
        val dx=max(0f,(step*s.w-w)*.5f)
        val dy=max(0f,(step*s.h-h)*.5f)
        panX=panX.coerceIn(-dx,dx)
        panY=panY.coerceIn(-dy,dy)
        ox=(width-s.w*step)*.5f+panX
        oy=(height-s.h*step)*.5f+panY
    }
    private fun reveal() {
        val s=sheet ?: return
        if(step<=0 || cursor<0)return
        val x=ox+step*(cursor%s.w+.5f)
        val y=oy+step*(cursor/s.w+.5f)
        val mx=min(width*.5f,pad+step*.56f)
        val my=min(height*.5f,pad+step*.56f)
        panX+=x.coerceIn(mx,width-mx)-x
        panY+=y.coerceIn(my,height-my)-y
        arrange()
    }
    private fun hit(x:Float,y:Float):Int {
        val s=sheet ?: return -1
        if(!x.isFinite() || !y.isFinite() || step<=0 || x<pad || x>=width-pad || y<pad || y>=height-pad)return -1
        val col=floor((x-ox)/step).toInt()
        val row=floor((y-oy)/step).toInt()
        return if(col in 0 until s.w && row in 0 until s.h)row*s.w+col else -1
    }

    private fun mark(i:Int) {
        if(visited[i])return
        if(count==trace.size)trace=trace.copyOf(max(16,count*2))
        trace[count++]=i
        visited[i]=true
    }
    private fun sample(i:Int) {
        val s=sheet ?: return
        if(i<0) { abort(); return }
        if(last==i)return
        if(first<0)first=i
        if(mode==Mode.STROKE) {
            // Fill gaps between batched input samples without charging a
            // second visit or including extra neighbors on a diagonal.
            val from=if(last<0)i else last
            var x=from%s.w
            var y=from/s.w
            val endX=i%s.w
            val endY=i/s.w
            val dx=abs(endX-x)
            val dy=-abs(endY-y)
            var err=dx+dy
            while(true) {
                mark(y*s.w+x)
                if(x==endX && y==endY)break
                val twice=err*2
                if(twice>=dy) { err+=dy; x+=if(x<endX)1 else -1 }
                if(twice<=dx) { err+=dx; y+=if(y<endY)1 else -1 }
            }
        }
        cursor=i
        last=i
        onCursor(s.wx(i),s.wy(i))
        describe()
        invalidate()
    }
    private fun abort(completed:Boolean=false) {
        val cancel=!completed && mode==Mode.STROKE && count>0
        for(i in 0 until count)visited[trace[i]]=false
        count=0
        first=-1
        last=-1
        mode=Mode.IDLE
        if(cancel)onCancelDraft()
        parent?.requestDisallowInterceptTouchEvent(false)
        invalidate()
    }
    override fun onDetachedFromWindow() {
        abort()
        super.onDetachedFromWindow()
    }

    private fun pinch(e:MotionEvent,start:Boolean) {
        val ax=e.getX(0)
        val ay=e.getY(0)
        val bx=e.getX(1)
        val by=e.getY(1)
        val x=(ax+bx)*.5f
        val y=(ay+by)*.5f
        val length=hypot(ax-bx,ay-by).coerceAtLeast(1f)
        if(!x.isFinite() || !y.isFinite() || !length.isFinite()) { abort(); return }
        if(!start && span>0) {
            val next=(zoom*length/span).coerceIn(1f,8f)
            val factor=next/zoom
            panX=x-width*.5f+(panX+width*.5f-prevX)*factor
            panY=y-height*.5f+(panY+height*.5f-prevY)*factor
            zoom=next
            arrange()
            invalidate()
        }
        prevX=x
        prevY=y
        span=length
    }

    override fun onTouchEvent(e:MotionEvent):Boolean {
        if(miniature)return false
        if(!isEnabled || sheet==null || step<=0) {
            if(mode!=Mode.IDLE)abort()
            return false
        }
        when(e.actionMasked) {
            MotionEvent.ACTION_DOWN->{
                abort()
                parent?.requestDisallowInterceptTouchEvent(true)
                prevX=e.x
                prevY=e.y
                val i=hit(e.x,e.y)
                mode=when {
                    panOnly || i<0 -> Mode.PAN
                    selecting -> Mode.BOX
                    else -> Mode.STROKE
                }
                if(mode!=Mode.PAN)sample(i)
            }
            MotionEvent.ACTION_POINTER_DOWN->{
                abort()
                parent?.requestDisallowInterceptTouchEvent(true)
                mode=Mode.ZOOM
                pinch(e,true)
            }
            MotionEvent.ACTION_MOVE->when {
                mode==Mode.ZOOM && e.pointerCount>=2->pinch(e,false)
                e.pointerCount!=1->abort()
                mode==Mode.PAN->{
                    panX+=e.x-prevX
                    panY+=e.y-prevY
                    prevX=e.x
                    prevY=e.y
                    arrange()
                    invalidate()
                }
                mode==Mode.STROKE || mode==Mode.BOX->{
                    for(j in 0 until e.historySize) {
                        sample(hit(e.getHistoricalX(j),e.getHistoricalY(j)))
                        if(mode==Mode.IDLE)break
                    }
                    if(mode!=Mode.IDLE)sample(hit(e.x,e.y))
                }
            }
            MotionEvent.ACTION_POINTER_UP->mode=Mode.CANCELLED
            MotionEvent.ACTION_CANCEL->abort()
            MotionEvent.ACTION_UP->{
                if((mode==Mode.STROKE || mode==Mode.BOX) && e.pointerCount==1) {
                    sample(hit(e.x,e.y))
                    if(mode!=Mode.IDLE)performClick()
                }
                abort()
            }
        }
        return true
    }

    override fun performClick():Boolean {
        val s=sheet ?: return false
        if(!isEnabled || miniature || panOnly || cursor<0)return false
        if(mode==Mode.IDLE) {
            mode=if(selecting)Mode.BOX else Mode.STROKE
            sample(cursor)
        }
        if(mode==Mode.BOX && first>=0 && last>=0) {
            select(s.wx(first),s.wy(first),s.wx(last),s.wy(last))
            abort()
            onSelection(selection.left,selection.top,selection.right,selection.bottom)
        } else if(mode==Mode.STROKE && count>0) {
            val xy=IntArray(count*2)
            for(i in 0 until count) {
                xy[2*i]=s.wx(trace[i])
                xy[2*i+1]=s.wy(trace[i])
            }
            abort(completed=true)
            onStroke(xy)
        } else return false
        super.performClick()
        return true
    }
    override fun onKeyDown(keyCode:Int,event:KeyEvent):Boolean {
        val s=sheet ?: return super.onKeyDown(keyCode,event)
        if(!isEnabled || miniature || cursor<0 || mode!=Mode.IDLE)return super.onKeyDown(keyCode,event)
        val x=cursor%s.w
        val y=cursor/s.w
        val next=when(keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT->if(x>0)cursor-1 else cursor
            KeyEvent.KEYCODE_DPAD_RIGHT->if(x+1<s.w)cursor+1 else cursor
            KeyEvent.KEYCODE_DPAD_UP->if(y>0)cursor-s.w else cursor
            KeyEvent.KEYCODE_DPAD_DOWN->if(y+1<s.h)cursor+s.w else cursor
            else->return super.onKeyDown(keyCode,event)
        }
        cursor(s.wx(next),s.wy(next))
        onCursor(s.wx(next),s.wy(next))
        return true
    }

    private fun block(c:Canvas,x:Float,y:Float,w:Float,h:Float,rgb:Int,a:Int=255) {
        ink.color=rgb or (a shl 24)
        c.drawRect(x,y,x+w,y+h,ink)
    }
    private fun border(c:Canvas,x:Float,y:Float,w:Float,h:Float,size:Float,rgb:Int,alpha:Int=255) {
        block(c,x,y,w,size,rgb,alpha);block(c,x,y+h-size,w,size,rgb,alpha)
        block(c,x,y,size,h,rgb,alpha);block(c,x+w-size,y,size,h,rgb,alpha)
    }
    private fun layer(c:Canvas,s:Sheet,i:Int,id:Int,x:Float,y:Float,alpha:Int) {
        val wx=s.wx(i)
        val wy=s.wy(i)
        val salt=wx*73856093 xor (wy*19349663)
        val grain=(salt xor (salt ushr 9)) and 3
        fun seam(code:Int)=when(id){
            7->!deck(code) || front(code)!=0
            6->!wall(code)
            else->front(code)!=id
        }
        var mask=0
        if(i<s.w || seam(s.tiles[i-s.w]))mask=mask or 1
        if(i%s.w==s.w-1 || seam(s.tiles[i+1]))mask=mask or 2
        if(i>=s.tiles.size-s.w || seam(s.tiles[i+s.w]))mask=mask or 4
        if(i%s.w==0 || seam(s.tiles[i-1]))mask=mask or 8
        val v=((id-1)*4+grain)*16
        src.set(mask*16,v,mask*16+16,v+16)
        dst.set(x,y,x+step,y+step)
        ink.alpha=alpha
        c.drawBitmap(BuildCutawayInk.tiles,src,dst,ink)
    }

    private fun tile(c:Canvas,s:Sheet,i:Int,x:Float,y:Float,alpha:Int) {
        val code=s.tiles[i]
        val fg=front(code)
        val backed=wall(code)
        if(backed && (fg==0 || fg==4))layer(c,s,i,6,x,y,alpha)
        if(fg==4) {
            block(c,x-step*.26f,y-step*.25f,step*1.52f,step*1.5f,0xffb659,alpha/10)
            block(c,x,y,step,step,0xffc753,alpha/8)
        }
        if(fg!=0)layer(c,s,i,fg,x,y,alpha)
        if(deck(code)){
            if(fg==0)layer(c,s,i,7,x,y,alpha)
            else {
                // A covered board persists, but offers no contact plane.
                block(c,x+step*.1f,y+step*.69f,step*.8f,step*.21f,0x321e32,alpha)
                block(c,x+step*.15f,y+step*.73f,step*.7f,step*.08f,0xffce81,alpha)
            }
        }
        if(backed && fg!=0 && fg!=4) {
            // A brass peg calls out backing even behind opaque masonry.
            block(c,x+.68f*step,y+.1f*step,step*.23f,step*.23f,0x392335,alpha)
            block(c,x+.73f*step,y+.14f*step,step*.13f,step*.13f,0xf7ac62,alpha)
        }
    }
    private fun tint(flag:Int)=when(flag) {
        2->0xff7478;3->0xffbf55;4->0xcab0ff;else->0x72f6d6
    }
    private fun hint(c:Canvas,x:Float,y:Float,flag:Int,erase:Boolean) {
        val color=if(erase && flag<2)0xffb599 else tint(flag)
        val p=step/12
        block(c,x,y,step,step,color,55)
        border(c,x,y,step,step,max(1f,p*.7f),color,222)
        if(erase || flag>=2) {
            block(c,x+2*p,y+2*p,8*p,8*p,0x141224,194)
            when(flag) {
                3->{ // Missing stock
                    block(c,x+5*p,y+3*p,2*p,4*p,color)
                    block(c,x+5*p,y+8*p,2*p,p,color)
                }
                4->{ // Reach limit
                    block(c,x+3*p,y+3*p,p,6*p,color)
                    block(c,x+8*p,y+3*p,p,6*p,color)
                    block(c,x+5*p,y+5*p,2*p,2*p,color)
                }
                else->for(j in 0..4) {
                    block(c,x+(3+j)*p,y+(3+j)*p,2*p,2*p,color)
                    block(c,x+(7-j)*p,y+(3+j)*p,2*p,2*p,color)
                }
            }
        }
    }

    private fun bounds(c:Canvas,x:Float,y:Float,w:Float,h:Float,color:Int,p:Float) {
        border(c,x,y,w,h,p,color,149)
        val arm=min(step*.34f,6*p)
        for(i in 0..3) {
            val left=i%2==0
            val top=i<2
            val l=if(left)x else x+w-arm
            val t=if(top)y else y+h-arm
            val a=if(left)x else x+w-2*p
            val b=if(top)y else y+h-2*p
            block(c,l-p,b-p,arm+2*p,4*p,0x161025,218)
            block(c,a-p,t-p,4*p,arm+2*p,0x161025,218)
            block(c,l,b,arm,2*p,color)
            block(c,a,t,2*p,arm,color)
            block(c,a,b,2*p,2*p,0xfff2c0)
        }
    }

    override fun onDraw(c:Canvas) {
        val w=width.toFloat()
        val h=height.toFloat()
        val sky=BuildCutawayInk.sky
        val k=max(w/sky.width,h/sky.height)
        dst.set((w-sky.width*k)*.5f,(h-sky.height*k)*.5f,(w+sky.width*k)*.5f,(h+sky.height*k)*.5f)
        ink.alpha=255
        c.drawBitmap(sky,null,dst,ink)
        val s=sheet ?: return
        if(step<=0)return
        val save=c.save()
        c.clipRect(pad,pad,w-pad,h-pad)
        val x0=max(0,floor((pad-ox)/step).toInt())
        val x1=min(s.w,ceil((w-pad-ox)/step).toInt())
        val y0=max(0,floor((pad-oy)/step).toInt())
        val y1=min(s.h,ceil((h-pad-oy)/step).toInt())
        val p=max(1f,min(density,step*.065f))
        val gw=step*s.w
        val gh=step*s.h
        if(!miniature)block(c,ox,oy,gw,gh,0x0a1226,54)
        for(row in y0 until y1)for(col in x0 until x1) {
            val i=row*s.w+col
            if(s.tiles[i]!=0)tile(c,s,i,ox+col*step,oy+row*step,255)
        }
        if(grid && !miniature) {
            for(col in x0..x1)block(c,ox+col*step,oy,p,gh,0xd0dfff,if((s.x+col)%5==0)72 else 31)
            for(row in y0..y1)block(c,ox,oy+row*step,gw,p,0xd0dfff,if((s.y+row)%5==0)72 else 31)
        }
        if(!miniature) {
            border(c,ox,oy,gw,gh,p,0xe6c494,149)
            val g=plan
            if(g!=null || count>0 || status!=null) {
                for(row in y0 until y1)for(col in x0 until x1) {
                    val i=row*s.w+col
                    val j=g?.index(s.x+col,s.y+row) ?: -1
                    val code=if(j>=0)g!!.tiles[j] else 0
                    var flag=status?.get(i) ?: 0
                    if(code==0 && (projectionOnly || !visited[i]) && flag==0)continue
                    val x=ox+col*step
                    val y=oy+row*step
                    val erase=code and 255==7 || code==BuildWindow.RECLAIM
                    if(code!=0) {
                        if(!erase)tile(c,g!!,j,x,y,182)
                        if(flag==0 && !validPlan)flag=2
                    }
                    hint(c,x,y,flag,erase)
                }
            }
            if(player>=0) {
                val x=ox+step*(player%s.w)
                val y=oy+step*(player/s.w+1)
                dst.set(x,y-1.5f*step,x+step,y)
                ink.alpha=255
                c.drawBitmap(BuildCutawayInk.figure,null,dst,ink)
            }
            if(mode==Mode.BOX && first>=0 && last>=0) {
                val x=min(first%s.w,last%s.w)
                val y=min(first/s.w,last/s.w)
                val dx=abs(first%s.w-last%s.w)+1
                val dy=abs(first/s.w-last/s.w)+1
                selectionFrame(c,x,y,dx,dy,p)
            } else if(hasSelection) {
                val x=max(s.x,selection.left)
                val y=max(s.y,selection.top)
                val r=min(s.x+s.w-1,selection.right)
                val b=min(s.y+s.h-1,selection.bottom)
                if(x<=r && y<=b)selectionFrame(c,x-s.x,y-s.y,r-x+1,b-y+1,p)
            }
            if(pin in s.tiles.indices){
                val x=ox+step*(pin%s.w)
                val y=oy+step*(pin/s.w)
                val u=step/12f
                block(c,x+2*u,y-4*u,3*u,15*u,0x1d1a38)
                block(c,x+3*u,y-3*u,u,13*u,0xffd793)
                block(c,x+4*u,y-3*u,7*u,4*u,0x258789)
                block(c,x+4*u,y-3*u,6*u,u,0x99ffde)
            }
            if(cursor>=0 && mode!=Mode.BOX) {
                val x=ox+step*(cursor%s.w)
                val y=oy+step*(cursor/s.w)
                bounds(c,x,y,step,step,0xffcc73,p)
            }
        }
        c.restoreToCount(save)
        val rim=max(1f,pad*.32f)
        border(c,0f,0f,w,h,rim*3,0x17132c)
        border(c,rim,rim,w-2*rim,h-2*rim,rim,0x896078)
        for(i in 0..3) {
            val x=if(i%2==0)rim else w-rim*6
            val y=if(i<2)rim else h-rim*6
            border(c,x,y,rim*5,rim*5,rim,0xe5a05f)
            block(c,x+2*rim,y+2*rim,rim,rim,0xffda84)
        }
    }

    private fun selectionFrame(c:Canvas,col:Int,row:Int,cols:Int,rows:Int,p:Float) {
        val x=ox+col*step
        val y=oy+row*step
        block(c,x,y,cols*step,rows*step,0x7ef5d0,43)
        bounds(c,x,y,cols*step,rows*step,0x7ef5d0,p)
    }
}
