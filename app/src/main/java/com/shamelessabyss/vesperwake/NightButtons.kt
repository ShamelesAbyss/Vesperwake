// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.LevelListDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.widget.Button
import com.shamelessabyss.vesperwake.core.Tile

/** Original sixteen-pixel deck art. These are menu drawables, not new touch surfaces. */
internal fun nightButtonPixels(label:String):IntArray? {
    val px=IntArray(256)
    val dark=0xff493050.toInt()
    val dusk=0xff966da0.toInt()
    val brass=0xffdb8253.toInt()
    val gold=0xffffce7b.toInt()
    val cream=0xffffebbf.toInt()
    val mint=0xff83ebcc.toInt()
    val jade=0xff278e99.toInt()
    val ice=0xffcffaff.toInt()
    fun bar(x:Int,y:Int,w:Int,h:Int,color:Int) {
        for(j in y until y+h) for(i in x until x+w) px[j*16+i]=color
    }
    fun spark(x:Int,y:Int,color:Int) {
        bar(x-1,y,3,1,color);bar(x,y-1,1,3,color)
    }
    when(label) {
        "Smart Cursor" -> {
            for(x in intArrayOf(1,10))for(y in intArrayOf(1,10)){
                bar(x,if(y==1)1 else 13,5,2,gold)
                bar(if(x==1)1 else 13,y,2,5,gold)
            }
            bar(5,5,6,6,jade);bar(6,6,4,4,mint)
        }
        "Aim mode" -> {
            bar(7,1,2,14,mint);bar(1,7,14,2,mint)
            for(i in 0..3) {bar(3+i,6-i,2,2,cream);bar(9+i,11-i,2,2,cream)}
            bar(6,6,4,4,gold)
        }
        "Target lock" -> {
            for(i in 0..5){bar(2+i,11-2*i,2,3,gold);bar(12-i,11-2*i,2,3,gold)}
            bar(2,12,12,2,brass);bar(7,8,2,2,mint)
        }
        "Auto select" -> {
            for(i in 0..8)bar(2+i,12-i,2,2,brass)
            bar(6,1,7,2,ice);bar(12,3,2,6,mint);spark(4,5,gold);spark(11,12,cream)
        }
        "Cycle profile" -> {
            for(i in 0..2) {bar(2,3+4*i,12,2,if(i==1)mint else gold);bar(4+i*3,2+4*i,2,4,cream)}
        }
        "Jump" -> {
            for(y in listOf(2,8))for(i in 0..5){
                bar(7-i,y+i,2,2,if(y==2)cream else mint)
                bar(7+i,y+i,2,2,if(y==2)cream else mint)
            }
        }
        "Hunt axe" -> {
            for(i in 0..9)bar(2+i,12-i,2,2,brass)
            bar(5,2,6,2,gold);bar(7,3,6,3,mint)
            bar(9,4,5,4,ice);bar(11,7,3,3,cream);bar(2,12,3,2,gold)
        }
        "Hunt blade" -> {
            for(i in 0..9)bar(3+i,12-i,2,2,if(i<3)brass else mint)
            for(i in 0..6)bar(6+i,8-i,2,2,ice)
            bar(3,8,3,2,gold);bar(6,11,2,2,gold)
        }
        "Ember","Frost","Storm" -> {
            val core=when(label){"Ember"->0xffff7944.toInt();"Frost"->mint;else->0xffd491ff.toInt()}
            for(i in 0..9)bar(2+i,12-i,2,2,if(i%3==0)cream else gold)
            bar(1,10,2,4,core);bar(2,13,4,2,core)
            for(i in 0..5)bar(8+i,2,1,6-i,core)
            bar(12,2,2,7,core);bar(10,3,3,2,cream)
            bar(3,4,2,1,core);bar(10,11,1,2,core)
        }
        "Briar bloom","Stillwater","Fault line","Riptide","Nova" -> {
            // A return arrow surrounds the captured attack's silhouette.
            val color=when(label) {
                "Briar bloom"->mint
                "Stillwater"->ice
                "Fault line"->gold
                "Riptide"->0xff75bcff.toInt()
                else->0xffff815d.toInt()
            }
            bar(3,11,9,2,brass);bar(11,10,3,2,gold);bar(13,6,2,5,cream)
            for(i in 0..3)bar(1+i,11-i,2,2,gold)
            bar(2,12,2,2,gold);bar(3,13,2,2,cream)
            when(label) {
                "Briar bloom"->{
                    bar(6,2,2,7,color);bar(3,4,8,2,color)
                    bar(4,3,6,4,color);spark(7,5,cream)
                }
                "Stillwater"->{
                    for(j in 0..2)bar(2+j*2,3+j*2,7-j,1,color)
                    spark(9,3,cream)
                }
                "Fault line"->{
                    for(i in 0..3)bar(3+i,2+i,2,2,color)
                    for(i in 0..3)bar(6+i,4+i,3,2,color)
                    bar(8,2,3,2,cream)
                }
                "Riptide"->{
                    bar(1,7,10,2,color);bar(4,5,6,2,color)
                    bar(6,3,5,2,color);bar(9,4,3,2,ice);bar(8,6,2,1,jade)
                }
                else->{
                    bar(2,4,10,2,color);bar(6,1,2,8,color)
                    for(i in 0..6){bar(4+i,2+i,1,1,gold);bar(4+i,8-i,1,1,gold)}
                    spark(7,5,cream)
                }
            }
        }
        "Bell pulse" -> {
            bar(7,1,2,2,gold);bar(5,3,6,1,cream);bar(4,4,8,6,brass)
            bar(5,4,5,6,gold);bar(6,4,2,5,cream)
            bar(3,9,10,2,gold);bar(6,12,4,2,ice)
            bar(1,5,1,4,mint);bar(14,5,1,4,mint)
            bar(2,12,2,1,ice);bar(12,12,2,1,ice)
        }
        "Hook" -> {
            for(i in 0..7)bar(4+i,10-i,2,2,ice)
            bar(8,1,5,2,cream);bar(12,2,2,5,ice);bar(10,5,2,3,jade)
            bar(2,10,2,4,brass);bar(3,13,8,2,gold);bar(9,11,3,2,brass);bar(6,10,4,1,gold)
        }
        "Mount" -> {
            bar(2,6,12,6,brass);bar(4,8,8,5,dusk)
            bar(1,3,3,6,gold);bar(12,2,3,7,gold)
            bar(3,6,10,2,cream);bar(6,9,3,6,gold);bar(7,11,1,3,dark)
        }
        "Ward" -> {
            for(i in 0..5)bar(3+i,10-i,5,3,dusk)
            bar(2,8,7,6,0xffce66ef.toInt());bar(3,7,5,8,0xffff8df7.toInt())
            spark(5,11,cream);spark(12,3,ice);spark(4,4,mint)
        }
        "Interact" -> {
            for(i in 0..3)bar(5+2*i,if(i==1)1 else 3,1,9,cream)
            bar(4,8,9,5,gold);bar(2,6,2,5,brass);bar(6,13,5,2,brass)
        }
        "Guard" -> {
            // Tapered reed shield, split down the spine.
            for(i in 0..5) {
                val y=if(i<2) 1 else if(i<4) 2 else 3
                bar(7-i,y,1,14-i-y,gold);bar(8+i,y,1,14-i-y,brass)
                if(i<5) {
                    bar(7-i,y+1,1,12-i-y,jade);bar(8+i,y+1,1,12-i-y,dusk)
                }
            }
            bar(7,3,1,10,mint);bar(4,6,8,1,gold);bar(6,5,4,3,gold)
            bar(7,5,2,3,cream);bar(5,3,1,2,ice)
        }
        "Use" -> {
            // Hand gathering the wick. The palm stays legible over a dark ore face.
            spark(4,3,gold);spark(12,2,cream)
            bar(9,4,2,6,ice);bar(6,2,2,9,mint);bar(11,6,2,5,mint)
            bar(13,8,1,3,jade);bar(4,8,9,4,mint)
            bar(2,6,2,4,ice);bar(3,8,2,3,mint);bar(4,11,2,1,jade)
            bar(6,12,6,2,jade);bar(6,13,6,1,gold)
            bar(8,8,2,3,jade);bar(7,9,4,1,jade);bar(8,9,2,1,ice)
        }
        "Pause" -> {
            for(x in intArrayOf(3,10)) {
                bar(x,2,3,12,gold);bar(x,2,1,11,cream);bar(x,12,3,2,brass)
                bar(x-1,2,5,1,cream);bar(x-1,13,5,1,gold)
            }
            spark(8,8,mint)
        }
        "Survey" -> {
            for(i in 0..2) {
                val y=if(i==1)4 else 2
                bar(1+i*4,y,5,10,if(i==1)brass else gold)
                bar(2+i*4,y+1,3,8,if(i==1)dusk else cream)
            }
            bar(3,7,3,1,jade);bar(5,8,2,1,jade);bar(7,9,2,1,jade)
            bar(9,6,1,3,jade);bar(10,4,3,2,dark);bar(11,3,1,4,dark)
            bar(11,4,1,1,mint);spark(13,2,ice)
        }
        "Pack" -> {
            bar(5,1,6,4,gold);bar(6,2,4,2,dark)
            bar(3,3,10,11,brass);bar(2,5,12,7,brass);bar(1,9,14,4,dusk)
            bar(3,8,10,5,brass);bar(3,4,10,4,gold);bar(4,4,7,1,cream)
            bar(4,7,8,1,dark);bar(5,10,6,3,dark)
            bar(6,6,4,3,jade);bar(7,6,2,2,mint)
            bar(5,10,6,1,gold);bar(4,13,8,1,dusk)
        }
        "Craft" -> {
            for(i in 0..5) bar(3+i,7-i,2,2,brass)
            for(i in 0..4) bar(6+i,1+i,3,2,if(i<3)ice else mint)
            spark(13,3,gold);spark(2,4,cream)
            bar(2,9,12,2,ice);bar(4,11,7,1,jade);bar(6,12,4,2,dusk)
            bar(4,14,8,1,gold);bar(1,8,5,1,mint);bar(10,8,4,1,gold)
        }
        "Journal" -> {
            bar(2,2,11,12,dusk);bar(3,1,10,12,brass);bar(5,2,7,10,dark)
            bar(4,12,10,2,cream);bar(3,14,11,1,brass);bar(4,2,1,9,gold)
            for(y in 3..9 step 3) bar(1,y,3,1,cream)
            bar(6,4,5,1,gold);bar(7,6,3,1,ice);bar(9,9,2,6,mint);bar(10,14,1,1,jade)
        }
        else -> return null
    }
    return px
}

