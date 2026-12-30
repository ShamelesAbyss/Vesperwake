// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile
import kotlin.math.roundToInt

/** The Activity owns this modal's menu gate. A card never spends or equips on inspection.
 * Pattern activation navigates to Kit. Both a single fitting and a loadout
 * require explicit confirmation after a native preview of the complete outfit. */
internal class NightPack(
    private val owner:Activity,
    private val stock:BackpackCatalog.Snapshot,
    private val tool:Tile,
    private val hero:HeroIdentity?,
    gear:Boolean,
    private val road:WaterRoad?,
    private val hasBook:Boolean
) {
    var onActions:(()->Unit)?=null
    var onBuild:(()->Unit)?=null
    enum class Action { PACK, MAP, JOURNAL, CRAFT, EQUIPMENT }
    var fieldArmed=false
    var onFieldWeapon:()->Unit={}
    var onAction:(Action)->Unit={}
    var onFollow:(Long,NightHeading)->Boolean={_,_->false}
    var onHomeBearing:(Long,NightStores.Location)->Boolean={_,_->false}
    var onEquip:(Tile)->Unit={}
    var onRecipe:(BackpackCatalog.Plan)->Unit={}
    var onMake:((BackpackCatalog.Plan,Int)->Unit)?=null
    var onRoad:(Long,Int)->Unit={_,_->}

    private enum class Tab { PACK, GEAR, CRAFT, STORAGE, HUNTS }
    private enum class Leaf(val title:String) {
        JOURNAL("Expedition Journal"),
        HOME("House plan"),MORE("Destinations"),SHELVES("Categories"),SPELLS("Hunt skills"),SHOP("Market"),KILN("Wayfire kiln"),PULSE("Field report"),CODEX("Crafting Codex")
    }
    private var leaf:Leaf?=null
    private var leafScroll=0
    private var skillScroll:Int?=null
    private val shelves=mutableMapOf<Tab,PackShelf>()
    private var shelf:PackShelf
        get()=shelves[tab] ?: PackShelf.ALL
        set(value){shelves[tab]=value}
    private val canVisit get()=road?.expedition==true && !road.duel && page?.dead==false
    private val codex by lazy(LazyThreadSafetyMode.NONE) { CraftingCodex(owner,stock) }
    private val guide by lazy(LazyThreadSafetyMode.NONE) { HuntGuide(road,stock) }
    private var huntPage=0
    private var huntRoute=0
    private val huntIcons=mutableMapOf<String,Bitmap>()
    private var stores:NightStores?=null
    private var tab=if(gear) Tab.GEAR else Tab.PACK
    private val golden=FieldworkSkin.amber
    private val teal=0xff8ce6d9.toInt()
    private val lilac=FieldworkSkin.lilac
    private val white=FieldworkSkin.title
    private val icons=NightPackIcons(owner.resources)
    private val prefs=owner.getSharedPreferences("nightpack_display_v1",Context.MODE_PRIVATE)
    private val pins=prefs.getStringSet("pins",emptySet()).orEmpty().toMutableSet()
    private val links=NightLinks(prefs.getString("links",null))
    private val arrangement=NightArrangement(prefs.getString("pack_order",null))
    private var showLinks=links.any
    private var assigning:String?=null
    private class LocalCard(val key:String,val fromGrid:Boolean,val pattern:KitListing?)
    private var dragging:LocalCard?=null
    private var swapping:String?=null
    private var inspecting=false
    private var comparing=false
    private var returnScroll=0
    private var batch:NightBatch?=null
    private val base by lazy(LazyThreadSafetyMode.NONE) { HeroAtlas.base(owner) }
    private var book:NightEquipment?=null
    private var bookRead=false
    private var outfitKey=""
    private var fitRevision=0
    private var previewFit:(Int,(IntArray)->Unit)->Unit={_,_->}
    private var applyFit:(Int)->Unit={}
    private var loadout=-1
    private var draftMask=0
    private var previewSerial=0
    fun enableLoadouts(key:String,revision:Int,preview:(Int,(IntArray)->Unit)->Unit,equip:(Int)->Unit) {
        outfitKey=key
        fitRevision=revision
        previewFit=preview
        applyFit=equip
    }
    private var choosePattern:(Int)->Unit={}
    private var order=prefs.getInt("sort",0).coerceIn(0,3)
    private var readyOnly=false
    private val pinnedTabs=mutableSetOf<Tab>()
    private var pinnedOnly:Boolean
        get()=tab in pinnedTabs
        set(value) { if(value) pinnedTabs.add(tab) else pinnedTabs.remove(tab) }
    private var query=""
    private var selected=prefs.getString("selected_$tab",null) ?: if(gear) null else material(tool).key
    private var selectedSlot:WornSlot?=null
    private var gearFilter=NightGearFilter.ALL
    private var split=false
    private var columns=4
    private var slotColumns=3
    private var compact=false
    private var menuOnly=false
    private var panelSpace=0
    private var headerFor:Int?=null
    private var stackActions=false
    private var stackPortrait=false
    private var lastSize=0L
    private fun dp(n:Int)=(n*owner.resources.displayMetrics.density).roundToInt()
    private fun line()=LinearLayout(owner).apply { orientation=LinearLayout.HORIZONTAL }
    private fun stack()=LinearLayout(owner).apply { orientation=LinearLayout.VERTICAL }
    private fun LinearLayout.full(child:View)=addView(child,LinearLayout.LayoutParams(-1,-2))
    private fun LinearLayout.share(child:View,weight:Float=1f)=addView(child,
        LinearLayout.LayoutParams(0,-2,weight).apply { marginEnd=dp(3) })
    private fun text(message:String,color:Int=lilac,sp:Float=14f,bold:Boolean=false)=TextView(owner).apply {
        text=message
        setTextColor(color)
        textSize=sp
        if(bold) setTypeface(typeface,Typeface.BOLD)
        setPadding(dp(5),dp(3),dp(5),dp(3))
    }
    private fun button(label:String,accent:Boolean=false,press:()->Unit)=Button(owner).apply {
        text=label
        isAllCaps=false
        textSize=14f
        isSelected=accent
        setSingleLine(false)
        minimumWidth=dp(48)
        minWidth=dp(48)
        minHeight=dp(48)
        setPadding(dp(11),dp(3),dp(11),dp(3))
        FieldworkSkin.craftButton(this,accent,menuTone=true)
        if(!accent)background=VesperSurface(owner,VesperSurface.Kind.KEY)
        setTextColor(if(accent)golden else white)
        setOnClickListener { view ->
            // A click queued before a fold or slot filter must not open a
            // removed card. More deliberately invokes detached tab buttons.
            if(window.isShowing && (view.isAttachedToWindow || nav.any { it===view })) press()
        }
    }
    private fun rail(row:LinearLayout)=HorizontalScrollView(owner).apply {
        isHorizontalScrollBarEnabled=true
        addView(row)
    }
    private val root=stack().apply {
        background=VesperSurface(owner,VesperSurface.Kind.FRAME)
        setPadding(dp(10),dp(16),dp(10),dp(9))
        isFocusableInTouchMode=true
        requestFocus()
    }
    val window:AlertDialog=FieldworkSkin.builder(owner)
        .setView(root).create()
    private val nav=mutableListOf<Button>()
    private val header=line().apply { gravity=Gravity.CENTER_VERTICAL }
    private val journalTab=button("Journal"){ if(leaf!=Leaf.JOURNAL)showExpeditionJournal() }
    private val more=button("More"){ if(leaf==Leaf.MORE)closeLeaf() else openLeaf(Leaf.MORE) }
    private val close=button("Close"){ window.dismiss() }
    private val footer=line()
    private val fieldActions=rail(footer)
    private val shortcuts=line()
    private val content=stack()
    private val journalPrints=ArrayList<ImageView>(2)
    private val body=ScrollView(owner).apply {
        addView(content)
        isFillViewport=true
        addOnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> fitJournalPrint() }
    }
    private val tabs=mutableListOf<Button>()
    private val page=road?.roots
    private val listColumn=stack()
    private val detail=stack()
    // Ephemeral reading position, distinct from every command or fitting.
    private var studyId=0
    private var studyStep=0
    private var studyLeaf=0
    private val cards=stack()
    private val heroColumn=stack()

    init {
        window.setCanceledOnTouchOutside(true)
        window.setOnKeyListener { _,key,event ->
            if(key!=android.view.KeyEvent.KEYCODE_BACK || (leaf==null && !inspecting && loadout<0))
                return@setOnKeyListener false
            if(event.action==android.view.KeyEvent.ACTION_UP && !event.isCanceled) {
                if(leaf!=null)backFromLeaf() else returnToList()
            }
            true
        }
        for((n,item) in Tab.entries.withIndex()) {
            val next=button(listOf("Pack","Gear","Craft","Storage","Hunts")[n]) {
                if(item==tab && leaf!=null)closeLeaf()
                else if(item==Tab.HUNTS) showHuntPage()
                else if(tab!=item) {
                    leaveCard()
                    tab=item
                    selected=prefs.getString("selected_$tab",null)
                    rebuild()
                } else if(inspecting || loadout>=0) returnToList()
            }
            tabs.add(next)
            nav.add(next)
        }
        nav.add(button("Map"){ onAction(Action.MAP) })
        nav.add(journalTab)
        nav.add(button("Links"){ if(leaf!=null)closeLeaf(); assigning=null; showLinks=!showLinks; drawLinks() })
        root.full(header)
        root.full(rail(shortcuts).apply { isFillViewport=true })
        root.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        footer.apply {
            // Never leave a dead or fighting party via a work shortcut.
            if(page!=null && !page.dead && road!=null) {
                if(road.expedition && !road.duel && !road.fighting)addView(button("Actions"){ onActions?.invoke() })
                if(road.expedition && !road.duel && !road.fighting)addView(button("Build"){ onBuild?.invoke() })
                for(index in listOf(1,2,3,6,4,5,0)) {
                    if(index!=6 && index>=page.tabCount) continue
                    val name=if(index==6) "Camp" else RootsPanel.tabs[index]
                    addView(button(name){ onRoad(road.session,index) })
                }
            }
            addView(button("Workshop"){ onAction(Action.CRAFT) })
            addView(button("Field pack"){ onAction(Action.PACK) })
            for (i in 0 until childCount) {
                getChildAt(i).setPadding(dp(10), dp(3), dp(10), dp(3))
            }
        }
        root.full(fieldActions)
    }

    private fun naturalWidth(view:View):Int {
        view.measure(View.MeasureSpec.UNSPECIFIED,View.MeasureSpec.UNSPECIFIED)
        return maxOf(dp(48),view.measuredWidth)
    }

    private fun fitHeader(primary:Int) {
        header.removeAllViews()
        headerFor=primary
        for(button in nav+more+close) button.setPadding(dp(7),dp(3),dp(7),dp(3))
        val widths=nav.map(::naturalWidth)
        val hiddenTools=compact || naturalWidth(footer)>panelSpace
        val layout=NightPackLayout.header(panelSpace,widths,primary,naturalWidth(more),
            naturalWidth(close),hiddenTools)
        menuOnly=layout.direct.isEmpty()
        fun place(choice:Button,width:Int) {
            header.addView(choice,LinearLayout.LayoutParams(if(menuOnly) 0 else width,-2,1f))
        }
        for(i in layout.direct) place(nav[i],widths[i])
        if(layout.more) place(more,naturalWidth(more))
        place(close,naturalWidth(close))
    }

    private fun wrapActions(actions:LinearLayout,available:Int=panelSpace):View {
        val controls=(0 until actions.childCount).map { actions.getChildAt(it) }
        actions.removeAllViews()
        val room=(available-dp(16)).coerceAtLeast(dp(48))
        val widths=controls.map(::naturalWidth)
        return stack().apply {
            for(group in NightPackLayout.rows(room,widths)) full(line().apply {
                val compactRow=room<dp(500) || group.sumOf { maxOf(dp(98),widths[it]) }>room
                gravity=Gravity.CENTER_VERTICAL
                for(i in group) {
                    val width=widths[i].coerceAtMost(room)
                    val params=if(compactRow) LinearLayout.LayoutParams(width,-2,1f)
                        else LinearLayout.LayoutParams(maxOf(dp(98),width),-2)
                    addView(controls[i],params)
                }
            })
        }
    }

    private fun openLeaf(next:Leaf) {
        if(leaf==null)leafScroll=body.scrollY
        hideKeyboard()
        leaf=next
        rebuild()
    }

    private fun closeLeaf() {
        leaf=null
        rebuild()
        val from=tab
        body.post { if(window.isShowing && from==tab && leaf==null)body.scrollTo(0,leafScroll) }
    }

    private fun heading(caption:String)=text(caption,golden,17f,true).apply {
        FieldworkSkin.heading(this)
        setPadding(dp(8),dp(5),dp(5),dp(5))
    }

    private fun badgeButton(caption:String,badge:Int,active:Boolean=false,press:()->Unit)=
        button(caption,active,press).apply {
            gravity=Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(12),dp(6),dp(10),dp(6))
            setCompoundDrawablesRelative(icons.badge(badge,dp(26)),null,null,null)
            compoundDrawablePadding=dp(8)
        }

    /** In-panel pages inherit the same scroll, focus and current publication.
     * Opening one cancels an outstanding review, without spending anything. */
    private var kiln:WayfireKiln?=null
    var onFire:(WayfireKiln,WayfireKiln.Offer)->Unit={_,_->}
    fun showKiln(snapshot:WayfireKiln) {
        if(!window.isShowing || !canVisit)return
        kiln=snapshot
        if(leaf==Leaf.KILN || leaf==Leaf.CODEX)rebuild()
    }

    var onLeaveMoss:(FieldFamily)->Unit={}
    var onQuietVisit:(QuietVisit)->Unit={}
    var onFieldReport:(()->Unit)?=null
    private var fieldReading:FieldReading?=null
    private var waitingForReport=false
    private var reportFromJournal:Int?=null
    private fun reportButton(fromJournal:Boolean=false):Button?=onFieldReport?.let { request ->
        button("Field report") {
            if(fromJournal && (leaf!=Leaf.JOURNAL || !canVisit))return@button
            reportFromJournal=if(fromJournal)body.scrollY else null
            waitingForReport=true
            fieldReading=null
            openLeaf(Leaf.PULSE)
            request()
        }
    }
    private fun backFromLeaf() {
        val scroll=reportFromJournal
        if(leaf!=Leaf.PULSE || scroll==null) { closeLeaf(); return }
        reportFromJournal=null
        fieldReading=null
        waitingForReport=false
        val seen=journalPage
        openLeaf(Leaf.JOURNAL)
        body.post { if(window.isShowing && leaf==Leaf.JOURNAL && journalPage==seen)body.scrollTo(0,scroll) }
    }
    private var displayStats=""
    private var displayHistory=""
    fun showFieldReport(snapshot:FieldReading?,display:Pair<String,String>,memory:String) {
        if(!window.isShowing || leaf!=Leaf.PULSE)return
        fieldReading=snapshot
        displayStats=display.first
        displayHistory=display.second+memory
        waitingForReport=false
        rebuild()
    }

    private fun drawReport() {
        val observation=fieldReading
        if(observation==null){
            content.full(text(if(waitingForReport)"Reading the trail…" else "Take a step and open the report again."))
            return
        }
        fun entry(label:String,body:String) {
            content.full(stack().apply {
                setPadding(dp(8),dp(5),dp(8),dp(9))
                background=VesperSurface(owner,VesperSurface.Kind.PAGE)
                full(heading(label))
                full(text(body,white,15f))
            })
        }
        fun surroundings() {
            content.full(FieldBestiary(owner,observation,road))
            entry("Wildlife nearby",observation.wildlife)
            entry("Sky and shelter",observation.weather)
            observation.flight?.let { flight ->
                content.full(stack().apply {
                    setPadding(dp(10),dp(5),dp(10),dp(10))
                    background=VesperSurface(owner,VesperSurface.Kind.PAGE)
                    full(heading(flight.heading))
                    addView(FlightTrail(owner,flight),LinearLayout.LayoutParams(-1,dp(42)))
                    full(text(flight.detail,white,15f))
                })
            }
            observation.pasture?.let { entry("Ground in growth",it) }
            observation.forage?.let { animal ->
                entry(animal.title,animal.trail+"\n"+animal.trace)
            }
            entry("HYPERION  ·  Terrain",observation.terrain)
        }
        if(reportFromJournal==null)surroundings()
        observation.planting?.let { entry(it.heading,it.message) }
        // A repeated tap in the same place must never confirm a permanent
        // choice. The second button is below the first one, which now cancels.
        fun offer(label:Int,cancel:Int,accept:Int,permanent:Boolean,commit:()->Unit) {
            fun live()=leaf==Leaf.PULSE && fieldReading===observation && canVisit
            val confirm=button(owner.getString(accept),true) {
                if(live())commit()
            }.apply { visibility=View.GONE }
            val prompt=button(owner.getString(label),true){}
            prompt.setOnClickListener { view ->
                if(window.isShowing && view.isAttachedToWindow && live()) {
                    if(!permanent)commit()
                    else {
                        val reveal=confirm.visibility!=View.VISIBLE
                        confirm.visibility=if(reveal)View.VISIBLE else View.GONE
                        prompt.setText(if(reveal)cancel else label)
                        prompt.announceForAccessibility(if(reveal)confirm.text else prompt.text)
                    }
                }
            }
            content.full(prompt)
            if(permanent)content.full(confirm)
        }
        observation.family?.let { quote ->
            entry(quote.heading,quote.message)
            if(canVisit && quote.ready)offer(R.string.nest_offer,R.string.nest_cancel,
                R.string.nest_confirm,true){ onLeaveMoss(quote) }
        }
        observation.visit?.let { visit ->
            content.full(stack().apply {
                setPadding(dp(10),dp(5),dp(10),dp(10))
                background=VesperSurface(owner,VesperSurface.Kind.PAGE)
                full(heading(visit.heading))
                addView(TrustBranch(owner,visit.visits),LinearLayout.LayoutParams(-1,dp(34)))
                full(text(visit.detail,white,15f))
                if(!visit.first)full(text("Map  →  Guide  →  Nest",teal,14f))
            })
            if(canVisit && visit.ready)offer(R.string.visit_offer,R.string.visit_cancel,
                R.string.visit_confirm,visit.first){ onQuietVisit(visit) }
        }
        if(reportFromJournal!=null)surroundings()
        if(observation.pasture!=null)entry("A Cloudpine trick",
            "Raise a Moon fir and leave room above a nearby stump. After ten seconds a tuft owl can bring a seed. Keep its flight path clear.")
        entry("SYNAPSE  ·  World simulation",observation.cost+"\n"+observation.age)
        entry("Display and pacing",displayStats)
        content.full(text("Each view counts up to 240 active callbacks at one display size and refresh rate. Biome crossings cover the play session. The display rate is the screen setting. The world timer samples one Rust step every 30 ticks. Timing excludes rendering. The record clears when the world reopens.",teal,14f))
        val detail=stack().apply {
            visibility=View.GONE
            setPadding(dp(8),dp(5),dp(8),dp(9))
            background=VesperSurface(owner,VesperSurface.Kind.PAGE)
            full(text(displayHistory,white,15f))
            full(text("Totals cover active play at each size and refresh rate. Two callbacks can see one Vulkan update. This does not count dropped frames. Heat uses Android severity levels. These heap readings do not measure GPU or total process memory.",teal,14f))
        }
        val show="Show performance details"
        lateinit var toggle:Button
        toggle=button(show) {
            if(fieldReading!==observation)return@button
            val open=detail.visibility!=View.VISIBLE
            detail.visibility=if(open)View.VISIBLE else View.GONE
            toggle.text=if(open)"Hide performance details" else show
            if(open)toggle.post {
                if(detail.isAttachedToWindow && detail.isShown)
                    detail.requestRectangleOnScreen(android.graphics.Rect(0,0,detail.width,detail.height))
            }
        }
        content.full(toggle)
        content.full(detail)
    }

    private fun drawKiln() {
        val q=kiln
        if(q==null){content.full(text("No hearth in reach. Check the trail for a wayfire."));return}
        content.full(text(q.station,golden,17f,true).apply {
            setCompoundDrawablesRelative(icons.badge(KILN_BADGE,dp(34)),null,null,null)
            compoundDrawablePadding=dp(8)
        })
        content.full(text("${q.lit} lit  ·  ${q.coins} copper",teal,16f,true))
        content.full(text(q.supplies,white))
        content.full(text(q.hint))
        q.letter?.let { letter ->
            val card=stack().apply {
                visibility=View.GONE
                background=VesperSurface(owner,VesperSurface.Kind.PAGE)
                setPadding(dp(8),dp(6),dp(8),dp(10))
                full(heading(letter.bearing))
                full(text(letter.tale,white,16f))
                letter.guidance?.let { full(text(it,teal)) }
            }
            val ask=if(letter.guidance==null)"Tell your story  ·  "+letter.speaker else "Ask for directions  ·  "+letter.speaker
            lateinit var prompt:Button
            prompt=button(ask) {
                if(kiln===q && leaf==Leaf.KILN) {
                    val opening=card.visibility!=View.VISIBLE
                    card.visibility=if(opening)View.VISIBLE else View.GONE
                    prompt.text=if(opening)"Thank "+letter.speaker.substringBefore("  ·") else ask
                    if(opening)card.announceForAccessibility(listOfNotNull(letter.bearing,letter.tale,letter.guidance).joinToString(". "))
                }
            }
            content.full(prompt)
            content.full(card)
        }
        for(item in q.offers)content.full(stack().apply {
            setPadding(dp(9),dp(7),dp(9),dp(7))
            background=VesperSurface(owner,VesperSurface.Kind.PAGE)
            full(text(item.title,golden,16f,true).apply {
                setCompoundDrawablesRelative(icons.badge(item.badge,dp(26)),null,null,null)
                compoundDrawablePadding=dp(8)
            })
            full(text(item.effect,white))
            if(item.verb!=0) full(button("Make  ·  "+item.price,true){
                if(kiln===q && leaf==Leaf.KILN)onFire(q,item)
            }.apply{contentDescription="Make ${item.title}. ${item.effect}. Cost ${item.price}."})
            else full(text(listOfNotNull(item.price,item.reason).joinToString("  ·  "),teal))
        })
    }

    private fun drawLeaf(which:Leaf) {
        drawLinks()
        content.full(line().apply {
            gravity=Gravity.CENTER_VERTICAL
            addView(button("Back"){backFromLeaf()})
            share(heading(which.title))
        })
        when(which) {
            Leaf.MORE -> {
                val hidden=nav.filter { it.parent==null }
                fun destinations(label:String,controls:List<Button>) {
                    if(controls.isEmpty())return
                    content.full(text(label,teal,14f,true))
                    content.full(wrapActions(line().apply {
                        for(action in controls)addView(button(action.text.toString(),action.isSelected) {
                            action.performClick()
                        })
                    }))
                }
                destinations("Pack & journal",hidden)
                destinations("Field actions",(0 until footer.childCount).mapNotNull { footer.getChildAt(it) as? Button })
            }
            Leaf.SHELVES -> {
                val counts=visible(ignoreShelf=true).groupingBy { it.family }.eachCount()
                for(group in PackShelf.entries) {
                    val count=if(group==PackShelf.ALL) counts.values.sum() else counts[group] ?: 0
                    if(count==0 && group!=PackShelf.ALL && group!=shelf)continue
                    content.full(badgeButton(group.caption+"  ·  "+count,group.badge,group==shelf) {
                        shelf=group
                        selectedSlot=null
                        swapping=null
                        leafScroll=0
                        closeLeaf()
                    })
                }
                if(counts.isEmpty())content.full(text("Clear your other filters to see more items.",teal))
            }
            Leaf.JOURNAL -> drawJournal()
            Leaf.SPELLS -> drawArts()
            Leaf.SHOP -> drawMarket()
            Leaf.HOME -> drawHome()
            Leaf.KILN -> drawKiln()
            Leaf.PULSE -> drawReport()
            Leaf.CODEX -> content.full(codex.view(book,stores,canVisit,kiln,page?.dead!=true && onMake!=null) { key ->
                if(window.isShowing && leaf==Leaf.CODEX)when {
                    key.startsWith("kiln.") -> openLeaf(Leaf.KILN)
                    key.startsWith("river.") -> if(canVisit)onRoad(checkNotNull(road).session,4)
                    else -> linked(key)?.let { inspect(it) }
                }
            })
        }
        body.scrollTo(0,0)
    }

    var homePlan:HomePlan?=null
    var onHomeWork:(HomePlan,HomePlan.Work)->Boolean={_,_->false}
    fun openHousePlan()=openLeaf(Leaf.HOME)
    private fun homeButton()=button("House plan",true){ openLeaf(Leaf.HOME) }

    /** A single in-place review. Its first button always cancels when tapped twice.
     * No card, restored focus or destination link submits a construction action. */
    private fun drawHome() {
        val plan=homePlan
        if(plan==null || !canVisit || road?.session!=plan.session) {
            content.full(text(if(stores==null)"Checking the site…" else "House plan unavailable here."))
            return
        }
        val left=stack()
        val right=if(split)stack() else left
        left.full(text(plan.shelter,golden,17f,true))
        left.full(text(plan.position,teal))
        left.full(HomeCutaway(owner,plan))
        if(plan.atHome && plan.loftMask!=null) {
            left.full(text("Loft   ·   ${Integer.bitCount(plan.loftMask)} of 6 boards",golden,15f,true))
            left.full(text("Gold slots hold boards. Wick needs 1, Ivy 2, Bran 4 and supply deliveries 6.",white))
        } else left.full(text("Plan   ·   Three dry bays, six back panels and a solid roof.",lilac))
        left.full(text(plan.supplies,teal,15f,true))
        plan.cost?.let { left.full(text("To finish   ·   $it",white)) }
        left.full(text(plan.next,if(plan.shortage!=null)golden else white,15f,true))
        plan.returnHint?.let { left.full(text("${plan.home}   ·   $it",lilac)) }
        var cancel:(()->Unit)?=null
        if(plan.actions.isNotEmpty())right.full(text("Review work",teal,16f,true))
        for(work in plan.actions) {
            val card=stack().apply {
                background=VesperSurface(owner,VesperSurface.Kind.PAGE)
                setPadding(dp(6),dp(5),dp(6),dp(6))
            }
            val detail=stack().apply { visibility=View.GONE }
            lateinit var review:Button
            var touchAfter=0L
            val title=work.title+"   ·   "+work.price
            review=button(title) {
                val reveal=detail.visibility!=View.VISIBLE
                cancel?.invoke()
                if(reveal) {
                    touchAfter=android.os.SystemClock.uptimeMillis()+android.view.ViewConfiguration.getDoubleTapTimeout()
                    review.text="Cancel   ·   "+work.title
                    detail.visibility=View.VISIBLE
                    cancel={
                        detail.visibility=View.GONE
                        review.text=title
                        cancel=null
                    }
                    detail.post {
                        if(detail.isShown)detail.requestRectangleOnScreen(
                            android.graphics.Rect(0,0,detail.width,minOf(detail.height,body.height)),true)
                    }
                }
            }
            card.full(review)
            if(work.afterMask!=null)detail.full(HomeCutaway(owner,plan,work.afterMask))
            detail.full(text(work.detail,teal,15f,true))
            detail.full(text(work.price+"   ·   Confirm to resume and save.",white))
            detail.full(button("Confirm   ·   "+work.title,true){
                if(leaf==Leaf.HOME && detail.isShown && homePlan===plan && plan.accepts(work) &&
                    !onHomeWork(plan,work)) {
                    val message="Site changed. Reopen the plan."
                    review.announceForAccessibility(message)
                    Toast.makeText(owner,message,Toast.LENGTH_SHORT).show()
                }
            }.apply {
                contentDescription="Confirm ${work.title}. ${work.price}. ${work.detail} Resume and save."
                // Revealing a low review can scroll Confirm under the same finger.
                // Discard only that double tap, including a hold released later.
                // Keyboard and accessibility clicks do not need to wait.
                setOnTouchListener { _,event -> event.downTime<touchAfter }
            })
            card.full(detail)
            right.full(card)
        }
        right.full(text("Field controls",teal,16f,true))
        right.full(wrapActions(line().apply {
            addView(button("Camp"){onRoad(plan.session,6)})
            addView(button("Grove"){onRoad(plan.session,1)})
            addView(button("Dig"){onRoad(plan.session,2)})
            addView(button("Shop"){openLeaf(Leaf.SHOP)})
            addView(button("Map"){onAction(Action.MAP)})
        }))
        if(plan.earth>0)right.full(button("Build with earth"){onEquip(Tile.EARTH)})
        right.full(button("Equip pick"){onEquip(Tile.AIR)})
        if(split)content.full(line().apply { share(left);share(right) }) else content.full(left)
    }

    var houseOrders:LanternOrders?=null
    var onTrade:(LanternOrders,LanternOrders.Offer)->Boolean={_,_->false}

    // Keep the spend button out of the first tap's target rectangle. A
    // second tap on the original row cancels the quote. Closing is free.
    private fun commissionCard(quote:LanternOrders,offer:LanternOrders.Offer)=stack().apply {
        val shaded=offer.person==NightStores.Trader.IVY && quote.treeOffset!=0
        val accent=shaded || offer.person==quote.worker
        val ownerName=offer.person.label
        val heading=when { shaded -> "Bower care"; accent -> "On shift"; else -> "Commission" }
        full(text(heading,if(accent)golden else lilac,14f,true).apply {
            if(shaded) {
                gravity=Gravity.CENTER_VERTICAL
                compoundDrawablePadding=dp(8)
                setCompoundDrawablesRelative(icons.bower(quote.treeOffset,dp(36)),null,null,null)
            }
        })
        full(text(offer.deal,white,15f,true))
        full(text(offer.advice,if(offer.ready)teal else lilac))
        if(offer.ready) {
            val confirm=stack().apply { visibility=View.GONE }
            lateinit var review:Button
            review=button("Review · "+ownerName,accent) {
                val open=confirm.visibility!=View.VISIBLE
                review.text=if(open)"Cancel · "+ownerName else "Review · "+ownerName
                confirm.visibility=if(open)View.VISIBLE else View.GONE
                if(open)confirm.post {
                    if(confirm.isShown)confirm.requestRectangleOnScreen(
                        android.graphics.Rect(0,0,confirm.width,confirm.height),true)
                }
            }
            full(review)
            confirm.full(text("This trade resumes play and saves your expedition.",lilac))
            val send=button(if(shaded)"Confirm · Spend 1 moss" else "Confirm · "+offer.deal,true) {
                if(leaf==Leaf.SHOP && confirm.isShown && houseOrders===quote && quote.accepts(offer)) {
                    if(!onTrade(quote,offer))review.announceForAccessibility("Trade unavailable. Reopen the shop.")
                }
            }
            confirm.full(send)
            full(confirm)
        }
    }

    /** Standard Market offers open in a separate confirmation sheet. The paused
     * commission book needs an explicit confirmation and a fresh HSE1 check. */
    private fun drawMarket() {
        val snap=stores
        val stall=snap?.stall
        if(canVisit && homePlan!=null)content.full(homeButton())
        if(stall==null)content.full(text(if(snap==null)"Checking the stall…" else "Stall unavailable"))
        else {
            val boards=stall.boards
            val receipt=houseOrders?.takeIf { canVisit && it.boards==boards && it.copper==stall.coins }
            content.full(text("${stall.coins} copper   ·   "+stall.summary,teal,15f,true))
            if(boards!=null) {
                content.full(text("Lantern House   ·   $boards / 6 boards",golden,16f,true))
                content.full(text(LanternHouse.next(boards),white))
                if(receipt!=null)content.full(text(receipt.announcement,teal,15f,true))
            }
            if(canVisit)content.full(button("Open Market",true){onRoad(checkNotNull(road).session,3)})
            if(stall.offers.isNotEmpty() && receipt==null)content.full(text("Open Market and review an offer before confirming.",lilac))
            val workers=mutableListOf<View>()
            for(who in NightStores.Trader.entries) {
                if(boards==null || boards<who.boards)continue
                val offers=stall.offers.filter { it.trader==who }
                workers.add(stack().apply {
                    background=VesperSurface(owner,VesperSurface.Kind.PAGE)
                    setPadding(dp(10),dp(8),dp(10),dp(9))
                    full(text(who.label+"   ·   "+who.specialty,golden,16f,true).apply {
                        gravity=Gravity.CENTER_VERTICAL
                        compoundDrawablePadding=dp(10)
                        setCompoundDrawablesRelative(icons.portrait(who,dp(42)),null,null,null)
                    })
                    if(who==NightStores.Trader.IVY)IvyNotes.read(road,snap,receipt,stock,guide)?.let {
                        full(text("“$it”",white))
                    }
                    if(receipt!=null)full(commissionCard(receipt,receipt.offers[who.ordinal]))
                    if(offers.isEmpty() && receipt==null)full(text("No current offer",lilac))
                    if(offers.isNotEmpty() && receipt!=null)full(text("At Market",lilac))
                    for(offer in offers)full(text(offer.caption,teal,15f,true))
                })
            }
            if(workers.isNotEmpty())content.full(grid(workers,if(split)2 else 1))
            for(offer in stall.offers.filter { it.trader==null })content.full(text(offer.caption,white,15f,true))
        }
        if(stall==null && canVisit)content.full(button("Open Market"){onRoad(checkNotNull(road).session,3)})
        content.full(wrapActions(line().apply {
            if(canVisit)addView(button("Camp"){onRoad(checkNotNull(road).session,6)})
            addView(button("Map"){onAction(Action.MAP)})
        }))
    }

    private fun drawArts() {
        val source=book
        if(source==null) {
            content.full(text(if(bookRead)"Inspect equipment in Kit." else "Reading equipment…"))
            return
        }
        content.full(text("During a hunt warning, aim and tap the glowing skill. Your hand and loaded arrows choose the skill.",white))
        content.full(button("Return spells"){showHuntPage(2)})
        fun targets(ids:IntArray)=wrapActions(line().apply {
            for(id in ids) {
                val row=source.patterns.firstOrNull { it.id==id } ?: continue
                addView(button(row.name,source.equipped(row)) {
                    if(source===book) {
                        val at=body.scrollY
                        openCard(pattern(row,source),fit=true)
                        skillScroll=at
                    }
                })
            }
        })
        val active=PackArt.entries.firstOrNull { it.active(source) }
        if(active==null)content.full(text("Load arrows for your bow.",golden))
        if(active==null)content.full(targets(WornSlot.AMMO.patterns))
        for(art in PackArt.entries.sortedByDescending { it==active }) {
            if(source.patterns.none { it.id in art.kit })continue
            content.full(stack().apply {
                background=VesperSurface(owner,if(art==active)VesperSurface.Kind.CURRENT else VesperSurface.Kind.PAGE)
                setPadding(dp(9),dp(7),dp(9),dp(8))
                full(text(art.caption+"  ·  ${art.focus} focus"+if(art==active)"  ·  Active" else "",golden,15f,true).apply {
                    returnIcon(art.glyph)
                })
                full(text(art.hint,white))
                full(targets(art.kit))
            })
        }
        content.full(heading("Bows"))
        content.full(targets(kitBows.toIntArray()))
    }

    /** Keep the lower field visible, without making the background touchable.
     * This also runs after a fold, independently of Activity recreation. */
    fun place() {
        val w=window.window ?: return
        w.setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.setDimAmount(.14f)
        // Craft adds its search input after show(), when Android has already
        // classified the original AlertDialog content as non-editable.
        w.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        @Suppress("DEPRECATION")
        w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val host=owner.window.decorView
        fun resize() {
            if(!window.isShowing) return
            val metrics=owner.resources.displayMetrics
            val width=(host.width.takeIf { it>0 } ?: metrics.widthPixels)
            val height=(host.height.takeIf { it>0 } ?: metrics.heightPixels)
            val key=(width.toLong() shl 32) or height.toLong()
            if(lastSize==key) return
            lastSize=key
            val panelW=(width-dp(12)).coerceIn(1,dp(1000))
            val panelH=minOf(height,(height*.68f).roundToInt().coerceAtLeast(dp(256)),dp(670))
            w.setLayout(panelW,panelH)
            val fit=PackGeometry.forPanel((panelW/metrics.density).toInt(),
                (panelH/metrics.density).toInt(),owner.resources.configuration.fontScale)
            compact=fit.compact
            split=fit.split
            columns=fit.columns
            slotColumns=fit.slots
            panelSpace=(panelW-dp(32)).coerceAtLeast(dp(48)*2)
            headerFor=null
            stackActions=fit.stackActions
            stackPortrait=fit.stackPortrait
            fieldActions.visibility=if(compact) View.GONE else View.VISIBLE
            if(compact) showLinks=false
            dragging=null
            swapping=null
            rebuild()
        }
        val fit=View.OnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> resize() }
        host.addOnLayoutChangeListener(fit)
        root.addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v:View)=Unit
            override fun onViewDetachedFromWindow(v:View) {
                host.removeOnLayoutChangeListener(fit)
                v.removeOnAttachStateChangeListener(this)
            }
        })
        resize()
    }

    fun showPatterns(snapshot:IntArray,pick:(Int)->Unit) {
        if(!window.isShowing || !hasBook) return
        bookRead=true
        book=NightEquipment.from(snapshot)
        choosePattern=pick
        // No Journal page consumes the equipment book. Rebuilding a page
        // here can pull a reader back to the top after the first swipe.
        if(leaf==Leaf.JOURNAL)return
        if(leaf!=null) { rebuild(); return }
        if(tab==Tab.HUNTS || inspecting && batch!=null) { drawLinks(); return }
        drawCards()
        if(tab!=Tab.STORAGE && (split || tab==Tab.GEAR)) drawHero()
    }

    fun showStores(snapshot:NightStores) {
        if(!window.isShowing) return
        stores=snapshot
        if(leaf==Leaf.JOURNAL) {
            val scroll=body.scrollY
            val seen=journalPage
            rebuild()
            body.post { if(window.isShowing && leaf==Leaf.JOURNAL && journalPage==seen)body.scrollTo(0,scroll) }
        } else if(tab==Tab.STORAGE || leaf==Leaf.SHOP || leaf==Leaf.HOME || leaf==Leaf.CODEX) rebuild()
    }

    private fun drawStorage() {
        val left=stack()
        val right=if(split) stack() else left
        fun block(parent:LinearLayout,name:String,entries:List<String>,index:Int?=null) {
            if(entries.isEmpty()) return
            parent.full(stack().apply {
                setPadding(dp(5),dp(4),dp(5),dp(6))
                background=VesperSurface(owner,VesperSurface.Kind.PAGE)
                full(text(name,teal,16f,true))
                for(line in entries) full(text(line,white))
                if(index!=null && road!=null && page!=null && !page.dead && !road.duel) {
                    val label=if(index==6) "Camp" else RootsPanel.tabs[index]
                    full(button("Open $label"){ onRoad(road.session,index) })
                }
            })
        }
        if(canVisit && homePlan!=null)left.full(homeButton())
        left.full(text("Tile stacks",golden,17f,true))
        for(entry in stock.materials) {
            val free=Sandbox.MAX_EDITS-entry.count
            left.full(button("${title(entry.tile)}  ·  ${entry.count}  ·  ${if(free==0) "Full" else "$free free"}") {
                inspect(material(entry.tile))
            }.apply {
                gravity=Gravity.CENTER_VERTICAL or Gravity.START
                compoundDrawablePadding=dp(6)
                setCompoundDrawablesRelative(icons.badge(nightToolArt(entry.tile),dp(26)),null,null,null)
            })
        }
        val snap=stores
        if(snap==null && page!=null) right.full(text("Checking supplies…"))
        if(snap!=null) {
            block(left,"Carried supplies",snap.supplies,if(hasBook)5 else null)
            block(right,"Lost packs",snap.recovery)
            block(right,"Market",snap.market,3)
            block(right,"Shelter",snap.cabin,6)
        }
        if(split) content.full(line().apply { share(left); share(right) }) else content.full(left)
    }

    private data class Item(val key:String,val name:String,val art:Int,val subtitle:String,
        val description:String,val amount:Int=0,val tile:Tile?=null,
        val kit:KitListing?=null,val recipe:BackpackCatalog.Formula?=null) {
        val ready get()=kit?.available ?: (recipe?.status==BackpackCatalog.Status.READY)
        val family get()=when {
            kit!=null -> PackShelf.kit(kit.id)
            tile==Tile.AIR || recipe?.outputTool!=null -> PackShelf.TOOLS
            else -> PackShelf.MATERIALS
        }
    }

    private fun title(t:Tile)=t.name.lowercase().replaceFirstChar { it.uppercase() }
    private fun material(tile:Tile):Item {
        val mining=tile==Tile.AIR
        val amount=stock.material(tile)?.count ?: 0
        val name=if(!mining) title(tile)
            else if(stock.equippedPick==BackpackCatalog.Tool.MOSSBOUND_PICK) "Mossbound pick" else "Field pick"
        val note=when(tile) {
            Tile.EARTH -> "Fill a gap or press two earth into stone."
            Tile.MOSS -> "A living layer for camp, crafting and light."
            Tile.STONE -> "Build a footing or support a trail camp."
            Tile.LUMEN -> "Place a light or kindle more with moss and stone."
            else -> "Aim at a visible face and hold Use to mine."
        }
        val status=if(mining) "Mine" else "× $amount"
        val art=if(mining && stock.equippedPick==BackpackCatalog.Tool.MOSSBOUND_PICK)
            MOSSBOUND_BADGE else nightToolArt(tile)
        return Item("stock.$tile",name,art,status,note,amount,tile)
    }

    private fun pattern(row:KitListing,source:NightEquipment):Item {
        val detail=if(!row.packed || row.id in 3..5) row.cost+"\n" else ""
        val pocket=if(row.id==5)
            "\nCindercomb · Under the miner’s bells, cut two blocks high into a dry iron wall. Hollow the bottom one block deeper. Leave the iron roof and floor. Set a Lumen at the back. With a field bench, stand at the mouth for double the arrows."
        else ""
        return Item("kit.${row.id}",row.name,row.id,row.state,detail+source.inspect(row)+pocket,
            source.count(row),kit=row)
    }

    private fun formula(recipe:BackpackCatalog.Formula):Item {
        val costs=recipe.ingredients.joinToString(" · "){ "${title(it.tile)} ${it.held}/${it.required}" }
        val name=when(recipe.plan) {
            BackpackCatalog.Plan.PRESS_STONE -> "Press stone"
            BackpackCatalog.Plan.KINDLE_LUMEN -> "Kindle lumen"
            BackpackCatalog.Plan.MOSSBOUND_PICK -> "Mossbound pick"
        }
        val state=when(recipe.status) {
            BackpackCatalog.Status.READY -> "Ready · max ${recipe.maxBatch}"
            BackpackCatalog.Status.OUTPUT_STACK_FULL -> "Stack full"
            BackpackCatalog.Status.ALREADY_OWNED -> "Owned"
            BackpackCatalog.Status.NEEDS_INGREDIENTS -> "Missing "+recipe.ingredients.filter { it.missing>0 }
                .joinToString(", "){ "${it.missing} ${title(it.tile)}" }
        }
        val product=recipe.outputTile?.let { "${recipe.outputQuantity} ${title(it)}" } ?: name
        val art=if(recipe.outputTool==BackpackCatalog.Tool.MOSSBOUND_PICK)
            MOSSBOUND_BADGE else nightToolArt(recipe.outputTile)
        return Item("plan.${recipe.plan.key}",name,art,state,
            "$costs → $product",recipe=recipe)
    }

    private fun rebuild() {
        assigning=null
        batch?.cancel()
        // Keep the underlying inventory tab for Back. The visible journal
        // owns the highlight and the first claim on narrow header space.
        val primary=if(leaf==Leaf.JOURNAL)nav.indexOf(journalTab) else tab.ordinal
        if(headerFor!=primary) fitHeader(primary)
        val current=if(leaf==Leaf.MORE || menuOnly)more else nav[primary]
        for(choice in nav+more) {
            val active=choice===current
            if(choice.isSelected==active)continue
            choice.isSelected=active
            choice.background=VesperSurface(owner,if(active)VesperSurface.Kind.ACTION else VesperSurface.Kind.KEY)
            choice.setTextColor(if(active) golden else white)
        }
        for(child in listOf(listColumn,detail,cards,heroColumn)) (child.parent as? LinearLayout)?.removeView(child)
        journalPrints.clear()
        content.removeAllViews()
        listColumn.removeAllViews()
        leaf?.let { drawLeaf(it); return }
        if(menuOnly) content.full(text(tabs[tab.ordinal].text.toString(),teal,15f,true).apply {
            if(android.os.Build.VERSION.SDK_INT>=28) isAccessibilityHeading=true
        })
        if(tab==Tab.HUNTS) {
            drawLinks()
            drawHunts()
            return
        }
        if(loadout>=0 && tab==Tab.GEAR && book!=null) {
            drawLinks()
            drawOutfit(NightLoadouts(checkNotNull(book)))
            return
        }
        if(inspecting) {
            content.full(detail)
            drawCards()
            body.scrollTo(0,0)
            return
        }
        if(tab==Tab.STORAGE) {
            drawLinks()
            drawStorage()
            body.scrollTo(0,0)
            return
        }
        if(tab==Tab.PACK && journal()?.introduction==true)
            listColumn.full(badgeButton("The open trail",nightToolArt(Tile.MOSS)){ showExpeditionJournal() }.apply {
                tooltipText="Explore local finds, build a home or look for a hunt."
            })
        if(tab==Tab.PACK && !split && page!=null) listColumn.full(text(supplies(page),teal))
        val topFilters=tab==Tab.GEAR && hasBook && !split
        if(topFilters) content.full(filters())
        if(tab==Tab.GEAR && !hasBook) {
            listColumn.full(text("Tools and building materials",teal,15f,true))
        } else if(!topFilters) listColumn.full(filters())
        if(tab==Tab.CRAFT)listColumn.full(button(codex.launchLabel(),true){openLeaf(Leaf.CODEX)})
        if(tab==Tab.CRAFT) listColumn.full(line().apply {
            val field=search()
            share(field)
            addView(button("×") { field.text.clear(); hideKeyboard() }.apply {
                contentDescription="Clear recipe search"
                textSize=18f
            })
        })
        listColumn.full(cards)
        if(split) {
            content.full(line().apply {
                share(listColumn,1.32f)
                share(heroColumn)
            })
        } else {
            if(tab==Tab.GEAR && selectedSlot==null && shelf==PackShelf.ALL && (gearFilter==NightGearFilter.ALL || page?.dead==true))
                content.full(heroColumn)
            content.full(listColumn)
        }
        content.full(detail)
        drawCards()
        if(split || tab==Tab.GEAR) drawHero()
        body.scrollTo(0,0)
    }

    private var journalPage=TrailJournal.Page.NOW
    private fun journal()=TrailJournal.read(road,stock,stores,guide)

    fun showExpeditionJournal() {
        if(journal()==null) {
            onAction(Action.JOURNAL)
            return
        }
        journalPage=TrailJournal.Page.NOW
        openLeaf(Leaf.JOURNAL)
    }

    // A distant workshop and a nearby vine can both be in view. Fit
    // both illustrations again when a fold changes the reading column.
    private fun fitJournalPrint() {
        if(body.width<=0 || body.height<=0)return
        for(view in journalPrints) {
            val art=(view.drawable as BitmapDrawable).bitmap
            val (w,h)=NightPackLayout.journalPrint(body.width,body.height,dp(128),art.width,art.height)
            val params=view.layoutParams
            if(params.width!=w || params.height!=h) {
                params.width=w
                params.height=h
                view.layoutParams=params
            }
        }
    }

    private fun showPrint(view:ImageView) {
        journalPrints.add(view)
        content.addView(view,LinearLayout.LayoutParams(-2,-2).apply { gravity=Gravity.CENTER_HORIZONTAL })
        fitJournalPrint()
    }

    private var frontispiece:Pair<HomewardInk,Bitmap>?=null
    private fun shore(ink:HomewardInk):ImageView {
        val print=frontispiece?.takeIf { it.first==ink }?.second ?:
            Bitmap.createBitmap(ink.pixels(),HomewardInk.WIDTH,HomewardInk.HEIGHT,Bitmap.Config.ARGB_8888)
                .also { frontispiece=ink to it }
        return ImageView(owner).apply {
            scaleType=ImageView.ScaleType.FIT_CENTER
            setImageDrawable(BitmapDrawable(resources,print).apply { isFilterBitmap=false })
            // The adjacent text supplies the same counts and home state.
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    private var villagePrint:Pair<ThimblewickInk,Bitmap>?=null
    private fun village(bed:Understory):ImageView {
        val drawing=ThimblewickInk.from(bed)
        val print=villagePrint?.takeIf { it.first==drawing }?.second ?:
            Bitmap.createBitmap(drawing.pixels(),ThimblewickInk.W,ThimblewickInk.H,Bitmap.Config.ARGB_8888)
                .also { villagePrint=drawing to it }
        return ImageView(owner).apply {
            scaleType=ImageView.ScaleType.FIT_CENTER
            setImageDrawable(BitmapDrawable(resources,print).apply { isFilterBitmap=false })
            contentDescription=when {
                drawing.west==3 && drawing.east==3 -> "Two cradles under a living arch."
                drawing.west<0 -> "Purl at the loom on the east wall."
                drawing.east<0 -> "Mallow at the kiln on the west wall."
                else -> "Mallow’s kiln in the west and Purl’s loom in the east."
            }
        }
    }

    // A single page can show both the nest and the hunter. Cache one
    // woodcut for each so scrolling and rebuilds never alternate them out.
    private val pollenPrints=arrayOfNulls<Pair<FoxgloveInk,Bitmap>>(2)
    private fun pollen(ink:FoxgloveInk):ImageView {
        val slot=if(ink.mouse)1 else 0
        val print=pollenPrints[slot]?.takeIf { it.first==ink }?.second ?:
            Bitmap.createBitmap(ink.pixels(),FoxgloveInk.W,FoxgloveInk.H,Bitmap.Config.ARGB_8888)
                .also { pollenPrints[slot]=ink to it }
        return ImageView(owner).apply {
            scaleType=ImageView.ScaleType.FIT_CENTER
            setImageDrawable(BitmapDrawable(resources,print).apply { isFilterBitmap=false })
            contentDescription=ink.description
        }
    }

    private val crossingPrint by lazy(LazyThreadSafetyMode.NONE) {
        Bitmap.createBitmap(CrossingInk.pixels(),CrossingInk.W,CrossingInk.H,Bitmap.Config.ARGB_8888)
    }

    private fun crossing()=ImageView(owner).apply {
        scaleType=ImageView.ScaleType.FIT_CENTER
        setImageDrawable(BitmapDrawable(resources,crossingPrint).apply { isFilterBitmap=false })
        contentDescription=CrossingInk.DESCRIPTION
    }

    private var keeperPrint:Pair<GillsongInk,Bitmap>?=null
    private fun keeper(ink:GillsongInk):ImageView {
        val print=keeperPrint?.takeIf { it.first==ink }?.second ?:
            Bitmap.createBitmap(ink.pixels(),GillsongInk.W,GillsongInk.H,Bitmap.Config.ARGB_8888)
                .also { keeperPrint=ink to it }
        return ImageView(owner).apply {
            scaleType=ImageView.ScaleType.FIT_CENTER
            setImageDrawable(BitmapDrawable(resources,print).apply { isFilterBitmap=false })
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
    }

    private fun drawJournal() {
        val entries=journal() ?: return
        val discoveries=journalPage==TrailJournal.Page.RECORD
        content.full(text(if(discoveries)entries.recordLine else entries.line,teal,15f,true))
        content.full(wrapActions(line().apply {
            for(section in TrailJournal.Page.entries) addView(button(section.title,section==journalPage) {
                journalPage=section
                rebuild()
            })
            addView(button("Field notes"){ onAction(Action.JOURNAL) }.apply {
                contentDescription="Open the original field journal, echoes and workshop notes."
            })
        }))
        val ink by lazy(LazyThreadSafetyMode.NONE) { LandmarkInk() }
        for((index,note) in entries.entries(journalPage).withIndex()) {
            if(discoveries && index==0)showPrint(shore(entries.plate))
            note.workshop?.let { showPrint(village(it)) }
            note.pollen?.let { showPrint(pollen(it)) }
            if(note.crossing)showPrint(crossing())
            note.gills?.let { showPrint(keeper(it)) }
            content.full(stack().apply {
                setPadding(dp(6),dp(4),dp(6),dp(8))
                background=VesperSurface(owner,VesperSurface.Kind.PAGE)
                full(heading(note.title).apply {
                    if(android.os.Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
                    val badge=note.portrait?.let { ink.portrait(it,road?.house) }
                        ?.let { ink.badge(resources,it,dp(42)) }
                        ?: note.illustration?.let { ink.badge(resources,it,dp(42)) }
                        ?: icons.badge(note.badge,dp(26))
                    setCompoundDrawablesRelative(badge,null,null,null)
                    compoundDrawablePadding=dp(8)
                })
                full(text(note.text,white,15f))
                val card=this
                var followWarning:TextView?=null
                if(note.links.isNotEmpty())full(wrapActions(line().apply {
                    for(link in note.links)when(link) {
                        is TrailJournal.Link.Work->if(road!=null && canVisit && page!=null &&
                            (link.tab in 0 until page.tabCount || link.tab==6)) {
                            val label=if(link.tab==6)"Camp" else RootsPanel.tabs[link.tab]
                            addView(button("Open $label"){ onRoad(road.session,link.tab) })
                        }
                        is TrailJournal.Link.Recipe->stock.formula(link.plan.key)?.let {
                            val item=formula(it)
                            addView(button("Recipe · "+item.name){ inspect(item) })
                        }
                        is TrailJournal.Link.Hunt->addView(button("Hunt · "+HuntNotes.routes[link.id-1].title) {
                            showHuntPage(id=link.id)
                        })
                        TrailJournal.Link.Build->if(canVisit && road?.fighting==false && onBuild!=null)
                            addView(button("Open Build"){ onBuild?.invoke() })
                        TrailJournal.Link.Defense->addView(button("Defense"){ showHuntPage(1) })
                        TrailJournal.Link.FieldReport->if(canVisit)reportButton(fromJournal=true)?.let { addView(it) }
                        TrailJournal.Link.Map->addView(button("Map"){ onAction(Action.MAP) })
                        is TrailJournal.Link.Home->if(road!=null) addView(button("Guide me home") {
                            if(leaf==Leaf.JOURNAL && journalPage==TrailJournal.Page.RECORD &&
                                !onHomeBearing(road.session,link.point)) {
                                val warning=followWarning ?: text("Home changed. Reopen Discoveries to check the map.",golden,15f)
                                    .also { followWarning=it; card.full(it) }
                                warning.announceForAccessibility(warning.text)
                            }
                        }.apply {
                            contentDescription="Guide me home on the map · ${link.point.x}, ${link.point.y}"
                            setTextColor(teal)
                        })
                        is TrailJournal.Link.Follow->if(road!=null) addView(button("Follow on map") {
                            if(leaf==Leaf.JOURNAL && journalPage==TrailJournal.Page.RECORD &&
                                !onFollow(road.session,link.place)) {
                                val warning=followWarning ?: text("Map changed. Reopen the Pack and check Discoveries.",golden,15f)
                                    .also { followWarning=it; card.full(it) }
                                warning.announceForAccessibility(warning.text)
                            }
                        }.apply {
                            contentDescription="Follow on map · "+link.place.title
                            setTextColor(teal)
                        })
                    }
                }))
            })
            if(discoveries && index==0)content.full(FieldBestiary(owner,null,null))
        }
    }

    private fun showHuntPage(section:Int=0,id:Int=0) {
        leaveCard()
        tab=Tab.HUNTS
        huntPage=section
        huntRoute=id
        if(compact) showLinks=false
        rebuild()
        body.scrollTo(0,0)
    }

    private fun TextView.returnIcon(label:String) {
        val icon=huntIcons.getOrPut(label) {
            val data=nightButtonPixels(label) ?: return
            Bitmap.createBitmap(data,16,16,Bitmap.Config.ARGB_8888)
        }
        val badge=BitmapDrawable(owner.resources,icon).apply {
            setFilterBitmap(false)
            setBounds(0,0,dp(28),dp(28))
        }
        compoundDrawablePadding=dp(7)
        setCompoundDrawablesRelative(badge,null,null,null)
    }

    private fun drawHunts() {
        fun heading(label:String,icon:String?=null)=text(label,golden,17f,true).apply {
            if(android.os.Build.VERSION.SDK_INT>=28) isAccessibilityHeading=true
            if(icon!=null) returnIcon(icon)
        }
        fun note(label:String,hint:String,icon:String?=null) {
            content.full(stack().apply {
                setPadding(dp(7),dp(6),dp(7),dp(7))
                background=VesperSurface(owner,VesperSurface.Kind.PAGE)
                full(heading(label,icon))
                full(text(hint,white,15f))
            })
        }
        val chosen=HuntNotes.routes.firstOrNull { it.id==huntRoute }
        content.full(wrapActions(line().apply {
            for((i,label) in listOf("Routes","Defense","Returns").withIndex())
                addView(button(label,huntPage==i && (i!=0 || chosen==null)){
                    showHuntPage(i,if(i==0) 0 else huntRoute)
                })
            if(chosen!=null && huntPage!=0)
                addView(button(chosen.title){ showHuntPage(id=chosen.id) })
        }))
        when(huntPage) {
            1 -> {
                note("Amber patrol ring","A steady run can draw a longer warning. Double back during the amber ring to spoil the shot, or break sight behind solid cover.")
                note("Read the mark","Watch the main danger band and the separate flank tile. Move clear or jump above both. A low roof three to five tiles overhead guards against Lightning, Ember and Meteor.")
                note("Answer on Trail","During the warning choose Deflect for Snare, Quake, Undertow, Gust, Fracture or Meteor. Choose Ground for Thorns, Silence, Lightning, Ember or Spores. The correct answer protects you. A return takes tighter timing.")
                note("Swing and climb","Aim at a solid face overhead and tap Hook. Jump, then tap Jump again in the air to draw in the line. Each tap winds it a little farther. Steer across the shaft and tap Hook again to let go.")
                note("Perfect defense","Tap the shield just before contact while still inside the mark, or leave danger in the last third of a second in Deep Country or River. The Star Mantle widens the dodge window to half a second. A perfect defense restores 40 focus.")
                note("Two openings","Aim for the moving gold target to crack the shell. That hit cannot finish a hunt. Defend the impact and wait for the core to open. Twin knives and the Fen sickle can strike twice. A perfect defense adds 50% to a normal counter.")
                note("Catch a miss","Throw an axe or blade high into clear air early in a warning. If you miss, follow the green trail back. Tap Guard just as the weapon reaches you. A catch shortens Guard recovery once per warning. It cannot damage the boss on the way back.")
                note("Split the plate","Land a heavy strike, Throw axe, Frost arrow or Bell pulse on the moving mark. Watch for the split shell, then defend. When the halves spread, your counters and returned spells hit 40% harder until the next warning.")
                note("Claim at the core","Come within three tiles of the original call site. Clear walls and bring the full offering. Tap Take relic to spend it. Stay within ten tiles across and nine up or down during the fight or the hunt ends.")
            }
            2 -> {
                note("Turn the spell","After a perfect block or dodge, release Attack. Wait for Return and the glowing skill in the Hook slot. Use Target lock or Aim Only. Tap the skill once before a normal strike. A wall or solid corner stops the shot.")
                note("Follow the wound","Land the return early. If the boss has enough life left, four corners gather around a moving wound. Get close and keep a clear line. When Attack lights up, strike once. Aim for the middle of the bar between the two ticks for a critical hit. This bonus leaves the boss alive.")
                note("Read the ring","Focus refills to 120. Leave room for your return when casting during the warning. A shot in flight, recovery or a submerged core can delay the glow. A miss spends this chance. Center the shot for extra damage.")
                for(art in HuntNotes.returns) {
                    val effects=art.effects.joinToString(", ") { HuntNotes.effect(it) }
                    note("${art.name} · ${art.focus} focus","$effects\n${art.tip}",art.name)
                }
            }
            else -> if(chosen==null) {
                content.full(heading("Hunter’s field guide"))
                content.full(text(guide.heading(),teal,15f,true))
                content.full(text(guide.objective(),white))
                guide.next?.let { next ->
                    content.full(button((if(guide.sign==next)"Tracks · " else "Next hunt · ")+next.title) { showHuntPage(id=next.id) })
                }
                content.full(text("Stay by an open seam and watch for a glint. Mine a ripe stone orchid for a ward or a vine on soil for health. Crouch on a glinting gold vine before the amber ring appears to delay a pack hunter’s shot. Both plants grow faster after the sixth seal. A placed Lumen contains the seam within two tiles.",teal))
                guide.harvest()?.let { content.full(text(it,golden)) }
                val ordered=HuntNotes.routes.sortedByDescending { it.id==guide.station }
                val choices=ordered.map { route ->
                    val state=guide.status(route.id)
                    val name=route.title+if(state.isEmpty()) "" else " · $state"
                    button("$name\n${route.habitat}",route.id==guide.station) {
                        showHuntPage(id=route.id)
                    }.apply {
                        gravity=Gravity.START or Gravity.CENTER_VERTICAL
                        returnIcon(HuntNotes.art(route.attacks.last()).name)
                        if(guide.claimed(route.id)) setTextColor(teal)
                        contentDescription="$name. ${route.habitat}. View route and offering."
                    }
                }
                content.full(grid(choices,if(split)2 else 1))
            } else {
                val route=chosen
                val status=guide.status(route.id)
                content.full(heading(route.title+if(status.isEmpty()) "" else " · $status"))
                note(route.habitat,guide.directions(route))
                if(guide.absent(route.id)) {
                    val other=if(route.id==7)8 else 7
                    content.full(button("View "+HuntNotes.routes[other-1].title) { showHuntPage(id=other) })
                    content.full(button("All routes"){ showHuntPage() })
                    return
                }
                guide.landmark(route)?.let { point ->
                    content.full(button("Map · ${point.title} · ${point.x}, ${point.y}") {
                        onAction(Action.MAP)
                    }.apply { contentDescription="Open map. Known landmark ${point.title}, at ${point.x}, ${point.y}." })
                }
                val approach=if(guide.optionalChime && route.id<=8)
                    "When Call appears on Trail, the offering alone is enough. Your first relic grants lift and deeper cuts."
                    else "Tap Call on Trail when the site answers."
                note(guide.supplyHeading(route),guide.supplies(route).joinToString("\n")+
                    "\n$approach Keep the offering until you take the relic.")
                if(road!=null && canVisit && guide.canCall(route.id))
                    content.full(button("Open Trail"){ onRoad(road.session,0) })
                val plans=guide.recipes(route)
                if(plans.isNotEmpty()) content.full(wrapActions(line().apply {
                    for(plan in plans) {
                        val recipe=formula(plan)
                        addView(button("Recipe · "+recipe.name){ inspect(recipe) })
                    }
                }))
                note(route.relic,route.benefit+"\nFirst River claim · "+route.salvage+". If the bundle cannot fit, you get one stone back.")
                note("Counterplay",route.advice)
                for((i,effect) in route.attacks.withIndex()) {
                    val art=HuntNotes.art(effect)
                    val attack=if(route.id==1 && effect==2) "Thorn Lash" else HuntNotes.effect(effect)
                    val cue=if(i==2) "Final · ${route.finale} ($attack)" else attack
                    note(cue,"${HuntNotes.answer(effect)} on Trail · Perfect return → ${art.name} · ${art.focus} focus",art.name)
                }
                content.full(wrapActions(line().apply {
                    addView(button("All routes"){ showHuntPage() })
                    addView(button("Next hunt"){ showHuntPage(id=route.id%10+1) })
                    if(hasBook) addView(button("Gear"){
                        leaveCard()
                        tab=Tab.GEAR
                        selected=prefs.getString("selected_$tab",null)
                        rebuild()
                    })
                }))
            }
        }
    }

    private fun showOutfit(fits:NightLoadouts,index:Int) {
        loadout=index
        val saved=prefs.getInt("${outfitKey}_$index",0)
        draftMask=if(fits.intact(saved)) saved else fits.suggest(index)
        rebuild()
        body.scrollTo(0,0)
    }

    /** The scrollable Gear view survives size changes without holding a
     * second dialog or changing a single item on inspection. */
    private fun drawOutfit(fits:NightLoadouts) {
        val serial=++previewSerial
        val index=loadout
        val key="${outfitKey}_$index"
        val saved=prefs.getInt(key,0)
        val mask=draftMask
        val favorite=saved==mask && saved!=0
        val current=mask==fits.worn
        val need=fits.needed(mask)
        val title=NightLoadouts.names[index]
        content.full(wrapActions(line().apply {
            addView(button("Gear"){ returnToList() })
            for((i,name) in NightLoadouts.names.withIndex())
                addView(button(name,index==i){ showOutfit(fits,i) })
        }))
        val preview=text(if(need==null) "Checking fit…" else if(mask==0) "Choose gear below or make a Reed spear."
            else "Missing ${kitItemName(need)} · choose another item or visit Kit.",
            if(need==null) teal else golden,14f,true).apply {
            background=VesperSurface(owner,VesperSurface.Kind.PAGE)
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        content.full(preview)
        val changes=fits.changes(mask)
        if(changes.isNotEmpty()) content.full(text(changes,golden))
        fun live()=serial==previewSerial && loadout==index && draftMask==mask && window.isShowing
        val equip=button(if(current) "Equipped" else "Equip set",!current) {
            if(live()) applyFit(mask)
        }.apply { isEnabled=false }
        val remember=button(when { favorite -> "Saved";saved!=0 -> "Replace $title";else -> "Save $title" }) {
            if(live()) {
                prefs.edit().putInt(key,mask).apply()
                root.announceForAccessibility("$title saved on this device")
                rebuild()
            }
        }.apply { isEnabled=false }
        content.full(wrapActions(line().apply {
            addView(equip)
            addView(remember)
            if(need!=null) addView(button("Kit · "+kitItemName(need),true) { choosePattern(need) })
            addView(button("Copy worn"){ draftMask=fits.worn; rebuild() })
            addView(button("Suggest"){ draftMask=fits.suggest(index); rebuild() })
            if(saved!=0) addView(button("Forget") {
                prefs.edit().remove(key).apply()
                showOutfit(fits,index)
            })
        }))
        content.full(text("Tap a slot to cycle your gear. Empty slots stow items. Favorites stay on this device.",lilac,13f))
        val slots=WornSlot.entries.map { slot ->
            val id=fits.selected(mask,slot)
            val choice=fits.next(mask,slot)
            val target=if(choice==mask) slot.patterns.first() else 0
            val label=if(target!=0) "Kit · "+kitItemName(target) else fits.name(mask,slot)
            button("${slot.title}\n$label",id>0) {
                if(target!=0) choosePattern(target)
                else {
                    val position=body.scrollY
                    draftMask=choice
                    rebuild()
                    body.scrollTo(0,position)
                }
            }.apply {
                textSize=13f
                val badge=icons.badge(if(id!=0) id else slot.patterns.first(),dp(24))
                if(id==0) badge.alpha=88
                setCompoundDrawables(null,badge,null,null)
                contentDescription="${slot.title}, $label. "+if(target!=0) "Find in Kit" else "Cycle slot"
            }
        }
        content.full(grid(slots,slotColumns))
        if(need==null && fits.intact(mask)) previewFit(mask) { page ->
            if(live()) {
                val stats=fits.stats(mask,fitRevision,page)
                preview.text=stats ?: "Kit changed or unavailable. Reopen Gear."
                equip.isEnabled=stats!=null && !current
                remember.isEnabled=stats!=null && !favorite
            }
        }
    }

    private fun categoryButton()=button(if(shelf==PackShelf.ALL)"Categories" else shelf.caption,shelf!=PackShelf.ALL) {
        openLeaf(Leaf.SHELVES)
    }.apply { contentDescription="Categories · "+shelf.caption }

    var kilnAvailable=false
    private fun filters()=wrapActions(line().apply {
        // Pause and the belt share this Pack. Keep the pattern index within
        // reach on the first row, even on the cover display.
        if(tab==Tab.PACK && hasBook)addView(button("Find equipment"){onAction(Action.EQUIPMENT)})
        if(canVisit && kilnAvailable && (tab==Tab.PACK || tab==Tab.CRAFT)) {
            addView(button("Kiln",true){openLeaf(Leaf.KILN)}.apply { contentDescription="Wayfire kiln" })
        }
        if(tab==Tab.PACK) {
            addView(button("Hunt guide"){ showHuntPage() })
            reportButton()?.let { addView(it) }
            addView(button("Sort · "+listOf("Type","Name","Count","Custom")[order]) {
                swapping=null
                order=(order+1)%4
                prefs.edit().putInt("sort",order).apply()
                rebuild()
            })
            addView(button("Favorites",pinnedOnly) { swapping=null; pinnedOnly=!pinnedOnly; rebuild() })
            addView(categoryButton())
            if(canVisit)addView(button("Shop"){openLeaf(Leaf.SHOP)})
            if(canVisit)addView(homeButton())
            if(hasBook)addView(button("Spells"){openLeaf(Leaf.SPELLS)})
        } else if(tab==Tab.CRAFT) {
            addView(button("Ready",readyOnly) { readyOnly=!readyOnly; rebuild() })
            addView(button("Pinned",pinnedOnly) { pinnedOnly=!pinnedOnly; rebuild() })
            if(hasBook) addView(button("Relics",query=="relic") {
                query=if(query=="relic") "" else "relic"
                hideKeyboard()
                rebuild()
            })
            addView(categoryButton())
            if(query.isNotBlank() || pinnedOnly || readyOnly || shelf!=PackShelf.ALL) addView(button("Clear"){
                query=""; pinnedOnly=false; readyOnly=false; shelf=PackShelf.ALL; rebuild()
            })
            addView(button("Workshop") { onAction(Action.CRAFT) })
        } else {
            if(hasBook && road?.expedition==true && !road.duel && road.roots?.dead==false) {
                addView(button(if(fieldArmed) "Sheathe" else "Draw weapon",fieldArmed) { onFieldWeapon() })
            }
            if(hasBook) addView(button("Loadouts") {
                val source=book
                if(source!=null && outfitKey.isNotEmpty()) {
                    returnScroll=body.scrollY
                    leaveCard()
                    showOutfit(NightLoadouts(source),0)
                } else Toast.makeText(owner,"Reading equipment…",Toast.LENGTH_SHORT).show()
            })
            for(filter in NightGearFilter.entries) {
                addView(button(filter.label,selectedSlot==null && filter==gearFilter) {
                    selectedSlot=null
                    if(filter==NightGearFilter.ALL)shelf=PackShelf.ALL
                    gearFilter=filter
                    rebuild()
                })
                if(selectedSlot!=null) {
                    addView(text(checkNotNull(selectedSlot).title,teal,16f,true))
                    break
                }
            }
            if(hasBook && selectedSlot==null) {
                addView(categoryButton())
                addView(button("Spells"){openLeaf(Leaf.SPELLS)})
            }
        }
        // The background drawable resets the button insets. Apply these
        // before measuring so large type wraps the row instead of hiding
        // Worn or Workshop beyond the right edge.
        for(i in 0 until childCount)
            (getChildAt(i) as? Button)?.setPadding(dp(8),dp(3),dp(8),dp(3))
    },NightPackLayout.listWidth(panelSpace,split))

    private fun search()=EditText(owner).apply {
        setText(query)
        hint="Recipe, ingredient or technique"
        contentDescription="Find recipes"
        filters=arrayOf(InputFilter.LengthFilter(64))
        setSingleLine(true)
        FieldworkSkin.input(this)
        minHeight=dp(48)
        textSize=15f
        imeOptions=EditorInfo.IME_ACTION_SEARCH
        setOnEditorActionListener { _,action,_ ->
            if(action!=EditorInfo.IME_ACTION_SEARCH) false
            else { hideKeyboard(); true }
        }
        setTextColor(white)
        setHintTextColor(lilac)
        addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,i:Int,n:Int,after:Int)=Unit
            override fun onTextChanged(s:CharSequence?,i:Int,before:Int,n:Int)=Unit
            override fun afterTextChanged(s:Editable?) {
                query=s?.toString().orEmpty()
                drawCards()
            }
        })
    }

    private fun visible(ignoreShelf:Boolean=false):List<Item> {
        val result=ArrayList<Item>()
        if(tab!=Tab.CRAFT) {
            if(tab==Tab.PACK) for(entry in stock.materials) result.add(material(entry.tile))
            if(tab==Tab.PACK || selectedSlot==null && gearFilter!=NightGearFilter.WORN)
                result.add(material(Tile.AIR))
            if(tab==Tab.GEAR && !hasBook) {
                for(entry in stock.materials) if(entry.count>0) result.add(material(entry.tile))
            }
        } else stock.recipes.forEach { result.add(formula(it)) }
        book?.let { source ->
            val slot=selectedSlot
            for(row in source.patterns) {
                when(tab) {
                    Tab.PACK -> if(!row.packed) continue
                    Tab.GEAR -> if(!gearFilter.accepts(source,row,slot)) continue
                    Tab.CRAFT -> Unit
                    Tab.STORAGE, Tab.HUNTS -> continue
                }
                result.add(pattern(row,source))
            }
        }
        if(tab==Tab.PACK) when(order) {
            1 -> result.sortBy { it.name }
            2 -> result.sortByDescending { it.amount }
            3 -> result.sortBy { arrangement.rank(it.key) }
        }
        if(!ignoreShelf && shelf!=PackShelf.ALL)result.removeAll { it.family!=shelf }
        if(tab==Tab.GEAR) return result
        val words=query.trim().split(Regex("\\s+"))
        return result.filter { it ->
            (!pinnedOnly || it.key in pins) && (tab==Tab.PACK ||
                ((!readyOnly || it.ready) && words.all { word ->
                    "${it.name} ${it.subtitle} ${it.description} ${it.kit?.cost.orEmpty()}".contains(word,true) ||
                        (it.kit?.let { row -> Fieldnotes.matches(row.id,word) } == true)
                }))
        }
    }

    private fun grid(items:List<View>,perRow:Int)=stack().apply {
        val count=minOf(items.size.coerceAtLeast(1),perRow)
        for(group in items.chunked(count)) full(line().apply {
            for(i in 0 until count) addView(group.getOrNull(i) ?: Space(owner),
                LinearLayout.LayoutParams(0,-1,1f).apply { marginEnd=dp(3) })
        })
    }

    private fun drawCards() {
        if(tab==Tab.STORAGE || tab==Tab.HUNTS) { drawLinks(); return }
        val items=visible()
        cards.removeAllViews()
        drawLinks()
        if(inspecting) {
            val item=linked(selected)
            if(item!=null) {
                showDetail(item,items)
                return
            }
            leaveCard()
            rebuild()
            return
        }
        val move=swapping?.takeIf { key -> tab==Tab.PACK && items.any { it.key==key } }
        swapping=move
        if(move!=null) cards.full(button("Moving ${linked(move)?.name} · Cancel",true) {
            swapping=null; drawCards()
        })
        val current=items.firstOrNull { it.key==selected } ?: items.firstOrNull()
        if(items.isEmpty()) cards.full(button("No matches · Clear filters") {
            pinnedOnly=false
            shelf=PackShelf.ALL
            if(tab==Tab.CRAFT) {query=""; readyOnly=false}
            if(tab==Tab.GEAR) {
                selectedSlot=null
                gearFilter=NightGearFilter.ALL
            }
            rebuild()
        })
        cards.full(grid(items.map { tile ->
            val chosen=current?.key==tile.key
            val wearing=tile.kit?.let { book?.equipped(it) }==true || tile.tile==tool
            val pinned=tile.key in pins
            val quantity=if(tilesOnly(tile)) tile.subtitle else ""
            val caption=when {
                wearing && tile.tile!=null -> "In hand"
                wearing -> tile.subtitle
                tile.recipe!=null -> tile.subtitle
                pinned -> "Pinned"
                tile.kit?.packed==true -> tile.subtitle
                tile.ready -> "Ready"
                tile.kit!=null -> "Locked"
                else -> ""
            }
            val label=if(quantity.isNotEmpty()) tile.name+" "+quantity else tile.name
            val tone=if(chosen) golden else if(wearing) teal else white
            button(label,chosen) {
                if(move==null) openCard(tile)
                else { swapCards(move,tile.key); swapping=null; drawCards() }
            }.apply {
                setOnLongClickListener { it.isAttachedToWindow && startLinkDrag(it,tile.key,tab==Tab.PACK) }
                if(tab==Tab.PACK) setOnDragListener { target,event ->
                    val token=dragging
                    if(token==null || !token.fromGrid) false
                    else dropTarget(-1,target,event,tile.key)
                }
                text=if(caption.isNotBlank() && caption!=label) "$label\n$caption" else label
                textSize=13f
                background=VesperSurface(owner,when {
                    chosen -> VesperSurface.Kind.ACTION
                    wearing -> VesperSurface.Kind.CURRENT
                    else -> VesperSurface.Kind.PAGE
                })
                setTextColor(tone)
                setPadding(dp(3),dp(8),dp(3),dp(8))
                setCompoundDrawables(null,icons.badge(tile.art,dp(31)),null,null)
                compoundDrawablePadding=dp(2)
                contentDescription="${tile.name}, ${tile.subtitle}"+
                    (if(wearing) ", equipped" else "")+(if(pinned) ", pinned" else "")+
                    (if(move!=null) ", swap here" else "")
            }
        },columns))
        if(tab==Tab.GEAR && !hasBook && current!=null) cards.full(text(current.description,white))
        showDetail(current)
    }

    private fun tilesOnly(item:Item)=item.tile!=null && item.tile!=Tile.AIR

    // A link is a local address into this paused snapshot, never a copied stack.
    // Re-resolve on every open. A kit link in Classic cannot reveal or activate any gear.
    private fun linked(key:String?):Item? {
        if(key==null) return null
        for(t in listOf(Tile.AIR,Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN))
            if(key=="stock.$t") return material(t)
        for(r in stock.recipes) if(key=="plan.${r.plan.key}") return formula(r)
        val source=book ?: return null
        return source.patterns.firstOrNull { key=="kit.${it.id}" }?.let { pattern(it,source) }
    }

    private fun saveLinks() {
        prefs.edit().putString("links",links.encode()).apply()
        assigning=null
        showLinks=links.any
    }

    private fun assignLink(index:Int,key:String):Boolean {
        if(!window.isShowing || !root.isAttachedToWindow) return false
        val source=linked(key) ?: return false
        if(!links.assign(index,source.key)) return false
        saveLinks()
        root.announceForAccessibility("${source.name} linked to slot ${index+1}")
        return true
    }

    private fun hideKeyboard() {
        owner.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(root.windowToken,0)
        root.requestFocus()
    }

    private fun leaveCard() {
        studyId=0
        studyStep=0
        studyLeaf=0
        leaf=null
        skillScroll=null
        loadout=-1
        previewSerial++
        hideKeyboard()
        batch?.cancel()
        batch=null
        swapping=null
        assigning=null
        inspecting=false
        comparing=false
    }

    private fun openCard(item:Item,saveScroll:Boolean=true,fit:Boolean=tab==Tab.GEAR,initial:Int=1) {
        if(!window.isShowing) return
        if(saveScroll && !inspecting) returnScroll=body.scrollY
        leaveCard()
        selected=item.key
        prefs.edit().putString("selected_$tab",item.key).apply()
        inspecting=true
        comparing=fit && item.kit!=null
        batch=NightBatch.from(item.recipe,initial)
        if(compact) showLinks=false
        rebuild()
    }

    private fun returnToList(move:String?=null) {
        val at=skillScroll
        leaveCard()
        if(move==null && at!=null) {
            leaf=Leaf.SPELLS
            rebuild()
            body.post { if(window.isShowing && leaf==Leaf.SPELLS)body.scrollTo(0,at) }
            return
        }
        swapping=move
        rebuild()
        val from=tab
        body.post { if(window.isShowing && tab==from && !inspecting) body.scrollTo(0,returnScroll) }
    }

    private fun swapCards(a:String,b:String):Boolean {
        if(tab!=Tab.PACK || inspecting || !window.isShowing || !root.isAttachedToWindow) return false
        if(!arrangement.swap(a,b,visible().map { it.key })) return false
        order=3
        selected=a
        prefs.edit().putString("pack_order",arrangement.encode()).putInt("sort",order)
            .putString("selected_$tab",a).apply()
        root.announceForAccessibility("Moved ${linked(a)?.name} · Custom order")
        // Finish drag dispatch before detaching any of its targets.
        root.post { if(window.isShowing && tab==Tab.PACK && !inspecting) {
            val y=body.scrollY
            rebuild()
            body.scrollTo(0,y)
        } }
        return true
    }

    private fun inspect(item:Item,initial:Int=1) {
        leaveCard()
        query=""
        readyOnly=false
        selectedSlot=null
        gearFilter=NightGearFilter.ALL
        tab=if(item.tile!=null || item.kit?.packed==true) Tab.PACK else Tab.CRAFT
        shelf=PackShelf.ALL
        pinnedOnly=false
        returnScroll=0
        openCard(item,false,initial=initial)
    }

    private fun startLinkDrag(view:View,key:String,fromGrid:Boolean=false):Boolean {
        if(dragging!=null || !window.isShowing) return true
        val card=linked(key) ?: return true
        assigning=null
        val canFit=split && !inspecting && page?.dead!=true && card.kit?.let { book?.fitSlot(it) }!=null
        if(!canFit && shortcuts.visibility!=View.VISIBLE && (!fromGrid || !compact)) {
            showLinks=true
            drawLinks()
        }
        val draft=LocalCard(key,fromGrid,card.kit)
        dragging=draft
        // No global flags, ClipData, URIs or item payload. Only this dialog owns the token.
        val began=try {
            view.isAttachedToWindow && view.startDragAndDrop(null,View.DragShadowBuilder(view),draft,0)
        } catch(_:IllegalStateException) { false }
        if(!began) {
            dragging=null
            assigning=key
            drawLinks()
        }
        return true
    }

    private fun dropTarget(index:Int,target:View,event:DragEvent,swapWith:String?=null,
                           slot:WornSlot?=null):Boolean {
        if(event.action==DragEvent.ACTION_DRAG_ENDED) target.isPressed=false
        val draft=dragging ?: return false
        if(event.localState!==draft) return false
        if(slot!=null && (inspecting || page?.dead==true ||
            draft.pattern?.let { book?.fitSlot(it) }!=slot)) return false
        when(event.action) {
            DragEvent.ACTION_DRAG_ENTERED -> target.isPressed=true
            DragEvent.ACTION_DRAG_EXITED -> target.isPressed=false
            DragEvent.ACTION_DROP -> {
                target.isPressed=false
                if(slot!=null) {
                    // Preview only after drag dispatch. An old token cannot
                    // act on a changed book, destination or closed dialog.
                    val source=book ?: return false
                    val from=tab
                    root.post {
                        if(window.isShowing && root.isAttachedToWindow && !inspecting &&
                            book===source && tab==from) {
                            val item=linked(draft.key)
                            if(item!=null && item.kit===draft.pattern) {
                                openCard(item,fit=true)
                                root.announceForAccessibility("Previewing ${item.name} · ${slot.title}")
                            }
                        }
                    }
                    return true
                }
                return if(swapWith!=null) draft.fromGrid && swapCards(draft.key,swapWith)
                    else assignLink(index,draft.key)
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                dragging=null
                showLinks=links.any
                val wasInspecting=inspecting
                root.post { if(window.isShowing && inspecting==wasInspecting) drawCards() }
            }
        }
        return true
    }

    private fun drawLinks() {
        if(dragging!=null) return
        shortcuts.removeAllViews()
        val pending=linked(assigning)
        shortcuts.visibility=if(showLinks || pending!=null) View.VISIBLE else View.GONE
        if(shortcuts.visibility!=View.VISIBLE) return
        for(index in 0..2) {
            val item=linked(links[index])
            val position=index+1
            val label=if(pending!=null) "Set $position" else if(item!=null) "$position" else "$position +"
            val chip=button(label,pending!=null) {
                if(pending!=null) {
                    if(assignLink(index,pending.key)) drawCards()
                } else if(item!=null) inspect(item)
                else Toast.makeText(owner,"Choose a card and tap Link, or drag it here.",Toast.LENGTH_SHORT).show()
            }.apply {
                setPadding(dp(3),0,dp(3),0)
                val current=item?.name ?: if(links[index]==null) "Empty" else "Unavailable here"
                contentDescription=if(pending==null) "Shortcut $position, $current"
                    else "Link ${pending.name} to shortcut $position, $current"
                tooltipText=contentDescription
                if(item!=null) {
                    setCompoundDrawablesRelative(icons.badge(item.art,dp(22)),null,null,null)
                    setOnLongClickListener { startLinkDrag(it,item.key) }
                }
                setOnDragListener { target,event -> dropTarget(index,target,event) }
            }
            if(stackActions) shortcuts.addView(chip) else shortcuts.share(chip)
        }
        shortcuts.addView(button(if(pending!=null) "Cancel" else "Hide") {
            assigning=null
            showLinks=false
            drawLinks()
        })
    }

    private fun supplies(panel:RootsPanel):String {
        val coins=(panel.p[12].toLong() shl 32) or (panel.p[11].toLong() and 0xffffffffL)
        return "${panel.p[8]} wood · $coins copper"
    }

    private fun drawHero() {
        heroColumn.removeAllViews()
        val showcase=page!=null && page.worn!=0 && !page.dead
        heroColumn.full((if(stackPortrait) stack() else line()).apply {
            gravity=Gravity.CENTER_VERTICAL
            addView(HeroPreview(owner,base,still=true).apply { show(hero); showKit(page) },
                LinearLayout.LayoutParams(dp(if(showcase)94 else 65),dp(if(showcase)104 else 84)))
            val stats=stack().apply {
                full(text(hero?.name ?: "Surveyor",golden,16f,true))
                if(page!=null) {
                    full(text("Life ${page.p[7]}/100",teal))
                    if(showcase) {
                        val hand=NightPortrait.hand(page.worn)
                        if(hand>0) full(text(kitItemName(hand),golden,14f,true))
                        if(NightPortrait.emptyBow(page.worn)) full(text("Load arrows in Quiver",0xffff9e89.toInt()))
                    }
                    full(text(supplies(page),white,13f))
                } else full(text("In hand · "+material(tool).name,teal))
            }
            if(stackPortrait) full(stats) else share(stats)
        })
        if(page!=null && page.dead && page.page==3) {
            val retired=page.p[27] and 64!=0
            val note=when {
                (3..6).any { page.p[it]==168 } -> "This Hero is retired. New scout continues the world with the Surveyor."
                (3..6).any { page.p[it]==160 } -> "Choose Respawn in Market. Your lost pack stays in the world."
                retired -> "This Hero is retired. Check Market for succession."
                else -> "Check Market for recovery."
            }
            heroColumn.full(text(note,golden))
            heroColumn.full(button("Return to Market"){window.dismiss()})
        }
        val source=book
        if(source==null) {
            if(hasBook) heroColumn.full(text(if(bookRead) "Inspect equipment in Kit." else "Reading equipment…"))
            else if(page?.dead!=true) drawToolRoute(heroColumn)
            return
        }
        val slots=WornSlot.entries.map { slot ->
            val worn=source.worn(slot)
            val locked=slot==WornSlot.SHIELD && source.reserveOffhand()
            val note=worn?.name ?: if(locked) "Both hands" else "Empty"
            button(slot.title,tab==Tab.GEAR && slot==selectedSlot) {
                tab=Tab.GEAR
                shelf=PackShelf.ALL
                selectedSlot=slot
                gearFilter=NightGearFilter.ALL
                selected="kit."+(worn ?: source.options(slot).first()).id
                rebuild()
            }.apply {
                textSize=13f
                setPadding(dp(2),dp(6),dp(2),dp(6))
                val tone=when { isSelected -> golden; worn!=null -> teal; else -> lilac }
                setTextColor(tone)
                val badge=icons.badge(worn?.id ?: slot.patterns.first(),dp(25))
                if(worn==null) badge.alpha=80
                setCompoundDrawables(null,badge,null,null)
                text=if(worn!=null || locked) "${slot.title}\n$note" else slot.title
                contentDescription="${slot.title}, $note. Browse slot"
                setOnDragListener { target,event ->
                    val accepted=dropTarget(-1,target,event,slot=slot)
                    if(event.action==DragEvent.ACTION_DRAG_STARTED && accepted) setTextColor(golden)
                    if(event.action==DragEvent.ACTION_DRAG_ENDED) setTextColor(tone)
                    accepted
                }
            }
        }
        heroColumn.full(grid(slots,slotColumns))
        if(tab==Tab.GEAR)heroColumn.full(text(if(split)"Drag gear to a slot or tap a card to compare."
            else "Tap a slot to view matching gear.",teal,13f))
    }

    /** Classic has no Kit page. Use that space for a real, reachable
     * Workshop upgrade, then the refill recipe after the pick is owned. */
    private fun drawToolRoute(parent:LinearLayout) {
        val upgraded=stock.equippedPick==BackpackCatalog.Tool.MOSSBOUND_PICK
        val goal=if(upgraded) BackpackCatalog.Plan.KINDLE_LUMEN else BackpackCatalog.Plan.MOSSBOUND_PICK
        val recipe=stock.formula(goal.key) ?: return
        val item=formula(recipe)
        parent.full(stack().apply {
            setPadding(dp(6),dp(4),dp(6),dp(6))
            background=VesperSurface(owner,VesperSurface.Kind.PAGE)
            val heading=if(upgraded) "Refill · ${item.name}" else "Upgrade · ${item.name}"
            full(button(heading,item.ready){ inspect(item) }.apply {
                gravity=Gravity.START or Gravity.CENTER_VERTICAL
                compoundDrawablePadding=dp(6)
                setCompoundDrawablesRelative(icons.badge(item.art,dp(26)),null,null,null)
                contentDescription="$heading. ${item.subtitle}. View recipe."
            })
            full(text(if(upgraded) "Keep a starting Lumen to kindle more."
                else "Mine Earth, Stone and Lumen faster.",white))
            for(cost in recipe.ingredients) {
                val caption="${title(cost.tile)}   ${cost.held} / ${cost.required}"
                full(text(caption,if(cost.missing>0) golden else teal,14f,true).apply {
                    compoundDrawablePadding=dp(6)
                    setCompoundDrawablesRelative(icons.badge(nightToolArt(cost.tile),dp(18)),null,null,null)
                    contentDescription="${title(cost.tile)}, ${cost.held} held, ${cost.required} needed"
                })
            }
            if(item.ready || recipe.status==BackpackCatalog.Status.OUTPUT_STACK_FULL)
                full(text(item.subtitle,teal))
            stoneShortcut(this,recipe)
        })
    }

    private fun stoneShortcut(parent:LinearLayout,recipe:BackpackCatalog.Formula) {
        val step=NightPress.forGoal(stock,recipe) ?: return
        if(step.amount>0 && onMake!=null && page?.dead!=true) {
            parent.full(button("Preview ${step.amount} Stone · ${step.spend} Earth") {
                inspect(formula(step.recipe),step.amount)
            })
        }
        if(step.shortEarth>0) parent.full(text(
            "Gather ${step.shortEarth} more Earth to press ${step.missing} Stone.",lilac))
    }

    /** Follow the first missing ingredient or station reported by Kit. Going
     * there never spends stock or makes the selected pattern automatically. */
    private fun supplyRoute(source:NightEquipment,row:KitListing) {
        val route=road ?: return
        if(!canVisit || row.available || row.packed && row.id !in WornSlot.AMMO.patterns)return
        fun work(label:String,index:Int) {
            if(index < (page?.tabCount ?: 0))detail.full(button(label){onRoad(route.session,index)})
        }
        fun station(id:Int) {
            val target=source.patterns.firstOrNull { it.id==id && it!==row } ?: return
            detail.full(badgeButton("Kit · "+target.name,id) { if(source===book)choosePattern(id) })
        }
        when(source.requirementCode(row)) {
            1 -> work("Gather timber · Grove",1)
            2 -> {
                work("Mine stone · Dig",2)
                stock.formula(BackpackCatalog.Plan.PRESS_STONE.key)?.let { recipe ->
                    detail.full(button("Press earth into stone"){inspect(formula(recipe))})
                }
            }
            3,5,6,14 -> work("Gather supplies · Dig",2)
            4 -> detail.full(button("Check lamp prices"){openLeaf(Leaf.SHOP)})
            7 -> work("Tool upgrades · River",4)
            10 -> station(12)
            11 -> detail.full(button("Hunt guide"){showHuntPage()})
            13 -> {
                val hunt=guide.missingHunt(row.id)
                val other=guide.alternative(row.id)
                when {
                    other!=0 -> {
                        detail.full(text(guide.directions(HuntNotes.routes[dawnHunt(row.id)-1]),white))
                        station(other)
                    }
                    hunt!=null -> detail.full(button("Find "+hunt.title){showHuntPage(id=hunt.id)})
                    else -> {
                        station(17)
                        if(row.id==22)station(18)
                        if(row.id==23)station(19)
                    }
                }
            }
            12 -> station(20)
            15 -> if(row.id==27 || row.id==28) {
                val hunt=HuntNotes.routes.first { it.id==row.id-26 }
                detail.full(button("Find "+hunt.title){showHuntPage(id=hunt.id)})
            }
        }
    }

    private fun showDetail(item:Item?,items:List<Item> = emptyList()) {
        detail.removeAllViews()
        detail.visibility=if(item==null) View.GONE else View.VISIBLE
        if(item==null) return
        detail.setPadding(dp(7),dp(5),dp(7),dp(4))
        detail.background=VesperSurface(owner,VesperSurface.Kind.PAGE)
        val subtitle=if(tilesOnly(item)) "${item.amount}/${Sandbox.MAX_EDITS}" else item.subtitle
        if(!inspecting) {
            detail.full(button("${item.name} · $subtitle · Details",true){openCard(item)})
            return
        }
        detail.full(rail(line().apply {
            addView(button("Back"){ returnToList() })
            val at=items.indexOfFirst { it.key==item.key }
            if(at>=0 && items.size>1) {
                addView(button("‹"){openCard(items[(at+items.size-1)%items.size],fit=comparing || tab==Tab.GEAR)}
                    .apply {contentDescription="Previous item"})
                addView(text("${at+1} / ${items.size}",teal))
                addView(button("›"){openCard(items[(at+1)%items.size],fit=comparing || tab==Tab.GEAR)}
                    .apply {contentDescription="Next item"})
            }
        }))
        detail.full(text("${item.name} · $subtitle",golden,16f,true).apply {
            setCompoundDrawablesRelative(icons.badge(item.art,dp(28)),null,null,null)
            compoundDrawablePadding=dp(7)
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
        val draft=batch?.takeIf { it.formula==item.recipe }
        val source=book
        val row=item.kit
        val fit=if(row!=null && page?.dead!=true) source?.compare(row) else null
        if(fit!=null) detail.full(button(if(comparing) "Item details" else "Compare · ${fit.slot.title}",comparing) {
            if(selected==item.key && source===book) {
                comparing=!comparing
                drawCards()
                body.scrollTo(0,0)
                root.announceForAccessibility(if(comparing) "Preview · ${item.name}" else "Details · ${item.name}")
            }
        })
        if(draft!=null && onMake!=null && page?.dead!=true) {
            drawBatch(item,draft)
        } else if(fit!=null && comparing && source!=null && row!=null) {
            showComparison(fit)
            if(fit.owned)offerFitting(source,row,fit)
            if(!fit.owned) {
                detail.full(text(row.cost,white))
                val reason=source.requirement(row)
                if(reason.isNotBlank()) detail.full(text(reason,teal))
            }
        } else detail.full(text(item.description,white))
        if(source!=null && row!=null)supplyRoute(source,row)
        if(item.tile==Tile.AIR && page?.dead!=true) drawToolRoute(detail)
        if(item.recipe?.status==BackpackCatalog.Status.NEEDS_INGREDIENTS) {
            for(cost in item.recipe.ingredients.filter { it.missing>0 }) {
                val name=title(cost.tile)
                val hint=when(cost.tile) {
                    Tile.STONE -> "Mine stone or press Earth"
                    Tile.LUMEN -> if(page==null) "Mine Lumen on an exposed cave face"
                        else "Carry one light from ore or Market"
                    Tile.MOSS -> "Gather moss from green surface tiles"
                    Tile.EARTH -> if(page==null) "Mine soil below surface moss" else "Mine soil or visit Market"
                    else -> continue
                }
                detail.full(text("+${cost.missing} $name  ·  $hint",teal))
            }
            stoneShortcut(detail,item.recipe)
        }
        val actions=line()
        actions.apply {
            val tile=item.tile
            val kit=item.kit
            val recipe=item.recipe
            when {
                tile!=null -> {
                    val name=if(tile==Tile.AIR) "Equip pick" else "Equip ${item.name.lowercase()}"
                    addView(button(name,true) { onEquip(tile) })
                    if(tile!=Tile.AIR) addView(button("Uses"){
                        leaveCard()
                        tab=Tab.CRAFT
                        query=title(tile)
                        shelf=PackShelf.ALL
                        readyOnly=false
                        pinnedOnly=false
                        selected=null
                        rebuild()
                    })
                }
                kit!=null -> addView(button("Open in Kit",true){ choosePattern(kit.id) })
                recipe!=null -> addView(button("View recipe",draft==null){ onRecipe(recipe.plan) })
            }
            val pinned=item.key in pins
            addView(button(if(pinned) "Unpin" else "Pin",pinned) {
                if(pinned) pins.remove(item.key) else pins.add(item.key)
                prefs.edit().putStringSet("pins",pins.toSet()).apply()
                drawCards()
            })
            val index=(0..2).firstOrNull { links[it]==item.key }
            addView(button("Link"){ assigning=item.key; drawLinks() })
            if(tab==Tab.PACK && items.size>1 && items.any { it.key==item.key })
                addView(button("Swap"){ returnToList(item.key) })
            if(index!=null) addView(button("Unlink"){
                links.clear(index)
                saveLinks()
                drawCards()
            })
        }
        detail.full(wrapActions(actions))
        if(row!=null) Fieldnotes.forItem(row.id)?.let { offerStudy(item,row,it) }
    }

    /** Keep the learning panel after the actual inventory actions. Opening a
     * page neither requests a new Rust quote nor invalidates a live fitting. */
    private fun offerStudy(item:Item,row:KitListing,first:Technique) {
        val lessons=Fieldnotes.lessons(row.id)
        var lesson=lessons.getOrNull(if(studyId==row.id)studyLeaf else 0) ?: first
        val card=stack()
        val toggle=button("Study · ${lesson.name}") {}
        val panel=stack().apply {
            background=VesperSurface(owner,VesperSurface.Kind.PORTRAIT)
            setPadding(dp(4),dp(5),dp(4),dp(6))
        }
        fun live()=inspecting && selected==item.key && window.isShowing && card.isAttachedToWindow
        fun reveal() {
            card.post {
                if(!live())return@post
                val height=minOf(card.height,body.height-body.paddingTop-body.paddingBottom)
                if(height>0)card.requestRectangleOnScreen(android.graphics.Rect(0,0,card.width,height),true)
            }
        }
        fun display(open:Boolean) {
            toggle.text=if(open)"Close · ${lesson.name}" else "Study · ${lesson.name}"
            toggle.contentDescription=if(open)"Close technique" else "Study ${row.name}"
            toggle.isSelected=open
            panel.removeAllViews()
            panel.visibility=if(open)View.VISIBLE else View.GONE
            if(!open)return
            val plate=TechniquePlate(owner,hero).apply {
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            val instruction=text("",white,14f).apply {
                setPadding(dp(8),dp(4),dp(8),dp(6))
                accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
            }
            val steps=line()
            fun select(beat:Int) {
                studyStep=beat
                plate.show(row.id,lesson.frames,beat)
                for(i in 0..2) {
                    val b=steps.getChildAt(i) as Button
                    val active=i==beat
                    b.isSelected=active
                    b.setTextColor(if(active)golden else lilac)
                    b.background=VesperSurface(owner,if(active)VesperSurface.Kind.CURRENT else VesperSurface.Kind.KEY)
                    b.text=if(active)"◆ ${i+1}" else "${i+1}"
                }
                instruction.text=lesson.steps[beat]
            }
            repeat(3) { i ->
                steps.share(button("${i+1}") {
                    if(live() && studyId==row.id && i!=studyStep) {
                        select(i)
                        reveal()
                    }
                }.apply {
                    contentDescription="Technique step ${i+1} of 3"
                    setPadding(dp(2),dp(2),dp(2),dp(2))
                })
            }
            panel.addView(plate,LinearLayout.LayoutParams(-1,dp(92)))
            if(panelSpace<dp(162)) {
                for(i in 0..2)steps.getChildAt(i).layoutParams=LinearLayout.LayoutParams(dp(50),-2)
                panel.full(rail(steps))
            } else panel.full(steps)
            panel.full(instruction)
            if(lessons.size>1) {
                val next=button("") {}
                fun labelNext() {
                    val title=lessons[(studyLeaf+1)%lessons.size].name
                    next.text="Next · $title"
                    next.contentDescription="Study $title"
                }
                labelNext()
                // Keep the same plate and focused button through a page turn.
                // The image worker draws all lessons in one pass.
                next.setOnClickListener {
                    if(live() && studyId==row.id && next.isAttachedToWindow) {
                        studyLeaf=(studyLeaf+1)%lessons.size
                        lesson=lessons[studyLeaf]
                        toggle.text="Close · ${lesson.name}"
                        labelNext()
                        select(0)
                        reveal()
                    }
                }
                panel.full(next)
            }
            select(studyStep)
        }
        card.full(toggle)
        card.full(panel)
        detail.full(card)
        display(studyId==row.id)
        toggle.setOnClickListener {
            if(live()) {
                studyId=if(studyId==row.id)0 else row.id
                studyStep=0
                studyLeaf=0
                lesson=first
                display(studyId!=0)
                if(studyId!=0)reveal()
            }
        }
    }

    private fun showComparison(fit:PackComparison) {
        fun side(label:String,look:PackLook,color:Int)=stack().apply {
            background=VesperSurface(owner,if(color==teal)VesperSurface.Kind.CURRENT else VesperSurface.Kind.PAGE)
            setPadding(dp(4),dp(5),dp(4),dp(5))
            full(text(label,color,14f,true))
            if(base!=null) addView(HeroPreview(owner,base,still=true).apply {
                background=VesperSurface(owner,VesperSurface.Kind.PORTRAIT)
                show(hero)
                showFitting(look)
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },LinearLayout.LayoutParams(-1,dp(if(compact)82 else 96)))
            full(text(look.item?.name ?: "${fit.slot.title} empty",white,15f,true))
            if(look.effect.isNotBlank()) full(text(look.effect,white))
            if(look.detail.isNotBlank()) full(text(look.detail,color))
        }
        val before=side("Current",fit.now,lilac)
        val after=side(fit.heading,fit.preview,teal)
        if(panelSpace < dp(252)*owner.resources.configuration.fontScale) {
            detail.full(before)
            detail.full(after)
        } else detail.full(line().apply { share(before); share(after) })
        if(fit.displaced.isNotEmpty()) detail.full(text("Would stow "+fit.displaced.joinToString(" and "),golden))
    }

    /** Submit only a new, owned and internally complete outfit. Even one
     * change takes the normal Rust preview path. Never reuse a result after
     * changing items, folding the phone or receiving a newer catalogue. */
    private fun offerFitting(source:NightEquipment,row:KitListing,fit:PackComparison) {
        val mask=source.quickFit(row)
        if(mask==null || outfitKey.isEmpty() || !NightLoadouts.available(page,road?.duel==true)) {
            if(source.isBow(row) && !fit.stowing && source.worn(WornSlot.AMMO)==null)
                detail.full(button("Choose arrows"){
                    leaveCard()
                    tab=Tab.GEAR
                    selectedSlot=WornSlot.AMMO
                    shelf=PackShelf.ALL
                    gearFilter=NightGearFilter.ALL
                    rebuild()
                })
            detail.full(text("Use Kit for this change.",teal))
            return
        }
        val revision=fitRevision
        val serial=++previewSerial
        val preview=text("Checking fit…",teal,14f,true).apply {
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        fun current()=serial==previewSerial && comparing && inspecting && revision==fitRevision &&
            book===source && selected=="kit.${row.id}" && window.isShowing && leaf==null
        val verb=when {
            fit.stowing -> "Stow"
            fit.slot==WornSlot.AMMO -> "Load"
            else -> "Equip"
        }
        var accepted=false
        val apply=button("$verb ${row.name}",true) {
            if(current() && accepted) {
                accepted=false
                previewSerial++
                applyFit(mask)
            }
        }.apply { isEnabled=false }
        detail.full(preview)
        detail.full(apply)
        previewFit(mask) { report ->
            if(current()) {
                val stats=NightLoadouts(source).stats(mask,revision,report)
                preview.text=stats ?: "Kit changed or unavailable. Reopen Gear."
                accepted=stats!=null
                apply.isEnabled=accepted
            }
        }
    }

    private fun drawBatch(item:Item,draft:NightBatch) {
        draft.cancel()
        val quote=text("",white).apply { accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE }
        val prompt=stack()
        val quantity=text("",teal,15f,true)
        val row=line().apply { gravity=Gravity.CENTER_VERTICAL }
        val less=button("−") {}.apply { contentDescription="Decrease quantity" }
        val more=button("+") {}.apply { contentDescription="Increase quantity" }
        val one=button("One") {}
        val max=button("Max") {}.apply { contentDescription="Set maximum quantity" }
        fun refresh() {
            prompt.removeAllViews()
            quote.text=draft.details()
            quantity.text="Batch · ${draft.amount} / ${draft.max}"
            less.isEnabled=draft.amount>1
            one.isEnabled=less.isEnabled
            more.isEnabled=draft.amount<draft.max
            max.isEnabled=more.isEnabled
            for(control in listOf(less,one,more,max)) control.setTextColor(if(control.isEnabled)white else lilac)
        }
        fun Button.step(value:()->Int) {
            setOnClickListener {
                if(window.isShowing && batch===draft && draft.set(value())) {
                    refresh()
                    if(!isEnabled && !isInTouchMode)
                        (if(more.isEnabled) more else less).requestFocus()
                }
            }
        }
        less.step { draft.amount-1 }
        more.step { draft.amount+1 }
        one.step { 1 }
        max.step { draft.max }
        if(draft.max>1) {
            row.addView(less)
            row.addView(more)
            row.addView(one)
            row.addView(max)
        }
        val review=button("Review",true) {
            if(batch!==draft || selected!=item.key) return@button
            val token=draft.review() ?: return@button
            prompt.removeAllViews()
            prompt.full(text("Confirm · ${item.name} ×${token.amount}",golden,15f,true).apply {
                setCompoundDrawablesRelative(icons.badge(item.art,dp(28)),null,null,null)
                compoundDrawablePadding=dp(7)
                accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
            })
            prompt.full(text(draft.details(),white))
            val confirm=line()
            confirm.apply {
                addView(button("Cancel") { draft.cancel(); prompt.removeAllViews() })
                addView(button("Make ×${token.amount}",true) {
                    val send=onMake
                    if(send!=null && batch===draft && selected==item.key && draft.take(token))
                        send(token.plan,token.amount)
                })
            }
            prompt.full(wrapActions(confirm))
            prompt.post {
                if(window.isShowing && batch===draft && prompt.childCount>0)
                    body.smoothScrollTo(0,(detail.top+prompt.top-dp(4)).coerceAtLeast(0))
            }
        }
        detail.full(quote)
        refresh()
        if(draft.max>1) detail.full(quantity)
        row.addView(review)
        detail.full(wrapActions(row))
        detail.full(prompt)
    }
}
