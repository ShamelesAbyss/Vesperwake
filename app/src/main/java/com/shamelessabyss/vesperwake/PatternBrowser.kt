// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.*

internal class PatternBrowser(context:Context,page:IntArray,onPick:(Int)->Unit):LinearLayout(context) {
    private fun dp(n:Int)=(n*resources.displayMetrics.density+0.5f).toInt()
    private val gold=Color.rgb(255,214,150)
    private val mint=Color.rgb(144,234,203)
    init {
        orientation=VERTICAL
        setBackgroundColor(Color.rgb(24,19,42))
        setPadding(dp(14),dp(8),dp(14),dp(8))
        val query=EditText(context).apply {
            hint="Find gear, materials or effects"
            contentDescription=hint
            isSingleLine=true
            minHeight=dp(48)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.rgb(197,188,218))
        }
        addView(query,LayoutParams(-1,-2))
        val rail=LinearLayout(context)
        val scroll=HorizontalScrollView(context).apply { addView(rail) }
        addView(scroll,LayoutParams(-1,-2))
        val count=TextView(context).apply {
            setTextColor(mint)
            setPadding(dp(4),dp(6),dp(4),dp(6))
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        addView(count)
        val rows=LinearLayout(context).apply { orientation=VERTICAL }
        val list=ScrollView(context).apply { addView(rows) }
        addView(list,LayoutParams(-1,dp(300),1f))
        var filter=0
        fun update(){
            val matches=kitListings(page,query.text.toString(),filter)
            count.text=if(matches.isEmpty())"No matches. Try All or a shorter search."
                else "${matches.size} patterns · Choose one to open Kit"
            rows.removeAllViews()
            for(row in matches) {
                val accent=if(row.packed)mint else gold
                val card=LinearLayout(context).apply {
                    orientation=VERTICAL
                    gravity=Gravity.CENTER_VERTICAL
                    minimumHeight=dp(60)
                    setPadding(dp(12),dp(9),dp(10),dp(9))
                    background=GradientDrawable().apply {
                        setColor(Color.rgb(47,38,70))
                        cornerRadius=dp(9).toFloat()
                        setStroke(dp(1),if(row.id==page[2])mint else Color.rgb(86,68,108))
                    }
                    isFocusable=true
                    setOnClickListener { onPick(row.id) }
                }
                fun line(label:String,ink:Int,sp:Float) {
                    card.addView(TextView(context).apply {
                        text=label
                        textSize=sp
                        setTextColor(ink)
                        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                }
                val title="${row.id}  ${row.name} · ${row.state}"
                val info="${row.cost}  /  ${row.effect}"
                line(title,accent,16f)
                line(info,Color.WHITE,14f)
                if(row.comparison.isNotEmpty()) line(row.comparison,mint,14f)
                card.contentDescription="$title. $info. ${row.comparison}. Open pattern"
                rows.addView(card,LayoutParams(-1,-2).apply { bottomMargin=dp(8) })
            }
            list.scrollTo(0,0)
            for(i in 0 until rail.childCount) {
                val choice=rail.getChildAt(i) as Button
                choice.isSelected=i==filter
                choice.setTextColor(if(i==filter)mint else Color.WHITE)
            }
        }
        for((id,name) in listOf("All","Packed","Ready","Worn","Weapons","Relics").withIndex()) {
            rail.addView(Button(context).apply {
                text=name
                isAllCaps=false
                minWidth=dp(68)
                FieldworkSkin.craftButton(this)
                setOnClickListener { filter=id;update() }
            })
        }
        query.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {}
            override fun afterTextChanged(s:Editable?)=update()
        })
        update()
    }
}