private fun buttonStamp(label:String):Bitmap? {
    val pixels=AureliaActionArt.pixels(label) ?: nightButtonPixels(label) ?: return null
    val n=if(pixels.size==256)16 else AureliaActionArt.SIZE
    return Bitmap.createBitmap(pixels,n,n,Bitmap.Config.ARGB_8888)
}

private fun Button.ink(bitmap:Bitmap)=BitmapDrawable(resources,bitmap).apply {
    setFilterBitmap(false)
}

/** A 48 dp control keeps the parent layout's exact hit area, input listeners and spoken action.
 * Use levels are pick (0), equipped Kit weapon (1..28), bare attack (100) or build (101..104). */
internal fun styleNightButton(button:Button,label:String) {
    val resources=button.resources
    val density=resources.displayMetrics.density
    val use=label=="Use"
    val aux=label in listOf("Smart Cursor","Aim mode","Target lock","Auto select","Cycle profile")
    val round=use || aux || label in listOf("Guard","Jump","Ward","Interact","Hook","Mount")
    val icon=if(use) {
        val sprites=NightPackIcons(resources)
        val sweep=checkNotNull(buttonStamp("Attack"))
        LevelListDrawable().apply {
            addLevel(0,0,button.ink(checkNotNull(buttonStamp("Use"))))
            // The underlay changes neither the equipment nor the movable
            // icon layer used by setAimKnob. Each child owns its callback.
            for(id in listOf(1,2,13,14,15,16,23,26,27,28,100)) {
                val badge=if(id==100) button.ink(checkNotNull(buttonStamp("Sword"))) else {
                    ArsenalFrames.forItem(id)?.let { clip ->
                        val lit=AureliaActionArt.backlit(clip.badge())
                        button.ink(Bitmap.createBitmap(lit,32,32,Bitmap.Config.ARGB_8888))
                    } ?: sprites.badge(id,32)
                }
                val active=LayerDrawable(arrayOf(button.ink(sweep),badge))
                active.paddingMode=LayerDrawable.PADDING_MODE_STACK
                addLevel(id,id,active)
            }
            for(id in 101..104) {
                addLevel(id,id,sprites.badge(nightToolArt(Tile.entries[id-100]),32))
            }
        }
    } else if(label=="Hook"){
        LevelListDrawable().apply {
            val skills=arrayOf("Hook","Hunt axe","Hunt blade","Ember","Frost","Storm","Bell pulse",
                "Briar bloom","Stillwater","Fault line","Riptide","Nova","Ember")
            for(i in skills.indices){
                addLevel(i,i,button.ink(checkNotNull(buttonStamp(skills[i]))))
            }
        }
    } else if(label=="Cycle tool") {
        val sprites=NightPackIcons(resources)
        val exchange=Bitmap.createBitmap(CycleToolArt.pixels(),CycleToolArt.SIZE,CycleToolArt.SIZE,Bitmap.Config.ARGB_8888)
        val badge=LevelListDrawable().apply {
            for(tile in listOf(Tile.AIR,Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN)) {
                addLevel(tile.ordinal,tile.ordinal,sprites.badge(nightToolArt(tile),32))
            }
        }
        LayerDrawable(arrayOf(button.ink(exchange),InsetDrawable(badge,CycleToolArt.BADGE_INSET))).apply {
            paddingMode=LayerDrawable.PADDING_MODE_STACK
        }
    } else {
        button.ink(buttonStamp(label) ?: return)
    }
    val states=arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf(android.R.attr.state_pressed),
        intArrayOf(android.R.attr.state_focused),intArrayOf(android.R.attr.state_selected),
        intArrayOf(android.R.attr.state_activated),intArrayOf())
    val focus=0xffffd699.toInt()
    val idle=0xffffd181.toInt()
    val shell=if(round) GradientDrawable().apply {
        shape=GradientDrawable.OVAL
        setColor(ColorStateList(states,intArrayOf(0x80291f37.toInt(),0xf5534270.toInt(),
            0xe640325b.toInt(),0xed453351.toInt(),0xff16706e.toInt(),
            when(label){
                "Use"->0xf5372958.toInt()
                "Ward"->0xf54c2681.toInt()
                "Mount"->0xed175a4c.toInt()
                "Guard","Jump","Hook","Interact"->0xf0195964.toInt()
                else->0xdb1d142d.toInt()
            })))
        setStroke((density*(if(use)2f else 1.1f)).toInt().coerceAtLeast(1),
            ColorStateList(states,intArrayOf(0x77413454,focus,0xff98ebde.toInt(),focus,focus,idle)))
    } else VesperSurface(button.context,VesperSurface.Kind.DECK)
    val iconInset=when {
        aux -> .235f
        round -> .19f
        label=="Cycle tool" -> .125f
        else -> .17f
    }
    val content=LayerDrawable(arrayOf(InsetDrawable(shell,if(aux).12f else .05f),InsetDrawable(icon,iconInset)))
    content.paddingMode=LayerDrawable.PADDING_MODE_STACK
    button.backgroundTintList=null
    button.background=RippleDrawable(ColorStateList.valueOf(0x6cefe4ff),content,null)
    button.text=null
    button.setPadding(0,0,0,0)
}

internal fun setNightTool(button:Button,mode:Tile) {
    val tile=if(mode==Tile.BEDROCK) Tile.AIR else mode
    button.background.level=tile.ordinal
    button.isActivated=tile!=Tile.AIR
    val name=if(tile==Tile.AIR) "Mine" else "Build with "+tile.name.lowercase()
    button.tooltipText="Cycle tool · $name"
    if(Build.VERSION.SDK_INT>=30) button.stateDescription=name
}

// Move only the icon. The button retains its pointer and hit rectangle.
internal fun setAimKnob(button:Button,x:Float,y:Float){
    val ripple=button.background as? RippleDrawable ?: return
    val layer=ripple.getDrawable(0) as? LayerDrawable ?: return
    val n=maxOf(1f,kotlin.math.hypot(x,y))
    val dx=(button.width*.15f*x/n).toInt()
    val dy=(button.height*.15f*y/n).toInt()
    layer.setLayerInset(1,dx,dy,-dx,-dy)
    layer.setBounds(0,0,0,0)
    layer.setBounds(0,0,button.width,button.height)
    button.invalidate()
}
