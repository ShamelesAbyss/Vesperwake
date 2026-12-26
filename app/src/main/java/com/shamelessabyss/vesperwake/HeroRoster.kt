// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Typeface
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

/** Title-only owner. Closing, Back or cancelling never writes an editor draft. */
internal class HeroRoster(private val owner:Activity) {
    private val book=HeroWardrobe(owner)
    private val base=HeroAtlas.base(owner)
    private var current:AlertDialog?=null
    private var picker:AlertDialog?=null
    private fun dp(n:Int)=(n*owner.resources.displayMetrics.density).roundToInt()
    private fun column()=LinearLayout(owner).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(12),dp(4),dp(12),dp(4))
    }
    private fun text(message:String)=TextView(owner).apply {
        text=message
        textSize=15f
        setTextColor(FieldworkSkin.body)
        setPadding(dp(4),dp(6),dp(4),dp(6))
    }
    private fun input(label:String)=EditText(owner).apply {
        hint=label
        contentDescription=label
        setTextColor(FieldworkSkin.title)
        inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions=imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        setHintTextColor(FieldworkSkin.dim)
        setSingleLine(true)
        FieldworkSkin.input(this)
        minHeight=dp(48)
        filters=arrayOf(InputFilter.LengthFilter(32))
    }
    private fun button(label:String,primary:Boolean=false,click:()->Unit)=Button(owner).apply {
        text=label
        isAllCaps=false
        setOnClickListener { click() }
        FieldworkSkin.craftButton(this,primary)
        minHeight=dp(48)
    }
    private fun pair(a:Button,b:Button)=object:LinearLayout(owner) {
        init {
            addView(a,LinearLayout.LayoutParams(0,-2,1f).apply { marginEnd=dp(6) })
            addView(b,LinearLayout.LayoutParams(0,-2,1f))
        }
        override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
            fun width(button:Button)=button.paint.measureText(button.text.toString())+
                button.paddingLeft+button.paddingRight+dp(5)
            val stack=MeasureSpec.getSize(widthMeasureSpec)<2*maxOf(width(a),width(b))+dp(6)
            val next=if(stack)VERTICAL else HORIZONTAL
            if(orientation!=next) {
                orientation=next
                for(i in 0..1) {
                    val lp=getChildAt(i).layoutParams as LinearLayout.LayoutParams
                    lp.weight=if(stack)0f else 1f
                    lp.width=if(stack)-1 else 0
                    lp.marginEnd=if(!stack && i==0)dp(6) else 0
                }
            }
            super.onMeasure(widthMeasureSpec,heightMeasureSpec)
        }
    }
    fun close() {
        picker?.dismiss()
        picker=null
        current?.dismiss()
        current=null
    }
    private fun present(builder:AlertDialog.Builder):AlertDialog {
        close()
        val dialog=builder.create()
        current=dialog
        dialog.setOnDismissListener { if(current===dialog) current=null }
        dialog.show()
        FieldworkSkin.decorateShown(dialog)
        return dialog
    }

    fun show() {
        if(owner.isDestroyed || owner.isFinishing) return
        val chosen=book.chosen?.id?.toString()
        val last=book.last
        val heroes=book.list().sortedByDescending { it.id.toString()==last }
        val root=column()
        val title=book.chosen?.name ?: "Saltglass Surveyor"
        root.addView(text("New expeditions  ·  $title").apply {
            setTextColor(FieldworkSkin.amber)
            setTypeface(typeface,Typeface.BOLD)
        })
        root.addView(text("Select a Hero for new worlds. You can choose Permanent Death in Advanced settings when starting a Continental world. A sworn Hero belongs to one world. Gear and coins stay with each world."))
        root.addView(pair(button("Create Hero",true){edit(null)},button("Use original"){
            book.choose(null)
            close()
        }))
        val search=input("Find a Hero")
        root.addView(search)
        var filtered=heroes
        val list=ListView(owner)
        val rows=object:BaseAdapter() {
            override fun getCount()=filtered.size
            override fun getItem(position:Int)=filtered[position]
            override fun getItemId(position:Int)=getItem(position).id.mostSignificantBits
            override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
                val hero=getItem(position)
                val retired=book.retired(hero.id)
                val bound=book.bound(hero.id)
                val row=convertView as? LinearLayout ?: LinearLayout(owner).apply {
                    gravity=Gravity.CENTER_VERTICAL
                    addView(HeroPreview(owner,base,true).apply {
                        background=VesperSurface(owner,VesperSurface.Kind.PORTRAIT)
                    },LinearLayout.LayoutParams(dp(54),dp(70)))
                    addView(button(""){},LinearLayout.LayoutParams(0,-2,1f))
                    addView(button("Edit"){},LinearLayout.LayoutParams(dp(78),-2))
                }
                (row.getChildAt(0) as HeroPreview).show(hero)
                (row.getChildAt(1) as Button).apply {
                    val id=hero.id.toString()
                    text=buildString {
                        append(hero.name)
                        if(retired) append("\nRetired · remembered")
                        else if(bound) append("\nPermanent Death · bound")
                        else if(id==chosen) append("\nSelected")
                        if(id==last) append("\nLast played")
                    }
                    isEnabled=!retired && !bound
                    contentDescription=if(isEnabled)"Choose "+hero.name+" for new worlds" else text
                    setOnClickListener {
                        book.choose(hero)
                        Toast.makeText(owner,hero.name+" selected for new worlds",Toast.LENGTH_SHORT).show()
                        close()
                    }
                }
                (row.getChildAt(2) as Button).apply {
                    isEnabled=!retired && !bound
                    contentDescription="Edit "+hero.name
                    setOnClickListener { edit(hero) }
                }
                return row
            }
        }
        val empty=text(if(heroes.isEmpty()) "Create your first Hero above." else "No matching Hero")
        root.addView(empty)
        empty.visibility=if(heroes.isEmpty()) View.VISIBLE else View.GONE
        // The controls scroll with the roster on short screens. Only visible
        // rows acquire a preview, regardless of the size of the roster.
        list.addHeaderView(root,null,false)
        list.adapter=rows
        list.itemsCanFocus=true
        search.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {}
            override fun afterTextChanged(s:Editable?) {
                val query=s.toString().trim()
                filtered=heroes.filter { it.name.contains(query,ignoreCase=true) }
                empty.visibility=if(filtered.isEmpty()) View.VISIBLE else View.GONE
                rows.notifyDataSetChanged()
            }
        })
        present(FieldworkSkin.builder(owner)
            .setTitle("Heroes").setView(list).setNegativeButton("Done",null))
    }

    private fun edit(existing:HeroIdentity?) {
        var draft=existing ?: HeroIdentity.newHero()
        val history=ArrayDeque<HeroIdentity>()
        val body=column()
        val preview=HeroPreview(owner,base).apply {
            background=VesperSurface(owner,VesperSurface.Kind.PORTRAIT)
        }
        val name=input("Hero name").apply { setText(draft.name) }
        val pose=button("Preview run") {}
        val undo=button("Undo look") {}
        val controls=HeroIdentity.labels.map { label ->
            button(label) {}.apply { gravity=Gravity.START or Gravity.CENTER_VERTICAL }
        }
        fun refresh(){
            preview.show(draft)
            undo.isEnabled=history.isNotEmpty()
            for((i,b) in controls.withIndex()) {
                b.text=HeroIdentity.labels[i]+"   ·   "+HeroIdentity.choices[i][draft.look[i]]
                HeroPixels.swatch(i,draft.look[i])?.let { pigment ->
                    val dye=android.graphics.drawable.GradientDrawable().apply {
                        setColor(pigment)
                        setStroke(dp(1),FieldworkSkin.amber)
                        cornerRadius=dp(4).toFloat()
                        setBounds(0,0,dp(20),dp(20))
                    }
                    b.compoundDrawablePadding=dp(8)
                    b.setCompoundDrawablesRelative(null,null,dye,null)
                }
            }
        }
        fun remember(next:HeroIdentity) {
            if(next==draft) return
            history.addLast(draft)
            if(history.size>40)history.removeFirst()
            draft=next
            refresh()
        }
        for((index,feature) in controls.withIndex()) {
            val options=HeroIdentity.choices[index]
            fun select(chosen:Int)=remember(draft.copy(look=draft.look.mapIndexed { i,n ->
                if(i==index) chosen else n
            }))
            feature.setOnClickListener { select((draft.look[index]+1)%options.size) }
            feature.setOnLongClickListener {
                picker?.dismiss()
                picker=FieldworkSkin.builder(owner)
                    .setTitle(HeroIdentity.labels[index])
                    .setSingleChoiceItems(options.toTypedArray(),draft.look[index]) { d,chosen ->
                        if(picker===d && current?.isShowing==true) select(chosen)
                        d.dismiss()
                    }.setNegativeButton("Cancel",null).show().also { dlg ->
                        FieldworkSkin.decorateShown(dlg,styleList=true)
                        dlg.setOnDismissListener { if(picker===dlg) picker=null }
                    }
                true
            }
        }
        pose.setOnClickListener {
            preview.running=!preview.running
            pose.text=if(preview.running)"Preview idle" else "Preview run"
        }
        undo.setOnClickListener {
            if(history.isNotEmpty()){
                draft=history.removeLast()
                refresh()
            }
        }
        val random=button("Randomize") {
            remember(draft.copy(look=HeroIdentity.choices.map { it.indices.random() }))
        }
        body.addView(name)
        body.addView(pair(random,undo))
        body.addView(text("Choose a look, then tap a feature to cycle or hold to choose."))
        body.addView(android.widget.HorizontalScrollView(owner).apply {
            addView(LinearLayout(owner).apply {
                for(style in NightLook.styles) addView(button(style.name) {
                    remember(style.applyTo(draft))
                }.apply { contentDescription="Try the ${style.name} look" })
            })
        })
        controls.forEach { body.addView(it) }
        if(existing!=null) body.addView(text("Edits appear in all worlds using this Hero on the next visit."))
        val root=LinearLayout(owner).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(8),dp(4),dp(8),dp(4))
        }
        val portrait=LinearLayout(owner).apply {
            orientation=LinearLayout.VERTICAL
            addView(preview,LinearLayout.LayoutParams(-1,dp(166)))
            addView(pose)
        }
        val scroll=ScrollView(owner).apply { addView(body) }
        root.addView(portrait)
        root.addView(scroll)
        root.addOnLayoutChangeListener { _,l,t,r,b,_,_,_,_ ->
            val wide=(r-l)>dp(460) || ((b-t)<dp(330) && (r-l)>dp(320))
            val next=if(wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            val height=minOf(dp(152),((b-t)*.31f).roundToInt())
            if(root.orientation!=next || scroll.layoutParams.height==ViewGroup.LayoutParams.WRAP_CONTENT ||
                (!wide && preview.layoutParams.height!=height)) {
                root.orientation=next
                portrait.layoutParams=if(wide) LinearLayout.LayoutParams(dp(146),-1)
                    else LinearLayout.LayoutParams(-1,-2)
                preview.layoutParams=if(wide) LinearLayout.LayoutParams(-1,0,1f)
                    else LinearLayout.LayoutParams(-1,height)
                scroll.layoutParams=if(wide) LinearLayout.LayoutParams(0,-1,1f)
                    else LinearLayout.LayoutParams(-1,0,1f)
            }
        }
        refresh()
        val dlg=present(FieldworkSkin.builder(owner)
            .setTitle(if(existing==null)"Create Hero" else "Edit Hero")
            .setView(root).setNegativeButton("Cancel",null)
            .setPositiveButton("Save Hero",null))
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { show() }
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value=name.text.toString().trim()
            if(!HeroIdentity.validName(value)){
                name.error="Enter a name without line breaks or the | symbol"
                name.requestFocus()
                return@setOnClickListener
            }
            book.choose(draft.copy(name=value))
            show()
        }
    }
}
