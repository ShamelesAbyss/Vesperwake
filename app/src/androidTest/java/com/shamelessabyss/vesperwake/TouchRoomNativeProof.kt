package com.shamelessabyss.vesperwake

import android.graphics.Bitmap
import android.graphics.Canvas

/** Detached actual Canvas paint check. No active window, posture or keyboard device is claimed. */
internal fun verifyTouchRoomNativeProof() {
    val notice=TouchRoomNotice()
    val pixels=Bitmap.createBitmap(240,316,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(pixels)
    try {
        check(notice.update(240,316,143,1f)==0)
        check(notice.baseDescription().contains("keyboard or controller"))
        check(notice.worldHint("Stone ready.").contains("controller. Stone ready."))
        check(notice.statusDetail()=="Keys/controller, or unfold")
        notice.drawBeforeFrame(canvas,240,1f)
        check(pixels.getPixel(12,10)!=0 && pixels.getPixel(12,45)==0)
        pixels.eraseColor(0)
        check(notice.update(240,316,144,1f)==144) // same-size dock moved by exactly one pixel
        check(!notice.baseDescription().contains("Not enough room"))
        check(notice.statusDetail()==null && notice.worldHint("Mine")=="Vesperwake world. Mine")
        notice.drawBeforeFrame(canvas,240,1f)
        check(pixels.getPixel(12,10)==0)
        check(notice.update(240,143,144,1f)==0 && notice.limited) // size-only transition
    } finally { pixels.recycle() }
}
