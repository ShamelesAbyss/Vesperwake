// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.NightBox

/** Host JVM. Exercise the real Vulkan encoder, including the debug receipt count. */
internal object FieldCaptionChecks {
    @JvmStatic fun main(args:Array<String>) {
        val font=LumenUiAtlas.bake()
        val batch=LumenQuadBatch(256,96)
        val space=FieldNoticeSpace()
        val lines=listOf("Aim at a block and hold Use", "Weapon drawn   /   Hold lock to sheathe",
            "Echo Chime   /   3 stone   /   permanent choice",
            "Longpoint   /   Plant your feet and aim straight",
            "Lost footing   /   Move now or set a lamp", "Saved", "Firefly · West 8")
        var cases=0
        for((width,d) in listOf(320 to 1f,1080 to 2.625f,988 to 1.375f,1840 to 2f))
            for(anchor in listOf(-80f,width*.5f,width+80f))
                for(room in listOf(0f,32*d))for(priority in listOf(false,true))for(label in lines) {
                    batch.clear()
                    space.begin(width,1700)
                    val top=80*d
                    val count=FieldCaption.status(batch,font,label,width,d,anchor,top,room,priority,space)
                    space.publish()
                    val glyphs=label.filter { it!=' ' }
                    check(count==glyphs.length && batch.count==count+5)
                    check(batch.criticalDrops==0 && batch.dropped==0)
                    for(i in 0 until batch.count) {
                        val q=i*16
                        val f=batch.floats
                        check(f[q]>=-.001f && f[q+2]<=width+.001f && f[q+2]>f[q])
                        check(f[q+1]>=top-4*d-.001f && f[q+3]<=top+maxOf(13*d,room)+4*d+.001f)
                        if(i<5)continue
                        val glyph=font.glyph(glyphs[i-5])
                        check(f[q+4]==glyph.u0 && f[q+5]==glyph.v0)
                        check(space.blocks(NightBox(f[q].toInt(),f[q+1].toInt(),1,1)))
                    }
                    cases++
                }
        val message=lines[1]
        val ink=message.count { it!=' ' }
        val full=LumenQuadBatch(ink+1,ink+1)
        check(FieldCaption.status(full,font,message,320,1f,160f,80f,40f,true,null)==ink)
        check(full.count==ink+1 && full.criticalDrops==0 && full.dropped==0)
        println("FIELD_CAPTION_PASS $cases layouts plus saturated scene")
    }
}
