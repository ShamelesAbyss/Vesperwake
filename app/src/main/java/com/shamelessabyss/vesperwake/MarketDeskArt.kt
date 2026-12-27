// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable

/** Small, desk-local sprites. The same coat colours as the Lantern House
 * portraits, with a distinct river keeper and four minted coin silhouettes. */
internal class MarketDeskArt(private val resources:Resources) {
    private val cache=mutableMapOf<Int,Bitmap>()
    fun coin(id:Int,size:Int)=icon(10+id,size)
    fun portrait(who:MarketKeeper,size:Int)=icon(who.ordinal,size)
    fun icon(id:Int,size:Int)=BitmapDrawable(resources,cache.getOrPut(id){paint(id)}).apply {
        setFilterBitmap(false)
        setBounds(0,0,size,size)
    }

    private fun paint(id:Int):Bitmap {
        val px=IntArray(24*24)
        fun rect(x:Int,y:Int,w:Int,h:Int,color:Int) {
            for(j in y until y+h)px.fill(color,j*24+x,j*24+x+w)
        }
        fun glint(x:Int,y:Int) {
            rect(x-1,y,3,1,-1)
            rect(x,y-2,1,5,-1)
        }
        val ink=0xff1a132d.toInt()
        val dusk=0xff493059.toInt()
        val gold=0xffffcd74.toInt()
        val pale=0xffffefb3.toInt()
        val log=0xffbb6543.toInt()
        val sea=0xff51bfa9.toInt()
        val mint=0xffa2f5ce.toInt()
        val violet=0xffc680ff.toInt()
        val ice=0xffb6defb.toInt()
        fun diamond(x:Int,y:Int,r:Int,color:Int) {
            for(i in -r..r) {
                val half=r-kotlin.math.abs(i)
                rect(x-half,y+i,half*2+1,1,color)
            }
        }
        fun disc(r:Int,color:Int) {
            for(i in -r..r) {
                val half=kotlin.math.sqrt((r*r-i*i).toDouble()).toInt()
                rect(11-half,11+i,half*2+1,1,color)
            }
        }
        fun flask(tone:Int) {
            rect(7,6,10,15,ink);rect(5,10,14,9,ink)
            rect(7,10,10,8,tone);rect(9,6,6,13,tone)
            rect(9,11,2,4,pale);rect(8,4,8,3,gold);rect(9,3,5,1,log)
        }
        when(id) {
            in 0..4 -> {
                val coat=intArrayOf(0xff4462a6.toInt(),0xff7659a0.toInt(),0xff925482.toInt(),
                    0xff338884.toInt(),0xffbd644d.toInt())[id]
                val trim=intArrayOf(ice,gold,0xffef91af.toInt(),mint,gold)[id]
                rect(4,8,16,13,ink);rect(2,17,20,7,ink);rect(4,16,16,8,coat)
                rect(6,9,12,7,0xffce774f.toInt());rect(7,10,11,5,0xffffbf89.toInt())
                rect(5,8,3,6,dusk);rect(6,9,2,3,log);rect(10,11,1,2,ink);rect(16,11,1,2,ink)
                rect(12,14,3,1,log);rect(6,16,12,2,trim);rect(10,18,3,6,dusk)
                diamond(11,19,2,gold);rect(4,20,2,4,dusk);rect(17,20,2,4,dusk)
                rect(5,4,14,5,ink);rect(7,2,10,3,ink);rect(3,7,18,3,ink)
                rect(6,5,12,3,coat);rect(8,3,8,3,coat);rect(4,7,16,2,trim)
                rect(15,5,2,2,gold);rect(5,8,8,1,pale)
                when(MarketKeeper.entries[id]) {
                    MarketKeeper.WICK -> { rect(17,16,5,7,gold);rect(18,17,3,5,ink);rect(19,18,1,3,pale) }
                    MarketKeeper.BRAN -> { rect(19,14,2,10,gold);rect(16,13,7,4,ice);rect(16,16,7,1,dusk) }
                    MarketKeeper.IVY -> { rect(11,3,1,4,pale);rect(10,4,3,1,pale);diamond(19,20,3,sea);glint(19,19) }
                    MarketKeeper.HOME -> { rect(17,18,6,5,log);diamond(20,18,3,gold);rect(19,20,2,3,ink) }
                    MarketKeeper.BANK -> { rect(6,4,2,3,sea);rect(4,2,3,3,mint);diamond(19,20,3,gold);rect(19,19,1,3,log) }
                }
            }
            in 10..13,162 -> {
                val slot=if(id==162)3 else id-10
                val tone=intArrayOf(gold,ice,0xffeaa257.toInt(),0xffdf7862.toInt())[slot]
                disc(11,ink);disc(10,tone);disc(8,dusk);disc(7,tone)
                when(slot) {
                    0 -> { diamond(11,11,5,dusk);diamond(11,11,2,pale) }
                    1 -> { rect(8,10,7,3,dusk);rect(10,7,3,9,dusk);rect(11,9,1,3,-1) }
                    2 -> { rect(8,8,7,2,dusk);rect(8,12,7,2,dusk) }
                    else -> { rect(8,8,7,7,dusk);rect(10,10,3,3,tone) }
                }
                glint(5,5)
            }
            163,166,167 -> {
                fun trunk(x:Int,y:Int) {
                    rect(x,y+1,16,6,ink);rect(x+1,y,14,8,ink)
                    rect(x+1,y+2,13,4,log);rect(x+2,y+1,10,1,gold);rect(x+3,y+4,5,1,dusk)
                    rect(x+10,y+2,5,4,gold);rect(x+11,y+1,3,6,gold);rect(x+12,y+3,2,2,log)
                }
                if(id==166) { trunk(6,5);trunk(2,12) } else trunk(4,8)
            }
            164 -> {
                rect(8,2,8,6,gold);rect(10,3,4,4,ink);rect(6,7,12,14,ink)
                rect(5,6,14,3,gold);rect(5,19,14,3,gold);rect(7,9,10,10,dusk)
                diamond(12,14,4,violet);glint(11,13)
            }
            165 -> {
                rect(3,6,18,14,ink);rect(5,5,14,16,ink)
                rect(4,7,16,12,log);rect(4,7,16,3,0xffe99f67.toInt())
                rect(4,6,16,2,sea);rect(4,6,6,1,mint)
                rect(7,12,3,2,dusk);rect(11,16,2,2,dusk);rect(14,11,3,2,gold)
            }
            176 -> { diamond(15,10,7,dusk);diamond(15,10,6,violet);diamond(8,15,7,ink);diamond(8,15,6,violet);glint(7,13) }
            172 -> { flask(sea);glint(13,14) }
            175 -> { diamond(13,11,8,log);diamond(7,15,6,dusk);diamond(7,14,5,0xffe99861.toInt());glint(14,7) }
            in 169..174 -> {
                rect(2,9,5,7,sea);rect(4,11,15,3,sea);rect(7,8,12,9,sea)
                rect(9,7,8,9,sea);rect(12,10,10,5,mint);rect(17,10,2,2,ink)
                rect(8,14,10,2,pale);rect(9,5,5,3,ice);glint(5,6)
            }
            161 -> { rect(7,4,10,5,gold);rect(5,7,14,14,log);rect(4,9,16,4,gold);rect(10,11,4,4,ink) }
            else -> { diamond(11,12,10,dusk);diamond(11,12,8,sea);diamond(11,12,6,ink);glint(11,12) }
        }
        return Bitmap.createBitmap(px,24,24,Bitmap.Config.ARGB_8888)
    }
}
