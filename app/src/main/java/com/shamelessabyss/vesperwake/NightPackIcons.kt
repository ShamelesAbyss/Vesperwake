// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import com.shamelessabyss.vesperwake.core.Tile

// Menu artwork only. All positive sprite keys belong to existing Kit rows.
internal const val MOSSBOUND_BADGE=-5
internal const val KILN_BADGE=-6

internal fun nightToolArt(tile:Tile?)=when(tile) {
    Tile.EARTH -> -1
    Tile.MOSS -> -2
    Tile.STONE -> -3
    Tile.LUMEN -> -4
    else -> 0
}

/** Original menu sprites confined to this dialog. Gameplay remains on LUMEN. */
internal class NightPackIcons(private val resources:Resources) {
    private val cache=HashMap<Int,Bitmap>()
    private val brass=0xffdf9859.toInt()
    private val gold=0xffffdc94.toInt()
    private val shade=0xff644469.toInt()
    private val silver=0xffdce9ff.toInt()
    private val mint=0xff74d6be.toInt()
    private val violet=0xffc995ed.toInt()

    fun badge(id:Int,size:Int)=BitmapDrawable(resources,cache.getOrPut(id){make(id)}).apply {
        setFilterBitmap(false)
        setBounds(0,0,size,size)
    }

    // Portrait seals use their own cache. No portrait number can enter the
    // item catalogue or a saved link. Match the coats and tools of Lantern House.
    private val traders=mutableMapOf<NightStores.Trader,Bitmap>()
    fun portrait(who:NightStores.Trader,size:Int)=BitmapDrawable(resources,
        traders.getOrPut(who) { paintTrader(who) }).apply {
            setFilterBitmap(false)
            setBounds(0,0,size,size)
        }
    // The heart fruit hangs on the side of the actual tree. Neither stamp
    // occupies an item id or a gameplay atlas slot.
    private val bowers=mutableMapOf<Boolean,Bitmap>()
    fun bower(offset:Int,size:Int)=BitmapDrawable(resources,
        bowers.getOrPut(offset<0) { paintBower(offset<0) }).apply {
            setFilterBitmap(false)
            setBounds(0,0,size,size)
        }
    private fun paintBower(west:Boolean):Bitmap {
        val canopy=arrayOf(
            "           oooo",
            "         oogmmmoo",
            "       oogmmtttmmo  o",
            "      oggmtmmtttdo oo",
            "   oooomttttddmddoo",
            "  ommmtddmtdttdmmtmo",
            " omtmmttdddbdtmmmttmo",
            " omtttdttdowgtttdtdoo",
            "otdttdddowobdtdddodbo",
            "odddboobobwbdooobobgo",
            " oo b  ogbbwo   ogbo",
            "   oo   obbgo    go",
            "  omto  owgo   oo oo",
            "   oo   ogbo  ofrofrro",
            "        ogbo  orrrrpro",
            "  g     owgo  oprrrrpo",
            " gsg   obwgo   oppppo",
            "  g    ogbwo    oppo",
            "   mt  ogbwo tm  oo",
            "    dtobbwgodd    g",
            "  otobbgwwgbboto gsg",
            " ombbgwoobwgobmmo g",
            "ottdoo   oobgoddto",
            "ooo        ooo ooo"
        )
        val pixels=IntArray(24*24)
        for((y,row) in canopy.withIndex())for((x,key) in row.withIndex()) {
            pixels[y*24+(if(west)23-x else x)]=when(key) {
                'o' -> 0xff20142e.toInt()
                'd' -> 0xff236074.toInt()
                't' -> 0xff379d91.toInt()
                'm' -> mint
                'g' -> gold
                'b' -> 0xff7a4153.toInt()
                'w' -> brass
                's' -> silver
                'f' -> 0xffffe5bf.toInt()
                'r' -> 0xffff826a.toInt()
                'p' -> 0xffc14062.toInt()
                else -> 0
            }
        }
        return Bitmap.createBitmap(pixels,24,24,Bitmap.Config.ARGB_8888)
    }

