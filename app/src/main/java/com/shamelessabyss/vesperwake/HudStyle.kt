// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.widget.*

/** Scope follows the existing layout/profile key, including handedness and display. */
internal data class HudStyle(val slots:Int=8,val size:Int=100,val belt:Int=100,
    val trim:Boolean=false,val tuck:Boolean=false,val noticeMs:Int=2600,val noticeAlpha:Int=100,
    val prompt:Int=1,val promptAlpha:Int=100,val maps:Int=100,val sightline:Boolean=false) {
    companion object {
        val recommended=HudStyle()
        val minimal=HudStyle(5,85,80,true,true,1800,85,1,85,75)
        val expanded=HudStyle(8,100,100,false,false,5000,100,2)
        fun read(p:SharedPreferences,key:String)=HudStyle(
            p.getInt(key+"_slots",8).coerceIn(1,8),p.getInt(key+"_size",100).coerceIn(70,100),
            p.getInt(key+"_belt",100).coerceIn(35,100),p.getBoolean(key+"_trim",false),
            p.getBoolean(key+"_tuck",false),p.getInt(key+"_noticeMs",2600).coerceIn(0,8000),
            p.getInt(key+"_noticeAlpha",100).coerceIn(35,100),p.getInt(key+"_prompt",1).coerceIn(0,2),
            p.getInt(key+"_promptAlpha",100).coerceIn(35,100),p.getInt(key+"_maps",100).coerceIn(35,100),
            p.getBoolean(key+"_sightline",false))
    }
    fun write(p:SharedPreferences,key:String)=p.edit()
        .putInt(key+"_slots",slots).putInt(key+"_size",size).putInt(key+"_belt",belt)
        .putBoolean(key+"_trim",trim).putBoolean(key+"_tuck",tuck)
        .putInt(key+"_noticeMs",noticeMs).putInt(key+"_noticeAlpha",noticeAlpha)
        .putInt(key+"_prompt",prompt).putInt(key+"_promptAlpha",promptAlpha).putInt(key+"_maps",maps)
        .putBoolean(key+"_sightline",sightline).apply()
}

internal fun hudStyleSheet(owner:Activity,deck:NightDeck,p:SharedPreferences,key:String):AlertDialog {
    var pick=HudStyle.read(p,key)
    val list=LinearLayout(owner).apply {orientation=LinearLayout.VERTICAL}
    val gap=(owner.resources.displayMetrics.density*12).toInt()
    fun label(line:String)=TextView(owner).apply {
        text=line;FieldworkSkin.recipeBody(this);setPadding(gap,gap,gap,gap)
        list.addView(this)
    }
    val heading=label("")
    val refresh=ArrayList<()->Unit>()
    fun paint(){
        val mode=when(pick){
            HudStyle.minimal->"Minimal";HudStyle.recommended->"Standard";HudStyle.expanded->"Expanded";else->"Custom"
        }
        heading.text="$mode · "+if(key.contains("_wide_"))"Unfolded layout" else "Compact layout"
        refresh.forEach{it()}
    }
    fun action(title:String,value:()->String={""},change:()->Unit){
        val b=Button(owner).apply{
            isAllCaps=false;FieldworkSkin.craftButton(this)
            setOnClickListener{change();paint()}
        }
        refresh.add { val detail=value();b.text=if(detail.isEmpty())title else "$title  ·  $detail" }
        list.addView(b,LinearLayout.LayoutParams(-1,-2))
    }
    fun next(current:Int,vararg options:Int)=options[(options.indexOf(current)+1)%options.size]
    fun state(on:Boolean)=if(on)"On" else "Off"
    action("Minimal"){pick=HudStyle.minimal}
    action("Standard"){pick=HudStyle.recommended}
    action("Expanded"){pick=HudStyle.expanded}
    label("Adjust one setting to make a custom layout. Use Edit HUD layout to move and resize controls. Holds and swipes keep their full touch area.")
    if(deck.upperBelt) {
        action("Sightline belt",{state(pick.sightline)}){pick=pick.copy(sightline=!pick.sightline)}
        label("Dock up to four slots where there’s room. Swipe for the rest. Edit this layout separately, or switch off to return to your usual controls.")
    }
    action("Slots in view",{pick.slots.toString()}){pick=pick.copy(slots=pick.slots%8+1)}
    action("Item size",{"${pick.size}%"}){pick=pick.copy(size=next(pick.size,100,85,70))}
    action("Hotbar opacity",{"${pick.belt}%"}){pick=pick.copy(belt=next(pick.belt,100,80,60,40))}
    action("Fold empty stacks",{state(pick.trim)}){pick=pick.copy(trim=!pick.trim)}
    action("Hide idle belt",{state(pick.tuck)}){pick=pick.copy(tuck=!pick.tuck)}
    action("Interaction hint",{listOf("Off","Below hand","Above hand")[pick.prompt]}){pick=pick.copy(prompt=(pick.prompt+1)%3)}
    action("Hint opacity",{"${pick.promptAlpha}%"}){pick=pick.copy(promptAlpha=next(pick.promptAlpha,100,85,65,45))}
    action("Map and pack opacity",{"${pick.maps}%"}){pick=pick.copy(maps=next(pick.maps,100,75,50))}
    action("Field notices",{if(pick.noticeMs==0)"Journal only" else "${pick.noticeMs/1000f} s"}){
        pick=pick.copy(noticeMs=next(pick.noticeMs,2600,4000,5000,8000,0,1800))}
    action("Notice opacity",{"${pick.noticeAlpha}%"}){pick=pick.copy(noticeAlpha=next(pick.noticeAlpha,100,85,65,45))}
    label("Tap the hand for its hint. Hold for the action wheel. You can also open Pack and tap Actions. Recent gains are in Journal › Field notes.")
    paint()
    return FieldworkSkin.builder(owner).setView(ScrollView(owner).apply{
        background=VesperSurface(owner,VesperSurface.Kind.FRAME)
        setPadding(gap,gap,gap,gap);addView(list)
    }).setNegativeButton("Cancel",null).setPositiveButton("Apply"){_,_->
        pick.write(p,key);deck.requestLayout()
    }.create()
}
