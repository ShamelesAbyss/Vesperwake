// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Tile

/** One paused read, never a second inventory. A shortage is a display
 * subtraction only. Only the source page or Workshop may mark a row ready. */
internal data class CodexCost(val name:String,val held:Long?,val required:Int) {
    val missing get()=held?.let { (required-it).coerceAtLeast(0) }
    val reading get()="$name   "+(held ?: "unknown")+" / $required"+when(missing) {
        null -> "  ·  Check stock"
        0L -> "  ·  Enough"
        else -> "  ·  Need $missing"
    }
}

internal class CodexEntry(
    val key:String,val name:String,val badge:Int,val station:String,val ready:Boolean,
    val status:String,val effect:String,val costs:List<CodexCost>,val notes:List<String>,
    val paths:List<String> = emptyList(),val complete:Boolean=false
) {
    private val words=(listOf(name,station,effect,status)+costs.map { it.name }+notes).joinToString(" ")
    fun matches(query:List<String>)=query.all { words.contains(it,ignoreCase=true) }
    val shortage=costs.filter { (it.missing ?: 0)>0 }.joinToString(", ") { "${it.missing} ${it.name}" }
    val summary get()=if(!ready && !complete && shortage.isNotBlank())"Need $shortage" else status
}

/** Entries exist only when the corresponding app publication exists. */
internal class CodexIndex(stock:BackpackCatalog.Snapshot,kit:NightEquipment?,
                          stores:NightStores?,visit:Boolean,kiln:WayfireKiln?,workshop:Boolean) {
    private val carried=stores?.suppliesAtHand
    private fun tile(tile:Tile)=tile.name.lowercase().replaceFirstChar { it.uppercase() }
    private fun held(name:String,stock:BackpackCatalog.Snapshot):Int?=when(name) {
        "wood" -> carried?.timber
        "stone" -> stock.material(Tile.STONE)?.count
        "moss" -> stock.material(Tile.MOSS)?.count
        "Lumen" -> stock.material(Tile.LUMEN)?.count
        "copper" -> carried?.copperOre
        "iron" -> carried?.iron
        "silver" -> carried?.silver
        "slag" -> carried?.slag
        "crystal" -> carried?.crystal
        "amber" -> carried?.amber
        else -> null
    }

    // Kit supplies the published English cost caption alongside the native
    // gate. Annotate only intact quantity/name pairs, leaving e.g. "Copper
    // pick" as a tool requirement. Never parse a cost to decide eligibility.
    private fun quantities(row:KitListing,stock:BackpackCatalog.Snapshot):List<CodexCost> {
        val parts=row.cost.split(" ")
        if(parts.size%2!=0)return emptyList()
        return parts.chunked(2).map { (count,key) ->
            val required=count.toIntOrNull()?.takeIf { it>0 } ?: return emptyList()
            val name=if(key=="copper")"Copper ore" else key.replaceFirstChar { it.uppercase() }
            CodexCost(name,held(key,stock)?.toLong(),required)
        }
    }

    val entries:List<CodexEntry> = buildList {
        for(formula in stock.recipes) {
            val (name,effect)=when(formula.plan) {
                BackpackCatalog.Plan.PRESS_STONE -> "Press stone" to "Turn loose earth into stone for tools and walls."
                BackpackCatalog.Plan.KINDLE_LUMEN -> "Kindle Lumen" to "Keep a starting Lumen to kindle more."
                BackpackCatalog.Plan.MOSSBOUND_PICK -> "Mossbound pick" to "Mine earth, stone and Lumen faster than the field pick."
            }
            val costs=formula.ingredients.map { CodexCost(tile(it.tile),it.held.toLong(),it.required) }
            val output=formula.outputTile?.let { "${formula.outputQuantity} ${tile(it)} · " }.orEmpty()
            val ready=workshop && formula.status==BackpackCatalog.Status.READY
            val status=when(formula.status) {
                BackpackCatalog.Status.ALREADY_OWNED -> "Owned"
                BackpackCatalog.Status.OUTPUT_STACK_FULL -> "Output stack full"
                BackpackCatalog.Status.NEEDS_INGREDIENTS -> "Gather materials"
                BackpackCatalog.Status.READY -> if(workshop)"Ready · up to ${formula.maxBatch}" else "Workshop unavailable"
            }
            add(CodexEntry("plan.${formula.plan.key}",name,formula.outputTile?.let { nightToolArt(it) } ?: MOSSBOUND_BADGE,
                "Workshop",ready,status,output+effect,costs,emptyList(),when(formula.plan) {
                    BackpackCatalog.Plan.PRESS_STONE -> listOf("plan.mossbound-pick","plan.kindle-lumen")
                    else -> listOf("plan.press-stone")
                },formula.status==BackpackCatalog.Status.ALREADY_OWNED))
        }
        if(!visit)return@buildList
        if(carried?.river!=null && carried.tier!=null) {
            for(level in 1..2) {
                val flint=level==1
                val ready=carried.river==if(flint)NightStores.RiverOffer.FLINT else NightStores.RiverOffer.COPPER
                val status=when {
                    carried.tier>=level -> "Tool tier reached"
                    ready -> "Ready at River"
                    else -> "Check the River action"
                }
                val ore=if(flint)CodexCost("Flint",carried.flint?.toLong(),2)
                    else CodexCost("Copper ore",carried.copperOre?.toLong(),3)
                add(CodexEntry("river.$level",if(flint)"Flint knife" else "Copper pick",if(flint)14 else 0,"River",
                    ready,status,if(flint)"Unlock copper mining." else "Unlock iron mining and deep prospecting.",
                    listOf(ore,CodexCost("Stone",stock.material(Tile.STONE)?.count?.toLong(),level)),
                    listOf("Tool tier ${carried.tier} · Upgrade to $level on the River tab."),
                    if(flint)listOf("river.2","kit.13") else listOf("river.1","kit.15","kit.17"),carried.tier>=level))
            }
        }
        if(kit!=null)for(row in kit.patterns) {
            val id=row.id
            val field=id in 13..16 || id>=26
            val station=when {
                field -> "Field bench"
                id in 21..25 -> "Dawn Forge"
                else -> "Kit"
            }
            val reason=kit.requirementCode(row)
            val notes=mutableListOf<String>()
            val paths=linkedSetOf<String>()
            val costs=quantities(row,stock)
            if(costs.isEmpty())notes.add(row.cost)
            if(field)paths.add("kit.12")
            if(id in 17..25)notes.add("Ascension · Win six distinct hunts.")
            if(id in 21..25)paths.add("kit.20")
            if(id in 20..25)paths.add("kit.17")
            if(id==22)paths.add("kit.18")
            if(id==23)paths.add("kit.19")
            if(id==12)paths.addAll(listOf("kit.13","kit.15","kit.26"))
            if(id==20)paths.addAll(listOf("kit.21","kit.22","kit.23"))
            val tier=when(id) { 13,14,28->1;15,17,26->2;else->0 }
            if(tier!=0) {
                val tool=if(tier==1)"Flint knife" else "Copper pick"
                notes.add("$tool · Tier $tier required, kept after use.")
                paths.add("river.$tier")
            }
            val trophy=when(id) {
                21 -> "Storm Kite"
                22 -> "Hollow Choir · Nullbloom"
                23 -> "Saint of Wax · Gilded Rot"
                24 -> "Pearl Widow"
                25 -> "Kiln Heart"
                27 -> "Reed Regent"
                28 -> "Unstruck Bell"
                else -> null
            }
            if(trophy!=null)notes.add("Hunt reward · $trophy")
            when(id) {
                1 -> notes.add("Keep 3 to 5 tiles away. Thrust straight at a patrol’s amber windup to interrupt it, or catch a hunt plate while it is exposed.")
                13 -> notes.add("Face the incoming bolt and slash just before it lands. A reflection readies a riposte. In a hunt, cut at the center of the warning, then keep Guard up through impact.")
                26 -> notes.add("Stop a patrol’s amber windup with a twin shot. The skill spends a single arrow.")
            }
            if(costs.any { it.name=="Stone" && (it.missing ?: 0)>0 })paths.add("plan.press-stone")
            if(costs.any { it.name=="Lumen" && (it.missing ?: 0)>0 })paths.add("plan.kindle-lumen")
            if(id in kitBows)paths.addAll(listOf("kit.3","kit.4","kit.5"))
            if(id in 3..5)paths.addAll(listOf("kit.2","kit.26"))
            val gate=kit.requirement(row)
            if(gate.isNotEmpty())notes.add(gate)
            val fit=kit.compare(row)
            if(fit!=null && !fit.stowing) {
                notes.add("Now · "+(fit.now.item?.name ?: "Empty ${fit.slot.title.lowercase()}")+
                    if(fit.now.effect.isBlank())"" else " · "+fit.now.effect)
                if(fit.preview.effect.isNotBlank() && fit.preview.effect!=row.effect)notes.add(fit.preview.effect)
                else if(fit.preview.detail.isNotBlank())notes.add("With ${row.name} · ${fit.preview.detail}")
                if(fit.displaced.isNotEmpty())notes.add("Stows "+fit.displaced.joinToString(", "))
            }
            val status=when {
                row.available -> if(id==17)"Seam in reach" else "Ready"
                reason==9 -> row.state
                gate.isNotBlank() -> gate
                else -> row.state
            }
            add(CodexEntry("kit.$id",row.name,id,station,row.available,status,row.effect,costs,
                notes.distinct(),paths.toList(),reason==9))
        }
        if(kiln!=null)for((i,offer) in kiln.offers.withIndex()) {
            val ready=kiln.access==3 && offer.verb!=0
            val status=if(ready)"Ready" else offer.reason ?: kiln.hint
            add(CodexEntry("kiln.$i",offer.title,offer.badge,"Wayfire kiln",ready,status,offer.effect,
                listOf(CodexCost(offer.material.replaceFirstChar { it.uppercase() },offer.held.toLong(),offer.needed),
                    CodexCost("Copper coins",kiln.coins,offer.fee)),
                listOf(kiln.station,"Wayfires lit · ${kiln.lit} / ${offer.lights}")))
        }
    }
    private val byKey=entries.associateBy { it.key }
    operator fun get(key:String?)=byKey[key]
    val stations=entries.map { it.station }.distinct()
    fun filter(query:String,station:String?,ready:Boolean):List<CodexEntry> {
        val terms=query.take(64).trim().split(Regex("\\s+"))
        return entries.filter { (!ready || it.ready) && (station==null || it.station==station) && it.matches(terms) }
    }
}

