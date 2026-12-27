// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import com.shamelessabyss.vesperwake.core.WorldSlot
import java.security.SecureRandom

internal fun planNightfall(activity:Activity,slot:WorldSlot,replace:(AlertDialog)->Unit,
    owns:(DialogInterface)->Boolean,create:(ExpeditionPlan)->Unit,fixtures:()->Unit) =
    WorldForge(activity,slot,owns,create,fixtures).open(replace)

/** A full-screen game surface, retaining the expedition library's modal
 * owner. No slot is touched before Create or the explicit oath confirmation. */
private class WorldForge(activity:Activity,private val slot:WorldSlot,
    private val owns:(DialogInterface)->Boolean,private val create:(ExpeditionPlan)->Unit,
    private val fixtures:()->Unit):ForgeControls(activity) {
    private enum class Page { WORLD, STYLE, SIZE, HERO, RULES, AFFLICTION, ADVANCED, ARCHIVE, BIND }
    private var page=Page.WORLD
    private val wardrobe=HeroWardrobe(host)
    private val random=SecureRandom()
    private val draft=ForgeChoice(random.nextLong(),wardrobe.chosen)
    private val reader=ForgeReader()
    private val store=host.getSharedPreferences("vesper_forge_v1",0)
    private val vista=ForgeVista(host)
    private val seals=AfflictionArt()
    private val omenSlot=column()
    private var forecastSeed:Long?=null
    private var forecast=0
    private var omenLabel=""
    private val pinKey="landscape_pin_v1"
    private val comparison=ForgeComparison(host,store.all[pinKey] as? String,
        { store.edit().putString(pinKey,it).apply() },::capturePin,::restorePin)
    private var requestedPoint:VistaPoint?=null
    private val frame=FrameLayout(host)
    private val shell=column()
    private val columns=row()
    private val pageBody=column()
    private val scroll=ScrollView(host).apply {
        isFillViewport=true
        addView(pageBody)
    }
    private val aside=column()
    private val detailScroll=ScrollView(host)
    private val inline=column()
    private val style=words(draft.title,14,mint,true)
    private val previewHeader=words("",15,gold,true)
    private val scaleLabel=words("",13,FieldworkSkin.body)
    private val name=edit("World name, optional",slot.displayName,32)
    private val seed=edit("World seed, signed 64-bit integer",draft.rolled.toString(),24,true)
    private val codeField=edit("World code","Paste a VWF1 or VWF2 code",100)
    private val footer=row()
    private var split=false
    private var closed=false
    private var revision=0L
    private var section=""
    private var quiet=false
    private var pending:ExpeditionPlan?=null

    private val modal=object:AlertDialog(host,android.R.style.Theme_Material_NoActionBar) {
        override fun onCreate(savedInstanceState:Bundle?) {
            super.onCreate(savedInstanceState)
            setContentView(frame)
            window?.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        }
        @Suppress("DEPRECATION")
        override fun onBackPressed() {
            if(page==Page.WORLD)super.onBackPressed() else navigate(Page.WORLD)
        }
    }
    private fun live()=!closed && owns(modal)

    @Suppress("DEPRECATION") // ADJUST_RESIZE remains the compatible IME path on API 26–29.
    fun open(replace:(AlertDialog)->Unit) {
        frame.addView(ForgeFirmament(host,motion),FrameLayout.LayoutParams(match,match))
        frame.addView(shell,FrameLayout.LayoutParams(match,match))
        shell.setPadding(dp(11),dp(4),dp(11),dp(5))
        val mast=row().apply {
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(3),dp(3),dp(3),dp(6))
            addView(ImageView(host).apply { setImageDrawable(MenuSeal(0)) },dp(33),dp(33))
            part(column().apply {
                full(words("World Forge",21,gold,true))
                full(words("Start "+slot.displayName,13,ivory))
            },1.15f,6)
            style.gravity=Gravity.END
            style.accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
            part(style,1f,4)
        }
        shell.full(mast)
        shell.addView(columns,LinearLayout.LayoutParams(match,0,1f))
        columns.addView(scroll,LinearLayout.LayoutParams(0,match,1f))
        columns.addView(detailScroll,LinearLayout.LayoutParams(0,match,1f).apply { marginStart=dp(12) })
        detailScroll.visibility=View.GONE
        shell.full(footer,5)
        aside.setPadding(dp(4),dp(4),dp(4),dp(4))
        aside.background=ForgeFrame(density)
        aside.full(row().apply {
            setPadding(dp(8),dp(6),dp(8),dp(4))
            part(previewHeader)
        })
        aside.full(vista)
        scaleLabel.setPadding(dp(8),dp(3),dp(8),dp(6))
        aside.full(scaleLabel)
        aside.full(comparison.view)
        inline.full(aside)
        columns.addOnLayoutChangeListener { _,l,_,r,_,_,_,_,_ ->
            val wide=r-l>=dp(660)
            if(wide!=split) {
                split=wide
                (aside.parent as? ViewGroup)?.removeView(aside)
                if(wide)detailScroll.addView(aside) else inline.full(aside)
                arrange()
            }
        }
        frame.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v:View)=Unit
            override fun onViewDetachedFromWindow(v:View) {
                closed=true
                revision++
                frame.removeCallbacks(sample)
                reader.close()
            }
        })
        name.imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_NEXT or
            android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        seed.addTextChangedListener(object:TextWatcher {
            override fun afterTextChanged(s:Editable?) { if(!quiet)refresh() }
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int)=Unit
        })
        navigate(Page.WORLD)
        modal.window?.let { window ->
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
            if(Build.VERSION.SDK_INT>=30) {
                // The title and in-world hosts can both be immersive. The
                // dialog owns one edge-to-edge window and reserves its own
                // action area even while the navigation bar is transient.
                window.setDecorFitsSystemWindows(false)
                val lp=window.attributes
                lp.setFitInsetsTypes(0)
                window.attributes=lp
                frame.setOnApplyWindowInsetsListener { _,insets ->
                    applyForgeSafeArea(shell, insets, dp(11), dp(4), dp(5))
                    insets
                }
            }
        }
        replace(modal)
        if(!live())return
        modal.window?.let {
            it.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            it.setLayout(match,match)
            frame.requestApplyInsets()
        }
        // The common modal owner has now run its default field decoration.
        for(box in listOf(name,seed)){
            box.background=ForgeFrame(density)
            box.setPadding(dp(11),dp(4),dp(10),dp(4))
        }
        refresh()
    }

    private fun arrange() {
        val show=!draft.classic && page!=Page.BIND
        detailScroll.visibility=if(show && split)View.VISIBLE else View.GONE
        inline.visibility=if(show && !split)View.VISIBLE else View.GONE
    }

    private val sample=Runnable {
        if(!live() || draft.classic)return@Runnable
        val value=draft.seed(seed.text.toString()) ?: return@Runnable
        val wanted=revision
        val point=requestedPoint
        reader.request(value,draft.size,draft.values.copyOf()){ result ->
            if(live() && wanted==revision) {
                if(result!=null && result.seed==value) {
                    vista.show(result,motion,point)
                    comparison.update(ForgeSurvey.from(previewHeader.text.toString(),result))
                } else vista.unavailable()
            }
        }
    }
    private fun refresh(point:VistaPoint?=null) {
        requestedPoint=point
        val title = draft.title
        revision += 1
        frame.removeCallbacks(sample)
        if(style.text!=title)style.text=title
        previewHeader.text=title.substringBefore(" · ")+"   /   "+ForgeChoice.scales[draft.size]
        refreshOmen()
        arrange()
        comparison.update(null)
        if(draft.classic)return
        if(draft.seed(seed.text.toString())==null)vista.unavailable()
        else {
            vista.loading()
            // ForgeReader coalesces edits and bounds native work.
            frame.post(sample)
        }
    }
    private fun hideKeyboard() {
        frame.findFocus()?.clearFocus()
        host.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(frame.windowToken,0)
    }
    private fun navigate(next:Page) {
        if(closed)return
        if(frame.isAttachedToWindow)hideKeyboard()
        page=next
        if(next!=Page.BIND)pending=null
        (inline.parent as? ViewGroup)?.removeView(inline)
        (name.parent as? ViewGroup)?.removeView(name)
        (seed.parent as? ViewGroup)?.removeView(seed)
        (codeField.parent as? ViewGroup)?.removeView(codeField)
        pageBody.removeAllViews()
        footer.removeAllViews()
        val home=page==Page.WORLD
        val bind=page==Page.BIND
        when(next) {
            Page.WORLD->world()
            Page.STYLE->styles()
            Page.SIZE->sizes()
            Page.RULES->rules()
            Page.AFFLICTION->afflictions()
            Page.HERO->heroes()
            Page.ADVANCED->advanced()
            Page.ARCHIVE->archive()
            Page.BIND->confirm(checkNotNull(pending))
        }
        footer.part(action(if(home || bind)"Cancel" else "Back"){
            if(home)modal.dismiss() else navigate(Page.WORLD)
        },.8f)
        footer.part(action(if(bind)"Bind one life" else "Create World",true){
            if(live())commit()
        },1.6f,8)
        arrange()
        scroll.scrollTo(0,0)
        if(motion && frame.isAttachedToWindow){
            pageBody.animate().cancel()
            pageBody.alpha=.58f
            pageBody.animate().alpha(1f).setDuration(145L).start()
        }
    }
    private fun message(text:String)=Toast.makeText(host,text,Toast.LENGTH_SHORT).show()

    private fun invalid(box:EditText,reason:String) {
        if(page!=Page.WORLD)navigate(Page.WORLD)
        box.error=reason
        box.requestFocus()
    }
    private fun commit() {
        if(page==Page.ARCHIVE && codeField.text.isNotBlank()) {
            codeField.error="Load the code or clear it before creating"
            codeField.requestFocus()
            return
        }
        val plan=pending ?: draft.plan(name.text.toString(),seed.text.toString())
        if(plan==null) {
            if(draft.seed(seed.text.toString())==null)invalid(seed,"Enter a signed 64-bit whole number")
            else invalid(name,"Use a name without control characters or vertical bars")
            return
        }
        if(plan.selection?.hero?.let { !wardrobe.eligible(it) }==true) {
            draft.hero=null
            navigate(Page.HERO)
            message("That Hero is no longer available. Choose another traveler.")
            return
        }
        if(plan.oath!=null && pending==null) {
            pending=plan
            navigate(Page.BIND)
        } else create(plan)
    }

    private fun confirm(plan:ExpeditionPlan) {
        val hero=checkNotNull(plan.oath)
        pageBody.full(heading("Permanent Death for "+hero.name+"?"))
        pageBody.full(card(hero.name,plan.name.ifEmpty { slot.displayName }+" · "+draft.title+" · "+omenLabel,portrait(hero)),9)
        pageBody.full(card("One life","This Hero belongs to this world alone. Other worlds using this look return to the Surveyor. At zero Life this Hero retires forever, even on Easy. The world, gear and recovery pack remain."),9)
    }

    private fun world() {
        val modern=!draft.classic
        if(BuildConfig.RIVER_REPORT)pageBody.full(action("QA route fixtures"){ if(live())fixtures() })
        pageBody.full(words("World name",14,gold,true))
        pageBody.full(name,3)
        pageBody.full(words("Seed",14,gold,true),6)
        pageBody.full(row().apply {
            part(seed)
            fun key(label:String,roll:Boolean,tap:()->Unit) {
                addView(ImageButton(host).apply {
                    contentDescription=label
                    tooltipText=label
                    setImageDrawable(ForgeSeedMark(roll))
                    scaleType=ImageView.ScaleType.FIT_CENTER
                    background=ForgeFrame(density)
                    setPadding(dp(10),dp(10),dp(10),dp(10))
                    setOnClickListener { tap() }
                },LinearLayout.LayoutParams(dp(48),dp(48)).apply { marginStart=dp(5) })
            }
            key("Random seed",true) {
                seed.setText(random.nextLong().toString())
                seed.setSelection(seed.length())
            }
            key("Copy seed",false) {
                val value=draft.seed(seed.text.toString())
                if(value==null)invalid(seed,"Enter a signed 64-bit whole number")
                else copy("World seed",value.toString())
            }
        },3)
        pageBody.full(row().apply {
            part(action("Advanced settings"){ navigate(Page.ADVANCED) },1.5f)
            if(modern)part(action("World codes"){navigate(Page.ARCHIVE)},1f,6)
        },6)
        if(modern)pageBody.full(omenSlot,7)
        pageBody.full(inline,9)
        if(modern) {
            val current=draft.style
            val profile=ForgeSpec.presets.getOrNull(current)
            pageBody.full(card("Style · "+(profile?.name ?: "Custom"),
                profile?.detail ?: "A personal mix of terrain, habitats and discoveries.",
                scene(current.coerceAtLeast(0))){navigate(Page.STYLE)},9)
            pageBody.full(card("World size · "+ForgeChoice.scales[draft.size],
                ForgeSpec.sizes[draft.size]+" tiles. "+ForgeChoice.travel[draft.size],
                scene(if(draft.size<3)1 else 4)){navigate(Page.SIZE)},6)
        } else pageBody.full(card("Legacy Classic terrain","Original rules and geography. Return to Advanced settings for modern worlds.",scene(0)),8)
        pageBody.full(card("Hero · "+(draft.hero?.name ?: "Surveyor"),when {
            draft.oath -> "Permanent Death selected"
            draft.hero!=null -> clothing(draft.hero)
            else -> "Standard traveler. Choose a saved Hero here."
        },portrait(draft.hero)){navigate(Page.HERO)},6)
        if(modern) {
            pageBody.full(card("Difficulty · "+ForgeChoice.levels[draft.difficulty],
                ForgeChoice.rules[draft.difficulty]){navigate(Page.RULES)},6)
        }
    }
    private fun styles() {
        pageBody.full(heading("World style"))
        pageBody.full(words("Choose a starting landscape. Fine-tune it in Advanced settings."),4)
        val active=draft.style
        ForgeSpec.presets.forEachIndexed { i,entry ->
            pageBody.full(card(entry.name,entry.detail,scene(i),active==i) {
                entry.values.copyInto(draft.values)
                refresh()
                navigate(Page.WORLD)
            },6)
        }
    }
    private fun sizes() {
        pageBody.full(heading("World size"))
        for((i,label) in ForgeChoice.scales.withIndex()) {
            val scale=ImageView(host).apply {
                setImageDrawable(ForgeScale(i))
                setPadding(dp(2),dp(2),dp(2),dp(2))
            }
            pageBody.full(card(label,ForgeSpec.sizes[i]+" tiles. "+ForgeChoice.travel[i],scale,i==draft.size){
                draft.size=i
                refresh()
                navigate(Page.WORLD)
            },7)
        }
    }
    private fun rules() {
        pageBody.full(heading("Difficulty"))
        for((i,label) in ForgeChoice.levels.withIndex()){
            pageBody.full(card(label,ForgeChoice.rules[i],scene(when(i){0->1;1->0;else->2}),i==draft.difficulty) {
                draft.difficulty=i
                navigate(Page.WORLD)
            },7)
        }
        pageBody.full(words("Permanent Death is a separate oath in Advanced settings. Even an Easy hunt can end a sworn Hero’s journey."),10)
    }
    private fun seal(id:Int)=ImageView(host).apply {
        scaleType=ImageView.ScaleType.FIT_CENTER
        setImageBitmap(seals.image(id))
    }

    private fun refreshOmen() {
        if(draft.classic)return
        val value=draft.seed(seed.text.toString())
        // Only Rust can reveal the native fate. Never substitute a local
        // roll on invalid input or a host where the bridge is unavailable.
        if(forecastSeed!=value) {
            forecastSeed=value
            forecast=if(value==null)0 else NativeAffliction.resolve(value,0).takeIf { it in 1..2 } ?: 0
        }
        val id=draft.affliction
        val label=when(id) {
            0 -> if(forecast==0)"Fatebound · Chosen by the seed"
                else "Fatebound · "+ForgeChoice.afflictions[forecast]
            3 -> "Convergence · Both afflictions"
            else -> ForgeChoice.afflictions[id]
        }
        val omen=if(id==0)forecast else id
        val preview=if(omen==0)"Fatebound" else ForgeChoice.afflictions[omen]
        scaleLabel.text=ForgeSpec.sizes[draft.size]+" tiles · "+preview
        if(label==omenLabel)return
        omenLabel=label
        omenSlot.removeAllViews()
        omenSlot.full(card("World Affliction",label,seal(omen)) { navigate(Page.AFFLICTION) })
    }
    private fun afflictions() {
        pageBody.full(heading("World Affliction"))
        pageBody.full(words("Choose what takes root when the world forms. The Chime comes later."),5)
        val fate=if(forecast==0)"The seed chooses Nullbloom or Gilded Rot."
            else "This seed grows "+ForgeChoice.afflictions[forecast]+"."
        val readings=listOf(
            "Default · "+fate,
            "Follow violet orchids and dark prisms to the Hollow Choir.",
            "Trace amber veins and twisted roots to the Saint of Wax.",
            "Advanced · Both spread in separate lands. Seek the boundary where they meet.")
        for((id,title) in ForgeChoice.afflictions.withIndex()) {
            pageBody.full(card(title,readings[id],seal(id),id==draft.affliction) {
                draft.affliction=id
                // This changes the native affliction only. Preserve the
                // current survey point, pin, terrain settings and Hero.
                refreshOmen()
                navigate(Page.WORLD)
            },7)
        }
    }
    private fun clothing(person:HeroIdentity?):String {
        if(person==null)return "The original Surveyor. No permanent oath."
        fun part(i:Int)=HeroIdentity.choices[i][person.look[i]]
        return part(0)+" · "+part(6)+" "+part(5).lowercase()+" · "+part(7)+" lantern"
    }
    private fun heroes() {
        pageBody.full(heading("Expedition Hero"))
        pageBody.full(words("Appearance travels with your Hero. Gear and progress belong to each world."),5)
        val roster=listOf<HeroIdentity?>(null)+wardrobe.list().filter(wardrobe::eligible)
        for(hero in roster) {
            val note=if(hero!=null && !draft.classic)"\nEligible for Permanent Death" else ""
            pageBody.full(card(hero?.name ?: "Surveyor",clothing(hero)+note,portrait(hero),hero==draft.hero) {
                draft.hero=hero
                navigate(Page.WORLD)
            },7)
        }
        if(roster.size==1)pageBody.full(words("Create a Hero in Heroes before choosing a permanent oath."),9)
    }

    private fun advanced() {
        pageBody.full(heading("Advanced settings"))
        val person=draft.hero
        val title=person?.let { "Permanent Death for "+it.name } ?: "Permanent Death · choose a Hero first"
        pageBody.full(toggle(title,person!=null && !draft.classic,draft.oath) { draft.oath=it },7)
        pageBody.full(toggle("Legacy Classic terrain",true,draft.classic) {
            draft.classic=it
            refresh()
            navigate(Page.WORLD)
        },6)
        if(draft.classic) {
            pageBody.full(words("Turn off Legacy Classic to shape a modern expedition."),7)
            return
        }
        pageBody.full(inline,7)
        pageBody.full(words("Shift each setting up or down by three steps. Zero restores the standard landscape."),9)
        val controls=column()
        val tabs=mutableMapOf<String,Button>()
        fun show(group:String) {
            section=group
            controls.removeAllViews()
            tabs.forEach { (key,button) -> button.isSelected=key==group }
            for(i in ForgeSpec.names.indices)if(ForgeSpec.sections[i]==group)
                controls.full(slider(i,draft.values){ refresh() },6)
            controls.full(action("Reset "+group.lowercase()){
                for(i in draft.values.indices)if(ForgeSpec.sections[i]==group)draft.values[i]=0
                show(group)
                refresh()
            },8)
        }
        for(group in ForgeSpec.sections.distinct())tabs[group]=action(group){ show(group) }
        for(pair in tabs.values.chunked(2))pageBody.full(row().apply {
            for((i,item) in pair.withIndex())part(item,gap=6*i)
        },6)
        pageBody.full(controls)
        show(section.takeIf { it in tabs } ?: tabs.keys.first())
    }

    private fun copy(label:String,text:String) {
        host.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label,text))
        if(Build.VERSION.SDK_INT<33)message(label+" copied")
    }
    private fun exportCode(run:(String)->Unit) {
        val code=draft.share(seed.text.toString())
        if(code==null)invalid(seed,"Enter a signed 64-bit whole number") else run(code)
    }
    private fun capturePin(survey:ForgeSurvey):ForgePin? {
        if(!live())return null
        val code=draft.share(seed.text.toString()) ?: return null
        return ForgePin.capture(code,vista.point,survey)
    }
    private fun restorePin(pin:ForgePin):Boolean {
        if(!live())return false
        if(page==Page.ARCHIVE && codeField.text.isNotBlank()) {
            codeField.error="Load the code or clear it before recalling a pin"
            codeField.requestFocus()
            return false
        }
        return recall(pin.code,pin.point)
    }
    private fun recall(code:String,point:VistaPoint?=null):Boolean {
        val value=draft.recall(code)
        if(value==null) {
            codeField.error="Check the complete VWF1 or VWF2 code"
            codeField.requestFocus()
            return false
        }
        quiet=true
        seed.setText(value)
        quiet=false
        if(point==null)codeField.setText("")
        refresh(point)
        navigate(Page.WORLD)
        detailScroll.scrollTo(0,0)
        return true
    }
    private fun archive() {
        pageBody.full(heading("World codes"))
        pageBody.full(words("Share the seed, size, difficulty, landscape and affliction together. Your name, Hero and saves stay private. Loading a code clears Permanent Death."),4)
        pageBody.full(row().apply {
            part(action("Copy code"){ exportCode { copy("Vesperwake world",it) } })
            part(action("Share"){ exportCode { code ->
                val send=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,code)
                try { host.startActivity(Intent.createChooser(send,"Share world code")) }
                catch(_:android.content.ActivityNotFoundException){ copy("Vesperwake world",code) }
            } },gap=6)
        },7)
        pageBody.full(codeField,8)
        pageBody.full(action("Load world code"){ recall(codeField.text.toString()) },5)
        val entries=ForgeChoice.saved(store.getString("codes","").orEmpty())
        fun save(codes:List<String>) {
            store.edit().putString("codes",codes.joinToString("\n")).apply()
            navigate(Page.ARCHIVE)
        }
        pageBody.full(heading("Favorites   "+entries.size+" / "+ForgeChoice.FAVORITES),12)
        pageBody.full(action("Save this configuration"){
            exportCode { code ->
                when {
                    code in entries -> message("Already saved")
                    entries.size==ForgeChoice.FAVORITES -> message("Remove a favorite to make room")
                    else -> save(listOf(code)+entries)
                }
            }
        },6)
        for(raw in entries) {
            val code=ForgeSpec.parse(raw) ?: continue
            val style=ForgeSpec.presets.firstOrNull { it.values.contentEquals(code.settings) }?.name ?: "Custom"
            pageBody.full(row().apply {
                part(card(style+" · "+ForgeChoice.scales[code.size],
                    ForgeChoice.levels[code.difficulty]+" · "+ForgeChoice.afflictions[code.affliction]+" · "+code.seed){ recall(raw) })
                addView(action("Remove"){save(entries-raw)}.apply {
                    contentDescription="Remove "+style+" "+ForgeChoice.afflictions[code.affliction]+" seed "+code.seed
                },LinearLayout.LayoutParams(wrap,wrap).apply { marginStart=dp(5) })
            },6)
        }
    }
}

/** Keep the artwork full bleed. Recompute from the design padding each time so
 * IME animation and changes of display cannot accumulate extra margins. */
@android.annotation.TargetApi(30)
internal fun applyForgeSafeArea(shell:View, insets:WindowInsets, side:Int, top:Int, bottom:Int) {
    val bars=insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or
        WindowInsets.Type.displayCutout() or WindowInsets.Type.mandatorySystemGestures())
    val input=insets.getInsets(WindowInsets.Type.ime() or WindowInsets.Type.tappableElement())
    shell.setPadding(side+maxOf(bars.left,input.left),top+maxOf(bars.top,input.top),
        side+maxOf(bars.right,input.right),bottom+maxOf(bars.bottom,input.bottom))
}