    private fun paintTrader(who:NightStores.Trader):Bitmap {
        val px=IntArray(20*20)
        fun block(x:Int,y:Int,w:Int,h:Int,color:Int) {
            for(j in y until y+h) for(i in x until x+w)px[j*20+i]=color
        }
        val ink=0xff21182e.toInt()
        val coat=when(who) {
            NightStores.Trader.WICK -> 0xff925482.toInt()
            NightStores.Trader.IVY -> 0xff338884.toInt()
            NightStores.Trader.BRAN -> 0xffbd644d.toInt()
        }
        val trim=when(who) {
            NightStores.Trader.WICK -> 0xffef91af.toInt()
            NightStores.Trader.IVY -> mint
            NightStores.Trader.BRAN -> gold
        }
        block(3,12,12,7,ink);block(1,15,16,4,ink)
        block(4,12,10,6,coat);block(2,15,14,3,coat)
        block(4,13,10,1,trim);block(8,14,2,4,shade);block(8,14,2,2,gold)
        block(3,4,12,9,ink);block(5,6,9,5,0xffefae7c.toInt())
        block(6,10,7,2,0xffbc704f.toInt());block(7,11,5,1,0xffffcb95.toInt())
        block(7,7,1,2,ink);block(12,7,1,2,ink)
        block(4,3,10,3,coat);block(6,1,6,3,trim);block(6,2,5,2,coat)
        block(2,5,14,1,trim);block(4,6,2,3,coat)
        when(who) {
            NightStores.Trader.WICK -> {
                block(15,10,3,8,brass);block(14,11,5,6,brass)
                block(15,12,3,4,gold);block(16,13,1,2,silver)
            }
            NightStores.Trader.IVY -> {
                block(14,11,3,3,silver);block(13,13,5,5,mint)
                block(14,15,3,1,silver);block(15,14,1,3,silver)
                block(9,2,1,3,silver);block(8,3,3,1,silver)
            }
            NightStores.Trader.BRAN -> {
                block(6,10,8,2,brass);block(8,12,4,1,brass)
                block(16,9,2,9,brass);block(14,8,6,3,shade);block(14,8,6,1,silver)
                block(14,9,2,2,silver)
            }
        }
        return Bitmap.createBitmap(px,20,20,Bitmap.Config.ARGB_8888)
    }

