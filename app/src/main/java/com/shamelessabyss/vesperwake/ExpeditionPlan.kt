package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.DialogInterface
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.*
import com.shamelessabyss.vesperwake.core.*

internal fun SlotOpening.terrainLabel():String=when(world?.savedTerrainProfile) {
    5 -> world?.savedForge?.let { settings ->
        val style=ForgeSpec.presets.firstOrNull { it.values.contentEquals(settings.toIntArray()) }?.name ?: "Custom"
        " · $style · Nightfall"
    } ?: " · Continental · Nightfall"
    4 -> " · Continental · Overdrive"
    3 -> " · Continental · Watershed"
    2 -> " · Continental · Deep Country"
    1 -> " · Continental"
    0 -> if(BuildConfig.NIGHTFALL) " · Classic" else ""
    else -> ""
}

internal fun SlotOpening.discoveryLabel():String =
    world?.savedDiscoveryCount?.let { " · $it/9 discovered" }.orEmpty()

/** A plan has no side effects until Create. Commit on WorldLane only. */
internal data class ExpeditionPlan(val seed:String,val continentalSize:Int?,val difficulty:Int,
    val oath:HeroIdentity?,val watershed:Boolean,val overdrive:Boolean,val unified:Boolean=false,val name:String="",
    val selection:ExpeditionHero?=null,val forge:IntArray=IntArray(ForgeSpec.COUNT),val affliction:Int=0) {
    fun commit(activity:Activity,slotDirectory:SlotDirectory,slot:WorldSlot,permit:CreationPermit=CreationPermit(),progress:(CreationStep)->Unit={}):WorldCreation {
        val config=forge.copyOf()
        val custom=config.any { it!=0 }
        fun declined()=WorldCreation(WorldCreationStatus.NOT_CREATED,slotDirectory.open(slot))
        if(!permit.available || !ForgeSpec.valid(config) ||
            affliction !in 0..3 || (custom || affliction!=0) && (!unified || continentalSize==null || !(overdrive || watershed)))return declined()
        val wardrobe=HeroWardrobe(activity)
        val eidolithRuntime=EidolithNativeRuntime() // detached encoder, never started
        progress(CreationStep.CHECK)
        if(selection!=null && (selection.hero?.let { !wardrobe.eligible(it) }==true ||
                (oath!=null && selection.hero!=oath))) {
            return WorldCreation(WorldCreationStatus.NOT_CREATED,slotDirectory.open(slot))
        }
        val creation=seed.let { raw ->
            if(continentalSize==null) {
                if(!permit.claim())return declined()
                slotDirectory.createWithReceipt(slot,raw)
            } else {
                // Pure native world creation: no active runtime, surfaces or audio are touched.
                val parsed=WorldSlots.parseSeed(raw)
                val bytes=if(parsed!=null && slot!=WorldSlot.LEGACY && slotDirectory.files(slot).vacant) {
                    val id=java.util.UUID.randomUUID()
                    progress(CreationStep.FORGE)
                    if(!permit.available)return declined()
                    val encoded=when {
                        unified -> eidolithRuntime.forgeBirth(parsed,id,continentalSize,difficulty,oath?.id,config,affliction)
                        watershed || overdrive -> eidolithRuntime.createWatershed(parsed,id,continentalSize,difficulty,
                            oath?.id,overdrive,unified=unified)
                        oath==null -> eidolithRuntime.createContinentalSave(parsed,id.mostSignificantBits,id.leastSignificantBits,continentalSize,difficulty)
                        else -> eidolithRuntime.createOathSave(parsed,id,continentalSize,difficulty,oath.id)
                    }
                    if(encoded==null)return declined()
                    // Last cancel point after the detached operation. Once claimed,
                    // oath reservation and durable publication must complete together.
                    progress(CreationStep.VALIDATE)
                    if(!permit.claim())return declined()
                    encoded.takeIf { oath==null || wardrobe.reserve(slot,oath,id,selection) }
                } else null
                if(bytes!=null) {
                    val expected=when {
                        unified -> 5
                        overdrive -> 4
                        watershed -> 3
                        else -> null
                    }
                    slotDirectory.createContinentalWithReceipt(slot,bytes,expected) { actual ->
                        progress(when(actual) {
                            ContinentalWriteStep.VALIDATE -> return@createContinentalWithReceipt
                            ContinentalWriteStep.PUBLISH -> CreationStep.WRITE
                            ContinentalWriteStep.REOPEN -> CreationStep.REOPEN
                        })
                    }
                }
                else WorldCreation(WorldCreationStatus.NOT_CREATED,slotDirectory.open(slot))
            }
        }
        if(creation.status==WorldCreationStatus.CREATED)progress(CreationStep.BIND)
        wardrobe.assign(creation,name,selection)
        if(oath!=null && slotDirectory.files(slot).vacant) wardrobe.releaseVacant(slot)
        return creation
    }
}

