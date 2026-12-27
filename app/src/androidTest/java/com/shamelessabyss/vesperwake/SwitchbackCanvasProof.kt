package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color

/** Detached Android Bitmap qualification; no game state, navigation or physical display claimed. */
internal fun verifySwitchbackCanvas() {
    ConstructionGhostChecks.verify()
    val image=Bitmap.createBitmap(128,128,Bitmap.Config.ARGB_8888)
    try {
        val canvas=Canvas(image)
        val painter=SwitchbackTargetPainter()
        fun paint(dir:Int,ready:Boolean,left:Float=0f,top:Float=0f,right:Float=128f,bottom:Float=128f,
                  x:Float=48f,y:Float=64f,size:Float=24f):Boolean {
            val count=canvas.saveCount
            return painter.draw(canvas,x,y,size,dir,left,top,right,bottom,ready)
                .also { check(canvas.saveCount==count) }
        }
        fun cells():Set<Pair<Int,Int>> = buildSet {
            for(y in 0 until image.height) for(x in 0 until image.width) {
                if(image.getPixel(x,y)!=Color.TRANSPARENT) add(Math.floorDiv(x-48,24) to Math.floorDiv(y-64,24))
            }
        }
        for(dir in listOf(-1,1)) {
            image.eraseColor(Color.TRANSPARENT)
            check(paint(dir,true) && cells()==setOf(0 to 0,dir to 0,dir to -1))
            check(image.getPixel(60,76)==Color.TRANSPARENT) // open corners leave center clear
            image.eraseColor(Color.TRANSPARENT)
            check(paint(dir,false) && cells()==setOf(0 to 0,dir to 0,dir to -1))
            check(image.getPixel(60,76)==0xffffc7cc.toInt()) // blocked cross intersects center
        }
        image.eraseColor(Color.TRANSPARENT)
        check(!paint(0,true) && !paint(2,true))
        check(!paint(1,true,x=Float.NaN) && !paint(1,true,y=Float.POSITIVE_INFINITY))
        check(!paint(1,true,size=Float.NaN) && !paint(1,true,size=7f) && !paint(1,true,size=257f))
        check(!paint(1,true,right=95f) && !paint(-1,true,left=25f))
        check(!paint(1,true,top=41f) && !paint(1,true,bottom=87f))
        check(!paint(1,true,left=90f,right=89f))
        val saved=canvas.save()
        try {
            canvas.clipRect(0,41,128,128)
            check(!paint(1,true))
        } finally {
            canvas.restoreToCount(saved)
        }
        check(cells().isEmpty())
        check(paint(1,true,left=48f,top=40f,right=96f,bottom=88f)) // exact rectangle edges
        check(cells()==setOf(0 to 0,1 to 0,1 to -1))
    } finally {
        image.recycle()
    }
}
