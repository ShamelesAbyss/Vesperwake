// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.*
import com.shamelessabyss.vesperwake.core.WorldSlot
import com.shamelessabyss.vesperwake.core.WorldSlots

/** One ordinary world. The legacy choice is explicit and never rewrites existing slots. */
internal fun planNightfall(activity:Activity,slot:WorldSlot,replace:(AlertDialog)->Unit,
    owns:(DialogInterface)->Boolean,create:(ExpeditionPlan)->Unit,fixtures:()->Unit) {
    val wardrobe=HeroWardrobe(activity)
    val heroes=listOf<HeroIdentity?>(null)+wardrobe.list().filter(wardrobe::eligible)
    var hero=wardrobe.chosen
    fun dp(value:Int)=(activity.resources.displayMetrics.density*value+.5f).toInt()
    fun label(value:String,heading:Boolean=false)=TextView(activity).apply {
        text=value
        setTextColor(if(heading) FieldworkSkin.amber else FieldworkSkin.body)
        setPadding(dp(4),dp(9),dp(4),dp(3))
        if(heading)typeface=Typeface.create("serif",Typeface.BOLD)
        textSize=if(heading)17f else 14f
    }
    fun entry(title:String,hintText:String,limit:Int)=EditText(activity).apply {
        contentDescription=title
        hint=hintText
        inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions=imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        setSingleLine()
        filters=arrayOf(InputFilter.LengthFilter(limit))
        minHeight=dp(48)
        setHintTextColor(FieldworkSkin.dim)
        setTextColor(FieldworkSkin.title)
    }
    fun options(title:String,values:Array<String>,index:Int)=Spinner(activity).apply {
        contentDescription=title
        minimumHeight=dp(48)
        FieldworkSkin.options(this,values)
        setSelection(index)
    }
    fun toggle(title:String)=CheckBox(activity).apply {
        text=title
        minHeight=dp(48)
        setTextColor(FieldworkSkin.body)
    }
    val name=entry("World name, optional",slot.displayName,32)
    val seed=entry("World seed, signed 64-bit integer","Blank for random",20).apply {
        inputType=InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
    }
    val size=options("World size",arrayOf("Tiny","Small","Medium","Large","Vast","Colossal","Titanic"),2)
    val difficulty=options("Combat difficulty",arrayOf("Easy · longer warnings","Medium · standard","Hard · one less life"),1)
    val heroPicker=options("Expedition Hero",heroes.map { it?.let { person -> "Hero · "+person.name } ?: "Surveyor" }.toTypedArray(),
        heroes.indexOf(hero).coerceAtLeast(0))
    fun oathTitle()=hero?.let { "Permanent Death for "+it.name } ?: "Permanent Death · choose a Hero first"
    val oath=toggle(oathTitle()).apply {
        isEnabled=hero!=null
    }
    val advanced=toggle("Advanced settings")
    val classic=toggle("Legacy Classic terrain")
    heroPicker.onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
        override fun onNothingSelected(parent:AdapterView<*>?)=Unit
        override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long) {
            val selected=heroes.getOrNull(position)
            if(selected!=hero)oath.isChecked=false
            hero=selected
            oath.text=oathTitle()
            oath.isEnabled=hero!=null && !classic.isChecked
        }
    }
    val legacyNote=label("For older journeys. Classic uses its original rules and geography.")
    val settings=LinearLayout(activity).apply {
        orientation=LinearLayout.VERTICAL
        addView(label("World size",true)); addView(size)
        addView(label("Difficulty",true)); addView(difficulty)
        addView(label("Corruption",true))
        addView(label("Choose Nullbloom or Gilded Rot at the Chime during your journey."))
    }
    val extra=LinearLayout(activity).apply {
        orientation=LinearLayout.VERTICAL
        visibility=View.GONE
        addView(oath);addView(classic);addView(legacyNote)
    }
    val title=label("Continental · Nightfall",true).apply {
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        val icon=MenuSeal(1).apply { setBounds(0,0,dp(23),dp(23)) }
        setCompoundDrawablesRelative(icon,null,null,null)
        compoundDrawablePadding=dp(10)
    }
    advanced.setOnCheckedChangeListener { _,on-> extra.visibility=if(on)View.VISIBLE else View.GONE }
    classic.setOnCheckedChangeListener { _,on->
        settings.visibility=if(on)View.GONE else View.VISIBLE
        if(on)oath.isChecked=false
        oath.isEnabled=!on && hero!=null
        title.text=if(on)"Classic · original terrain" else "Continental · Nightfall"
    }
    val qaRoutes=if(BuildConfig.RIVER_REPORT)Button(activity).apply {
        text="QA route fixtures"
        isAllCaps=false
        FieldworkSkin.craftButton(this)
    } else null
    val pane=LinearLayout(activity).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(18),0,dp(18),dp(10))
        addView(title)
        if(qaRoutes!=null)addView(qaRoutes)
        // Keep both editors together at the top, even with the IME open.
        addView(label("World name",true)); addView(name)
        addView(label("Seed",true)); addView(seed)
        addView(label("Expedition Hero",true)); addView(heroPicker)
        addView(settings);addView(advanced);addView(extra)
    }
    val scroll=ScrollView(activity).apply { addView(pane) }
    classic.setOnClickListener { scroll.post { scroll.scrollTo(0,0) } }
    val dialog=FieldworkSkin.builder(activity).setTitle("Start "+slot.displayName)
        .setView(scroll)
        .setPositiveButton("Create World",null).setNegativeButton("Cancel",null)
        .setNeutralButton("Random seed",null).create()
    // Expanding Advanced can bring the footer to the bottom edge. Reserve
    // navigation and cutout space even while the field hides system bars.
    // Otherwise dismissing the IME can put Create World under Recents.
    if(android.os.Build.VERSION.SDK_INT>=30) {
        dialog.window?.let { window ->
            val lp=window.attributes
            lp.setFitInsetsTypes(android.view.WindowInsets.Type.systemBars() or
                android.view.WindowInsets.Type.displayCutout())
            lp.setFitInsetsIgnoringVisibility(true)
            window.attributes=lp
        }
    }
    fun randomize(){seed.setText(java.security.SecureRandom().nextLong().toString())}
    replace(dialog)
    if(!owns(dialog))return
    qaRoutes?.setOnClickListener { if(owns(dialog))fixtures() }
    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { if(owns(dialog))randomize() }
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        if(!owns(dialog))return@setOnClickListener
        val caption=name.text.toString().trim()
        if(caption.isNotEmpty() && !HeroIdentity.validName(caption)) {
            name.error="Use a name without control characters or vertical bars"
            name.requestFocus()
            return@setOnClickListener
        }
        if(seed.text.isBlank()) randomize()
        val value=seed.text.toString()
        if(WorldSlots.parseSeed(value)==null){
            seed.error="Enter a signed 64-bit whole number"
            seed.requestFocus()
            return@setOnClickListener
        }
        val unified=!classic.isChecked
        val selected=heroes.getOrNull(heroPicker.selectedItemPosition)
        if(selected!=hero)return@setOnClickListener
        val bound=selected?.takeIf { unified && oath.isChecked }
        val plan=ExpeditionPlan(value,size.selectedItemPosition.takeIf { unified },difficulty.selectedItemPosition,
            oath=bound,watershed=false,overdrive=unified,unified=unified,name=caption,selection=ExpeditionHero(selected))
        if(bound==null)create(plan) else {
            replace(FieldworkSkin.builder(activity)
                .setTitle("Permanent Death for "+bound.name+"?")
                .setMessage("This Hero belongs to this world alone. Other worlds using this look return to the Surveyor. At zero Life this Hero retires forever, even on Easy. The world, gear and recovery pack remain.")
                .setNegativeButton("Cancel"){origin,_->if(owns(origin))replace(dialog)}
                .setPositiveButton("Bind one life"){origin,_->if(owns(origin))create(plan)}.create())
        }
    }
}
