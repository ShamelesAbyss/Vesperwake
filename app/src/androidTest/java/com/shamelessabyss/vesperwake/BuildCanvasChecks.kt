// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View

internal object BuildCanvasChecks {
    fun verify(context:Context) {
        val cells=IntArray(25*21)
        val view=BuildCanvas(context)
        view.terrain(-42,-15,25,21,cells)
        val d=context.resources.displayMetrics.density
        val size=(500+10*d).toInt()
        view.layout(0,0,size,size)
        val mid=size*.5f
        val u=(size-10*d)/25f
        var strokes=0
        var points=IntArray(0)
        var picked=IntArray(0)
        view.onStroke={ points=it; strokes++ }
        view.onSelection={x,y,r,b->picked=intArrayOf(x,y,r,b)}
        fun touch(action:Int,col:Int,row:Int,target:View=view) {
            val e=MotionEvent.obtain(0,20,action,mid+u*col,mid+u*row,0)
            try { target.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        fun multi(action:Int,gap:Int,offset:Int=0) {
            val props=Array(2) { MotionEvent.PointerProperties().apply {
                id=it; toolType=MotionEvent.TOOL_TYPE_FINGER
            }}
            val coords=Array(2) { MotionEvent.PointerCoords().apply {
                x=mid+(offset+if(it==0)-gap else gap)*u
                y=mid; pressure=1f; this.size=1f
            }}
            val e=MotionEvent.obtain(0,50,action,2,props,coords,0,0,1f,1f,0,0,InputDevice.SOURCE_TOUCHSCREEN,0)
            try { view.dispatchTouchEvent(e) } finally { e.recycle() }
        }
        val down=MotionEvent.ACTION_DOWN
        val move=MotionEvent.ACTION_MOVE
        val up=MotionEvent.ACTION_UP
        touch(down,0,0);touch(up,0,0)
        check(strokes==1 && points.contentEquals(intArrayOf(-30,-5)))
        touch(down,1,-1);touch(move,5,-1);touch(move,3,-1)
        check(strokes==1)
        touch(up,2,-1)
        check(strokes==2 && points.contentEquals(intArrayOf(-29,-6,-28,-6,-27,-6,-26,-6,-25,-6)))
        touch(down,-3,-3);touch(up,0,0)
        check(strokes==3 && points.contentEquals(intArrayOf(-33,-8,-32,-7,-31,-6,-30,-5)))
        touch(down,1,0);touch(move,1,12);touch(up,1,0)
        touch(down,1,0);touch(MotionEvent.ACTION_CANCEL,1,0);touch(up,1,0)
        touch(down,1,0);touch(move,2,0)
        multi(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),2)
        multi(move,4,2)
        multi(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),4,2)
        touch(up,-2,0)
        check(strokes==3)
        touch(down,0,0);touch(up,0,0)
        check(strokes==4 && points.contentEquals(intArrayOf(-31,-5)))
        view.resetView()
        view.selecting=true
        touch(down,3,1);touch(up,-4,-2)
        check(strokes==4 && picked.contentEquals(intArrayOf(-34,-7,-27,-4)))
        view.clearSelection()
        view.selecting=false
        view.panOnly=true
        touch(down,0,0);touch(up,3,3)
        check(strokes==4)
        view.panOnly=false
        touch(down,1,1)
        view.terrain(7,22,25,21,cells)
        touch(up,1,1)
        check(strokes==4)
        touch(down,-1,1)
        view.layout(0,0,size+80,size)
        touch(up,-1,1)
        check(strokes==4)
        view.terrain(7,22,25,21,IntArray(2))
        check(!view.performClick())
        check(cells.all { it==0 })

        fun render(v:View):Bitmap {
            v.layout(0,0,250,210)
            return Bitmap.createBitmap(250,210,Bitmap.Config.ARGB_8888).also { v.draw(Canvas(it)) }
        }
        view.terrain(-42,-15,25,21,cells)
        val initial=render(view)
        cells.fill(5)
        check(initial.sameAs(render(view)))
        view.grid=false
        check(!initial.sameAs(render(view)))
        val noGrid=render(view)
        view.ghost(-31,-5,3,1,intArrayOf(6,260,7))
        val valid=render(view)
        view.feedback(IntArray(25*21).apply { this[10*25+12]=2 })
        val blocked=render(view)
        check(!noGrid.sameAs(valid) && !valid.sameAs(blocked))
        view.feedback(IntArray(25*21).apply { this[10*25+12]=3 })
        val short=render(view)
        check(!blocked.sameAs(short))
        view.feedback(IntArray(25*21).apply { this[10*25+12]=4 })
        check(!short.sameAs(render(view)))
        view.feedback(null)
        view.clearGhost()
        check(noGrid.sameAs(render(view)))
        val wall=BuildCanvas.thumbnail(context,3,1,intArrayOf(6,4,6))
        check(!wall.isClickable && !wall.performClick())
        check(render(wall).sameAs(render(BuildCanvas.thumbnail(context,3,1,intArrayOf(256,4,256)))))
        check(!render(wall).sameAs(render(BuildCanvas.thumbnail(context,3,1,intArrayOf(6,260,6)))))
        val planks=BuildCanvas.thumbnail(context,3,1,intArrayOf(9,9,9))
        check(planks.contentDescription.contains("platforms") && !render(planks).sameAs(render(wall)))
        val under=IntArray(25*21)
        under[262]=BuildWindow.DECK_MARK
        view.terrain(-42,-15,25,21,under)
        view.cursor(-30,-5)
        check(view.contentDescription.contains("Timber platform"))
        val board=render(view)
        view.ghost(-30,-5,1,1,intArrayOf(10))
        check(!board.sameAs(render(view)) && view.contentDescription.contains("Lift platform"))
        BuildDeskChecks.verify(context)
    }
}