/** Lives inside NightPack's existing scroll container. The only durable
 * value is a recipe address. Reopening always resolves it against fresh
 * snapshots and opening a card never issues a craft or equipment verb. */
internal class CraftingCodex(owner:Activity,private val stock:BackpackCatalog.Snapshot):ForgeControls(owner) {
    private val prefs=host.getSharedPreferences("nightpack_display_v1",Context.MODE_PRIVATE)
    private val icons=NightPackIcons(host.resources)
    private var tracked=(prefs.all["codex_goal"] as? String)?.takeIf { it.length in 1..32 }
    private var query=""
    private var station:String?=null
    private var ready=false
    private var detail:String?=null
    private var current=0
    private var generation=0L
    private var showingStations=false
    private val pageSize=6
    fun launchLabel()=if(tracked==null)"Crafting Codex" else "Crafting Codex · Tracking"

    private fun key(title:String,active:Boolean=false,badge:Int?=null,press:()->Unit):Button {
        val serial=generation
        val b=action(title,active) {}
        return b.apply {
            setSingleLine(false)
            ellipsize=null
            setOnClickListener { if(serial==generation && isAttachedToWindow)press() }
            if(badge!=null) {
                gravity=Gravity.CENTER_VERTICAL or Gravity.START
                compoundDrawablePadding=dp(8)
                setCompoundDrawablesRelative(icons.badge(badge,dp(29)),null,null,null)
            }
        }
    }
    private fun LinearLayout.label(value:String,color:Int=ivory,title:Boolean=false) {
        val view=words(value,if(title)16 else 14,color,title)
        if(title)ViewCompat.setAccessibilityHeading(view,true)
        full(view,4)
    }
    fun view(book:NightEquipment?,stores:NightStores?,canVisit:Boolean,kiln:WayfireKiln?,
             workshop:Boolean=true,open:(String)->Unit):View {
        val serial=++generation
        val index=CodexIndex(stock,book,stores,canVisit,kiln,workshop)
        if(index[detail]==null)detail=null
        if(station !in index.stations)station=null
        val root=column()
        val body=column()
        val filters=column()
        val search=edit("Search Crafting Codex","Search",64).apply {
            addOnLayoutChangeListener { _,l,_,r,_,_,_,_,_ ->
                val full="Name, material or station"
                val caption=if(paint.measureText(full)<=r-l-compoundPaddingLeft-compoundPaddingRight)full else "Search"
                if(hint!=caption)hint=caption
            }
        }
        val stationKey=key("All stations") {}
        lateinit var readyKey:android.widget.CheckBox
        val clear=key("×") { search.text.clear();search.requestFocus() }.apply {
            contentDescription="Clear Codex search"
            minWidth=dp(48)
        }
        fun top() {
            host.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(root.windowToken,0)
            search.clearFocus()
            body.post {
                if(root.isAttachedToWindow && generation==serial) {
                    body.requestRectangleOnScreen(android.graphics.Rect(0,0,body.width,dp(48)),true)
                }
            }
        }
        fun track(id:String?) {
            tracked=id
            prefs.edit().putString("codex_goal",id).apply()
            root.announceForAccessibility(index[id]?.let { "Tracking "+it.name } ?: "Tracking cleared")
        }
        fun render() {
            if(serial!=generation)return
            body.removeAllViews()
            filters.visibility=if(detail==null)View.VISIBLE else View.GONE
            stationKey.text=station ?: "All stations"
            fun read(id:String?) {
                detail=id
                showingStations=false
                render()
                top()
            }
            if(showingStations && detail==null) {
                body.label("Filter by station",gold,true)
                for(place in listOf(null)+index.stations)body.full(key(place ?: "All stations",station==place) {
                    station=place
                    current=0
                    read(null)
                }.apply { isSelected=station==place },4)
                return
            }
            val item=index[detail]
            if(item!=null) {
                body.full(key("All recipes") { read(null) })
                body.full(column().apply {
                    background=VesperSurface(host,VesperSurface.Kind.PAGE)
                    setPadding(dp(10),dp(6),dp(10),dp(10))
                    full(words(item.name,18,gold,true).apply {
                        setCompoundDrawablesRelative(icons.badge(item.badge,dp(36)),null,null,null)
                        compoundDrawablePadding=dp(8)
                        ViewCompat.setAccessibilityHeading(this,true)
                    })
                    label(if(item.status.contains(item.station,true))item.status else item.station+" · "+item.status,
                        if(item.ready)mint else gold)
                    label(item.effect)
                    if(item.complete) {
                        label("Pattern · "+item.costs.joinToString(" + ") { "${it.required} ${it.name}" })
                    } else if(item.costs.isNotEmpty()) {
                        label("Carried / required",mint,true)
                        for(cost in item.costs)label(cost.reading,if(cost.missing==0L)ivory else gold)
                    }
                    val next=item.notes.filter { it!=item.status }
                    if(next.isNotEmpty())label("Field notes",mint,true)
                    for(note in next)label(note)
                },6)
                val following=item.key==tracked
                body.full(key(if(following)"Stop tracking" else "Track recipe",following) {
                    track(if(following)null else item.key)
                    render()
                },5)
                val route=when {
                    item.key.startsWith("river.") -> "Open River"
                    item.key.startsWith("kiln.") -> "Open Wayfire kiln"
                    else -> "Review "+item.name
                }
                body.full(key(route,true) { open(item.key) },5)
                val paths=item.paths.mapNotNull { index[it] }
                if(paths.isNotEmpty())body.label("Related recipes",gold,true)
                for(link in paths)body.full(key(link.name+" · "+link.summary,false,link.badge) { read(link.key) },4)
                return
            }
            detail=null
            filters.visibility=View.VISIBLE
            if(tracked!=null) {
                val goal=index[tracked]
                if(goal!=null)body.full(key("Tracking · "+goal.name+"\n"+goal.summary,true,goal.badge){read(goal.key)},4)
                else body.full(key("Tracked recipe unavailable · Clear") { track(null);render() },4)
            }
            val entries=index.filter(query,station,ready)
            val maxPage=(entries.size-1).coerceAtLeast(0)/pageSize
            current=current.coerceIn(0,maxPage)
            if(entries.isEmpty()) {
                body.label("No matching recipes. Try another station or clear the filters.",ivory)
                body.full(key("Reset filters") {
                    query="";station=null;ready=false;current=0
                    search.text.clear()
                    readyKey.isChecked=false
                    read(null)
                },4)
                return
            }
            val start=current*pageSize
            val end=minOf(start+pageSize,entries.size)
            body.label("${start+1}–$end of ${entries.size} recipes",mint,true)
            for(i in start until end) {
                val row=entries[i]
                body.full(key(row.name+" · "+row.station+"\n"+row.summary,false,row.badge) {
                    read(row.key)
                }.apply { if(row.ready)setTextColor(mint) },5)
            }
            if(maxPage>0)body.full(row().apply {
                part(key("Previous") { current--;render();top() }.apply { isEnabled=current>0 })
                part(key("Next") { current++;render();top() }.apply { isEnabled=current<maxPage },gap=6)
            },6)
        }
        stationKey.setOnClickListener {
            if(serial==generation && it.isAttachedToWindow) { showingStations=!showingStations;render();top() }
        }
        filters.full(row().apply {
            part(search)
            addView(clear)
        })
        readyKey=toggle("Craftable now",true,ready) {
            if(serial==generation) {
                ready=it;current=0;showingStations=false;render()
            }
        }
        filters.full(readyKey,5)
        if(index.stations.size>1)filters.full(stationKey,5)
        search.setText(query)
        search.setSelection(query.length)
        search.addTextChangedListener(object:TextWatcher {
            override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int)=Unit
            override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int)=Unit
            override fun afterTextChanged(s:Editable?) {
                if(serial!=generation)return
                query=s?.toString().orEmpty()
                current=0
                showingStations=false
                render()
            }
        })
        root.full(filters)
        root.full(body)
        render()
        return root
    }
}
