// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.content.res.Resources
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.io.File

/** A tiny chart of cells seen by the player. No terrain lookup and no save state.
 * One immutable copy crosses from a presented frame to the save lane. */
internal class TrailCard private constructor(
    val session:Long,val tick:Long,val region:String,val ink:String
) {
    companion object {
        const val WIDTH=21
        const val HEIGHT=13
        private const val COUNT=WIDTH*HEIGHT
        private const val MAX=512
        fun capture(chart:NightChart,sid:Long,tick:Long):TrailCard {
            val cells=CharArray(COUNT)
            for(i in 0 until COUNT){
                val kind=chart.cell(chart.x+i%WIDTH-WIDTH/2,chart.y+i/WIDTH-HEIGHT/2)
                cells[i]='0'+kind
            }
            return TrailCard(sid,tick,chart.region,cells.concatToString())
        }

        // A missing or stale thumbnail is an ordinary cache miss. Neither
        // reader nor writer ever opens a primary world or backup for writing.
        private fun path(root:File,slot:WorldSlot)=File(root,"trail-card-v1-"+slot.number)
        fun load(root:File,item:WorldListing):TrailCard? = runCatching {
            val file=path(root,item.slot)
            if(!file.isFile || file.length() !in 1L..MAX.toLong())return null
            val fields=file.readText().split('|')
            if(fields.size!=4 || fields[0]!=item.binding || item.saved<=0L ||
                fields[1]!=item.saved.toString() || fields[2].length !in 1..48 ||
                fields[2].any{it !in 'A'..'Z' && it !in 'a'..'z' && it!=' ' && it!='-'} ||
                fields[3].length!=COUNT || fields[3].any{it !in '0'..'5'})return null
            TrailCard(0L,0L,fields[2],fields[3])
        }.getOrNull()
    }

    fun store(root:File,item:WorldListing,sid:Long,now:Long):Boolean = runCatching {
        if(sid<=0L || session!=sid || tick>now || item.binding==null || item.deleted ||
            item.saved<=0L || region.isBlank())return false
        val text=listOf(item.binding,item.saved,region,ink).joinToString("|")
        if(text.length>MAX)return false
        path(root,item.slot).writeText(text)
        true
    }.getOrDefault(false)

    /** Three pixels per surveyed cell, with a brass frame and a white locator. */
    fun badge(resources:Resources,width:Int,height:Int):BitmapDrawable {
        val w=WIDTH*3+4
        val h=HEIGHT*3+4
        val pixels=IntArray(w*h){0xff171229.toInt()}
        val glow=when(region) {
            "Sunscar","Infernum" -> 0xffd17955
            "Rimepeak","Auroral Sea" -> 0xff5a9ab1
            "Lanternfen","Cloudpine" -> 0xff417a76
            "Vitrial Steppe","Crystal Vault" -> 0xff9369a6
            else -> 0xff535481
        }.toInt()
        for(i in pixels.indices) {
            val x=i%w
            val y=i/w
            if(x==0 || y==0 || x==w-1 || y==h-1) {
                pixels[i]=0xffc49964.toInt()
            } else if(x in 2 until w-2 && y in 2 until h-2) {
                val kind=ink[(y-2)/3*WIDTH+(x-2)/3]
                pixels[i]=when(kind) {
                    '1'->if(y<12)0xff383359.toInt() else glow
                    '2'->if(y%3==2)0xffc99284.toInt() else 0xff764c60.toInt()
                    '3'->if(y%3==2)0xff90efff.toInt() else 0xff3f8dc1.toInt()
                    '4'->if(y%3==2)0xffbade89.toInt() else 0xff4d9d83.toInt()
                    '5'->0xfff3b661.toInt()
                    else->pixels[i]
                }
            }
        }
        for(dy in -3..3)for(dx in -3..3){
            val distance=kotlin.math.abs(dy)+kotlin.math.abs(dx)
            if(distance<=3)pixels[(h/2+dy)*w+w/2+dx]=if(distance==3)0xff35213b.toInt() else 0xfffff1ba.toInt()
        }
        return BitmapDrawable(resources,Bitmap.createBitmap(pixels,w,h,Bitmap.Config.ARGB_8888)).apply {
            isFilterBitmap=false
            setBounds(0,0,width,height)
        }
    }
}