internal fun planExpedition(activity:Activity,slot:WorldSlot,replaceDialog:(AlertDialog)->Unit,
    ownsModal:(DialogInterface)->Boolean,create:(ExpeditionPlan)->Unit) {
    if(BuildConfig.NIGHTFALL) {
        planNightfall(activity,slot,replaceDialog,ownsModal,create) {
            if(BuildConfig.RIVER_REPORT)planFixture(activity,slot,replaceDialog,ownsModal,create)
        }
    } else planFixture(activity,slot,replaceDialog,ownsModal,create)
}

private fun planFixture(activity:Activity,slot:WorldSlot,replaceDialog:(AlertDialog)->Unit,
    ownsModal:(DialogInterface)->Boolean,create:(ExpeditionPlan)->Unit) {
    val edit=EditText(activity).apply {
        hint="World seed"
        contentDescription="World seed, signed 64-bit integer"
        inputType=android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_SIGNED
        filters=arrayOf(android.text.InputFilter.LengthFilter(20))
    }
    val continental=CheckBox(activity).apply {
        text="Continental generator (WorldForge)"
        isChecked=false
    }
    val sizes=Spinner(activity).apply {
        contentDescription="Continental world size"
        adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,
            arrayOf("Tiny","Small","Medium","Large","Vast","Colossal","Titanic"))
        setSelection(2)
        visibility=View.GONE
    }
    val combat=Spinner(activity).apply {
        contentDescription="Initial combat difficulty"
        adapter=ArrayAdapter(activity,android.R.layout.simple_spinner_dropdown_item,
            arrayOf("Easy    /    longer warnings","Medium    /    normal warnings","Hard    /    one less life"))
        setSelection(1)
        visibility=View.GONE
    }
    val candidate=HeroWardrobe(activity).chosen
    val permanent=CheckBox(activity).apply {
        visibility=View.GONE
        isChecked=false
        isEnabled=candidate!=null
        text=if(candidate==null) "Permanent Death • select a Hero on the title screen first"
            else "Permanent Death for "+candidate.name+" • one life, this world only"
    }
    val watershed=CheckBox(activity).apply {
        text="Watershed · new geography (experimental)"
        visibility=View.GONE
    }
    val overdrive=CheckBox(activity).apply {
        setText(R.string.overdrive_fault_country)
        visibility=View.GONE
    }
    val replay=CheckBox(activity).apply {
        text="QA · replay original Overdrive terrain"
        visibility=View.GONE
    }
    watershed.setOnCheckedChangeListener { _,on->if(on) overdrive.isChecked=false }
    overdrive.setOnCheckedChangeListener { _,on->
        if(on) watershed.isChecked=false else replay.isChecked=false
        replay.visibility=if(on && BuildConfig.RIVER_REPORT)View.VISIBLE else View.GONE
    }
    continental.setOnCheckedChangeListener { _, checked ->
        overdrive.visibility=if(checked && BuildConfig.NIGHTFALL) View.VISIBLE else View.GONE
        if(!checked) overdrive.isChecked=false
        watershed.visibility=if(checked) View.VISIBLE else View.GONE
        if(!checked) watershed.isChecked=false
        permanent.visibility=if(checked)View.VISIBLE else View.GONE
        if(!checked) permanent.isChecked=false
        combat.visibility=if(checked)View.VISIBLE else View.GONE
        sizes.visibility=if(checked) View.VISIBLE else View.GONE
    }
    val routes=FieldRoutePreset.entries.associateWith { route ->
        Button(activity).apply {
            text="Choose field route · ${route.title}"
            isAllCaps=false
            minHeight=(48*resources.displayMetrics.density+.5f).toInt()
            setSingleLine(false)
        }
    }
    val hint=TextView(activity).apply {
        visibility=View.GONE
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val expeditions=BuildConfig.RIVER_REPORT
    fun routeButton(label:String)=Button(activity).apply {
        text=label
        isAllCaps=false
        setSingleLine(false)
        FieldworkSkin.craftButton(this,primary=true)
    }
    val grove=routeButton("Moonfir Grove · forest camp")
    val quarry=routeButton("Crystal Chamber · the deep quarry")
    val basin=routeButton("Spring Hollow · a living reservoir")
    val supper=routeButton("Lantern Supper · prune, fish and cook")
    val aurora=routeButton("Auroral Net · catch the first bite")
    val salvage=routeButton("Dreadtide Salvage · raise sunken copper")
    val bells=routeButton("Wind Bells · ride to a sky island")
    val summary=TextView(activity).apply {
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
    }
    val pane=LinearLayout(activity).apply {
        orientation=LinearLayout.VERTICAL
        val pad=(18*resources.displayMetrics.density).toInt()
        setPadding(pad,0,pad,0)
        if(expeditions) addView(grove,LinearLayout.LayoutParams(-1,-2))
        addView(summary,LinearLayout.LayoutParams(-1,-2))
        addView(edit,LinearLayout.LayoutParams(-1,-2))
        addView(continental,LinearLayout.LayoutParams(-1,-2))
        val choices=LinearLayout(activity).apply {
            orientation=LinearLayout.HORIZONTAL
            addView(sizes,LinearLayout.LayoutParams(0,-2,.39f))
            addView(combat,LinearLayout.LayoutParams(0,-2,.61f))
        }
        addView(choices,LinearLayout.LayoutParams(-1,-2))
        addView(watershed,LinearLayout.LayoutParams(-1,-2))
        addView(overdrive,LinearLayout.LayoutParams(-1,-2))
        if(expeditions)addView(replay,LinearLayout.LayoutParams(-1,-2))
        addView(permanent,LinearLayout.LayoutParams(-1,-2))
        if(expeditions) {
            addView(quarry,LinearLayout.LayoutParams(-1,-2))
            addView(basin,LinearLayout.LayoutParams(-1,-2))
            addView(supper,LinearLayout.LayoutParams(-1,-2))
            addView(aurora,LinearLayout.LayoutParams(-1,-2))
            addView(salvage,LinearLayout.LayoutParams(-1,-2))
            addView(bells,LinearLayout.LayoutParams(-1,-2))
        }
        routes.values.forEach { addView(it,LinearLayout.LayoutParams(-1,-2)) }
        addView(hint,LinearLayout.LayoutParams(-1,-2))
    }
    val scroll=ScrollView(activity).apply { addView(pane) }
    val prompt=FieldworkSkin.builder(activity).setTitle("Start ${slot.displayName}")
        .setView(scroll).setPositiveButton("Create",null)
        .setNeutralButton("Random seed",null).setNegativeButton("Cancel",null).create()
    fun describe() {
        val mode=when {
            !continental.isChecked -> "Classic · original terrain"
            overdrive.isChecked -> if(replay.isChecked)"Overdrive · living expedition" else "Continental · Nightfall"
            watershed.isChecked -> "Watershed · experimental"
            else -> "Continental · Deep Country"
        }
        summary.text=mode+(candidate?.let { "  •  Hero · "+it.name } ?: "")
        val preset=FieldRoutePreset.fromSeedField(edit.text.toString()).takeUnless { continental.isChecked }
        hint.text=preset?.hint.orEmpty()
        hint.visibility=if(preset==null) View.GONE else View.VISIBLE
    }
    for(toggle in listOf(continental,watershed,overdrive,replay)) toggle.setOnClickListener { describe() }
    describe()
    replaceDialog(prompt)
    if(!ownsModal(prompt)) return
    // Original benchmark terrain requires an explicit QA fixture or replay opt-in.
    fun unified()=overdrive.isChecked && !replay.isChecked
    fun fill(seed:Long,overdriveRoute:Boolean) {
        if(!ownsModal(prompt)) return
        continental.isChecked=overdriveRoute
        if(overdriveRoute) {
            sizes.setSelection(0)
            combat.setSelection(1)
            permanent.isChecked=false
            overdrive.isChecked=true
        }
        edit.error=null
        edit.setText(seed.toString())
        replay.isChecked=overdriveRoute
        edit.setSelection(edit.length())
        describe()
        scroll.post { scroll.scrollTo(0,0) }
    }
    if(expeditions) {
        grove.setOnClickListener { fill(2047400137L,true) }
        quarry.setOnClickListener { fill(1963716225L,true) }
        basin.setOnClickListener { fill(22001L,true) }
        supper.setOnClickListener { fill(12L,true) }
        aurora.setOnClickListener { fill(122L,true) }
        salvage.setOnClickListener { fill(117L,true) }
        bells.setOnClickListener { fill(142L,true) }
    }
    edit.addTextChangedListener(object:TextWatcher {
        override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int) {}
        override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int) {
            replay.isChecked=false
            describe()
        }
        override fun afterTextChanged(s:Editable?) {}
    })
    routes.forEach { (route,button) -> button.setOnClickListener { fill(route.seed,false) } }
    prompt.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
        if(ownsModal(prompt)) edit.setText(java.security.SecureRandom().nextLong().toString())
    }
    prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        if(ownsModal(prompt)) {
            val seed=edit.text.toString()
            if(WorldSlots.parseSeed(seed)==null) edit.error="Enter a signed 64-bit whole number"
            else if(continental.isChecked && permanent.isChecked && candidate!=null){
                val size=sizes.selectedItemPosition
                val difficulty=combat.selectedItemPosition
                replaceDialog(FieldworkSkin.builder(activity)
                    .setTitle("Permanent Death for "+candidate.name+"?")
                    .setMessage("This Hero will be bound to this world alone. Other worlds using this look will switch to the original Surveyor. At zero Life this Hero retires forever, even on Easy. The world, gear and recovery pack remain for the Surveyor. Other Heroes stay safe.")
                    .setNegativeButton("Cancel"){origin,_->if(ownsModal(origin)) replaceDialog(prompt)}
                    .setPositiveButton("Bind one life"){origin,_->
                        if(ownsModal(origin)) create(ExpeditionPlan(seed,size,difficulty,candidate,watershed.isChecked,overdrive.isChecked,unified()))
                    }.create())
            }else create(ExpeditionPlan(seed,sizes.selectedItemPosition.takeIf { continental.isChecked },combat.selectedItemPosition,null,watershed.isChecked,overdrive.isChecked,unified()))
        }
    }
}
