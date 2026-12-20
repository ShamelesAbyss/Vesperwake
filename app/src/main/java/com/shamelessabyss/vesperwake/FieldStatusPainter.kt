package com.shamelessabyss.vesperwake

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface

internal const val GLASSBACK_WARNING_HUD="Dodge or take cover"

/** Compact, translucent field labels; materials remain on the independent interactive hotbar. */
internal class FieldStatusPainter {
    private val panel=Paint(Paint.ANTI_ALIAS_FLAG)
    private val text=Paint(Paint.ANTI_ALIAS_FLAG)
    private val heading=Typeface.create(Typeface.DEFAULT,Typeface.BOLD)
    private val resolves=Array(4){ "Resolve $it/3" }
    private val places=mapOf(
        "Lanternfen" to arrayOf("LANTERNFEN  ·  CLEAR","LANTERNFEN  ·  RAIN"),
        "Vitrial Steppe" to arrayOf("VITRIAL STEPPE  ·  CLEAR","VITRIAL STEPPE  ·  RAIN")
    )
    fun draw(c:Canvas,width:Int,dp:Float,biome:String,rain:Boolean,resolve:Int,action:String,detail:String?,urgent:Boolean,reservedRightPx:Float=0f) {
        if(width<96 || !dp.isFinite() || dp<=0f) return
        val x=10f*dp; val outer=(width-reservedRightPx.coerceAtLeast(0f)-x).coerceAtLeast(x+96f*dp)
        val inside=x+11f*dp; val right=outer-11f*dp
        if(right<=inside) return
        val room=right-inside
        val title=places.getValue(biome)[if(rain)1 else 0]
        val health=resolves[resolve.coerceIn(0,3)]
        text.textSize=13f*dp; text.typeface=heading
        val twoRows=text.measureText(title)+text.measureText(health)+12*dp>room
        val y=8f*dp; val next=y+(if(twoRows)51f else 35f)*dp
        val edge=next+(if(detail==null)9f else 25f)*dp
        panel.color=0xd019132b.toInt()
        c.drawRoundRect(x,y,outer,edge,11*dp,11*dp,panel)
        panel.color=0xffaa8dca.toInt()
        c.drawRoundRect(x+2*dp,y+9*dp,x+4*dp,edge-10*dp,dp,dp,panel)
        text.color=0xfff5e5ff.toInt()
        fit(c,title,inside,y+17*dp,room)
        text.typeface=Typeface.DEFAULT; text.textSize=12f*dp
        text.color=0xffb9ead5.toInt()
        if(twoRows) fit(c,health,inside,y+34*dp,room) else c.drawText(health,right-text.measureText(health),y+17*dp,text)
        text.color=0xffe9deed.toInt()
        fit(c,action,inside,next,room)
        if(detail!=null) {
            text.color=if(urgent) 0xffffcfaa.toInt() else 0xffaee0de.toInt()
            fit(c,detail,inside,next+16*dp,room)
        }
    }
    private fun fit(c:Canvas,value:String,x:Float,y:Float,room:Float) {
        val n=text.breakText(value,true,room,null)
        if(n==value.length) { c.drawText(value,x,y,text); return }
        val stop=text.breakText(value,true,(room-text.measureText("…")).coerceAtLeast(0f),null)
        if(stop>0) {
            c.drawText(value,0,stop,x,y,text)
            c.drawText("…",x+text.measureText(value,0,stop),y,text)
        }
    }
}