    private fun make(id:Int):Bitmap {
        ArsenalFrames.forItem(id)?.let {
            return Bitmap.createBitmap(it.badge(),32,32,Bitmap.Config.ARGB_8888)
        }
        val px=IntArray(16*16)
        fun bar(x:Int,y:Int,width:Int,height:Int,color:Int) {
            for(j in y until y+height) for(i in x until x+width) px[j*16+i]=color
        }
        fun dot(x:Int,y:Int,color:Int)=bar(x,y,1,1,color)
        fun gem(x:Int,y:Int,tone:Int) {
            bar(x+1,y,2,6,tone);bar(x,y+1,4,4,tone)
            bar(x+1,y+1,1,3,silver);bar(x+3,y+3,1,2,shade)
        }
        fun haft(tone:Int=brass) { for(i in 0..9) bar(i+2,12-i,2,2,tone) }
        val tone=when(id) {
            7,9,11,21,-2 -> mint
            14,16,22,-3 -> 0xffb4b5d8.toInt()
            18,23,24,-4 -> violet
            else -> brass
        }
        when(id) {
            KILN_BADGE -> {
                val ember=0xffff7250.toInt()
                val dark=0xff24192f.toInt()
                bar(2,12,12,3,dark);bar(3,12,10,2,shade);bar(4,12,5,1,silver)
                bar(5,9,6,3,shade);bar(7,10,2,2,brass)
                bar(3,8,10,2,brass);bar(2,7,12,1,gold)
                bar(4,5,8,2,ember);bar(6,3,4,3,ember);bar(8,1,2,2,ember)
                bar(5,4,2,2,brass);dot(11,3,gold);dot(3,2,brass)
                bar(6,5,4,2,gold);bar(7,4,2,3,0xfffff1d5.toInt())
                dot(3,9,mint);dot(12,9,mint)
            }
            -1,-2,-3 -> {
                bar(2,6,12,5,tone);bar(4,4,8,9,tone)
                bar(3,10,3,2,shade);bar(6,11,6,2,shade)
                bar(4,5,4,1,if(id==-1)gold else silver)
                dot(9,7,shade);bar(10,8,2,2,shade)
                if(id==-2) {
                    bar(5,2,2,4,mint);bar(8,3,5,2,mint);dot(11,2,silver)
                    bar(7,7,1,3,0xff397c73.toInt())
                }
            }
            -4 -> {
                for(i in 0..4) bar(7-i,1+i,2+i*2,14-i*2,violet)
                bar(6,5,2,6,silver);dot(4,6,silver);bar(9,6,2,5,shade)
                bar(7,2,1,3,gold);bar(8,11,1,2,shade)
            }
            MOSSBOUND_BADGE,0,17 -> {
                haft();bar(3,2,6,2,silver);bar(7,3,4,2,silver)
                bar(10,5,2,3,silver);bar(12,7,2,4,silver);bar(8,4,3,2,gold)
                if(id==17) gem(3,4,violet)
                if(id==MOSSBOUND_BADGE) {
                    bar(2,2,5,2,mint);bar(4,1,2,2,mint);bar(6,3,3,2,mint)
                    bar(9,5,2,2,0xff397c73.toInt());bar(8,6,2,2,mint)
                    bar(11,6,2,2,mint);bar(5,9,2,2,mint)
                    dot(3,2,silver);dot(7,4,silver);dot(9,6,gold)
                }
            }
            1,13,15,16 -> {
                haft(if(id==13) silver else brass)
                if(id==13) for(i in 6..12) dot(i,13-i,silver)
                if(id==16) {
                    bar(7,1,5,5,silver);bar(10,4,5,5,tone);bar(12,4,1,4,gold)
                } else {
                    bar(10,2,4,3,silver);bar(10,4,2,2,silver);dot(13,1,silver)
                    for(i in 0..3) dot(i+6,i+5,gold)
                    if(id==15) {bar(7,2,2,3,mint);bar(7,4,5,2,mint);dot(6,5,gold)}
                }
            }
            2,23 -> {
                for(i in 0..6) {
                    val x=3+(6-i)*2/3
                    bar(x,7-i,2,2,tone);bar(x,7+i,2,2,tone)
                }
                bar(8,1,1,14,silver);bar(2,7,11,1,gold)
                bar(11,6,2,3,mint);dot(13,7,silver)
            }
            3,4,5 -> {
                for(dx in 0..2) {
                    val x=2+dx*4
                    bar(x+1,3,1,11,brass)
                    bar(x,10,3,3,mint)
                    bar(x,3,3,2,if(id==3) gold else if(id==4) violet else silver)
                    dot(x+1,2,silver);dot(x+1,12,shade)
                }
            }
            6 -> {
                bar(3,3,10,7,brass);bar(5,9,6,4,brass);bar(7,13,2,1,gold)
                bar(4,4,8,5,shade);bar(6,8,4,4,shade);gem(6,5,mint)
            }
            7 -> {
                bar(5,2,6,10,mint);bar(3,4,10,9,mint);bar(5,6,6,6,shade)
                bar(3,4,8,1,silver);bar(2,12,12,2,0xff50817f.toInt());dot(10,3,gold)
            }
            8,22 -> {
                bar(4,3,8,10,tone);bar(2,4,12,4,tone);bar(6,2,4,3,shade)
                bar(4,6,8,1,silver);bar(4,10,8,2,shade);bar(7,10,2,2,gold)
                if(id==22) {bar(2,4,3,2,mint);bar(11,4,3,2,mint)}
            }
            9,10 -> {
                for(x in 2..8 step 6) {
                    bar(x,3,4,10,tone);bar(x,4,4,2,gold);bar(x,9,4,1,shade)
                    if(id==10) {bar(x+3,10,3,3,brass);bar(x,13,6,1,gold)}
                }
            }
            11,24 -> {
                for(i in 0..4) {dot(3+i,2+i,gold);dot(12-i,2+i,gold)}
                bar(4,7,8,6,brass);bar(5,6,6,8,brass);gem(6,7,tone)
                if(id==24) {bar(3,9,10,1,silver);bar(7,5,1,10,gold)}
            }
            12 -> {
                bar(2,5,12,4,brass);bar(2,5,12,1,gold)
                for(x in 3..11 step 8) bar(x,9,2,5,0xffa36654.toInt())
                bar(5,3,5,2,silver);bar(4,10,8,1,shade)
            }
            14 -> {
                for(x in 1..6 step 5) {
                    for(j in 0..6) bar(x+j,11-j,2,3,if(j>1) silver else brass)
                    bar(x+1,10,5,1,mint);dot(x+7,4,silver)
                }
            }
            18,19 -> { gem(2,6,tone);gem(6,2,if(id==18)mint else gold);gem(10,7,tone) }
            20 -> {
                bar(2,5,12,3,silver);bar(5,8,6,5,tone);bar(3,12,10,2,brass)
                bar(6,3,4,2,gold);bar(8,1,2,3,brass)
            }
            21 -> {
                for(j in 0..4) {
                    bar(j+1,j+2,2,8-j,mint);bar(13-j,j+2,2,8-j,mint)
                    dot(j+1,j+2,silver);dot(14-j,j+2,silver)
                }
                gem(6,7,gold)
            }
            25 -> {
                haft(gold);bar(8,1,6,6,brass);bar(9,2,4,4,shade)
                bar(4,11,2,3,gold);dot(11,3,mint)
            }
            26 -> {
                haft();bar(9,2,4,4,silver)
                for(i in 0..9) dot(4+i,1+i,gold)
                bar(3,1,3,4,mint);bar(11,9,4,3,mint)
                bar(4,5,2,6,shade);bar(5,10,7,1,shade)
                bar(12,1,2,2,silver)
            }
            27 -> {
                for(i in 0..6) bar(i+2,12-i,2,2,brass)
                bar(4,3,10,3,mint);bar(6,2,6,2,silver)
                bar(12,4,3,5,silver);bar(11,8,3,3,silver)
                bar(9,11,3,1,silver);bar(5,6,3,2,gold)
            }
            28 -> {
                bar(7,1,2,14,shade);bar(5,3,6,5,brass)
                bar(4,6,8,3,gold);bar(3,8,10,1,silver)
                bar(6,3,1,4,silver);bar(7,1,2,2,mint)
                bar(7,9,2,2,mint);bar(7,13,2,2,brass)
            }
        }
        return Bitmap.createBitmap(px,16,16,Bitmap.Config.ARGB_8888)
    }
}
