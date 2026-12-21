// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputFilter
import android.text.TextWatcher
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile
import kotlin.math.roundToInt

/** The Activity owns this modal's menu gate. A card never spends or equips on inspection.
 * Pattern activation navigates to the live Kit and still needs an explicit Rust action there. */
internal class NightPack(
    private val owner:Activity,
    private val stock:BackpackCatalog.Snapshot,
    private val tool:Tile,
    private val hero:HeroIdentity?,
    gear:Boolean,
    private val road:WaterRoad?,
    private val hasBook:Boolean
) {
    enum class Action { PACK, MAP, JOURNAL, CRAFT }
    var onAction:(Action)->Unit={}
    var onEquip:(Tile)->Unit={}
    var onRecipe:(BackpackCatalog.Plan)->Unit={}
    var onRoad:(Long,Int)->Unit={_,_->}

    private enum class Tab { PACK, GEAR, CRAFT, STORAGE }
    private var stores:NightStores?=null
    private var tab=if(gear) Tab.GEAR else Tab.PACK
    private val golden=FieldworkSkin.amber
    private val teal=0xff8ce6d9.toInt()
    private val lilac=FieldworkSkin.lilac
    private val white=FieldworkSkin.title
    private val edge=0xff574669.toInt()
    private val icons=NightPackIcons(owner.resources)
    private val prefs=owner.getSharedPreferences("nightpack_display_v1",Context.MODE_PRIVATE)
    private val pins=prefs.getStringSet("pins",emptySet()).orEmpty().toMutableSet()
    private val links=NightLinks(prefs.getString("links",null))
    private var showLinks=links.any
    private var assigning:String?=null
    private class LocalCard(val key:String)
    private var dragging:LocalCard?=null
    private val base by lazy(LazyThreadSafetyMode.NONE) { HeroAtlas.base(owner) }
    private var book:NightEquipment?=null
    private var bookRead=false
    private var choosePattern:(Int)->Unit={}
    private var order=prefs.getInt("sort",0).coerceIn(0,2)
    private var readyOnly=false
    private var pinnedOnly=false
    private var query=""
    private var selected=if(gear) null else material(tool).key
    private var selectedSlot:WornSlot?=null
    private var split=false
    private var columns=4
    private var lastSize=0L
    private fun dp(n:Int)=(n*owner.resources.displayMetrics.density).roundToInt()
    private fun line()=LinearLayout(owner).apply { orientation=LinearLayout.HORIZONTAL }
    private fun stack()=LinearLayout(owner).apply { orientation=LinearLayout.VERTICAL }
    private fun style(fill:Int,stroke:Int=edge,radius:Int=10)=GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1),stroke)
        cornerRadius=dp(radius).toFloat()
    }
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
        minWidth=dp(48)
        minHeight=dp(48)
        setPadding(dp(11),dp(3),dp(11),dp(3))
        FieldworkSkin.craftButton(this,accent,menuTone=true)
        setTextColor(if(accent)golden else white)
        setOnClickListener { if(window.isShowing) press() }
    }
    private fun rail(row:LinearLayout)=HorizontalScrollView(owner).apply {
        isHorizontalScrollBarEnabled=true
        addView(row)
    }
    private val root=stack().apply {
        setPadding(dp(10),dp(5),dp(8),dp(7))
        background=style(0xf018122c.toInt(),0xff9078a4.toInt(),16)
        isFocusableInTouchMode=true
        requestFocus()
    }
    val window:AlertDialog=AlertDialog.Builder(owner,R.style.VesperFieldworkDialog)
        .setView(root).create()
    private val nav=line()
    private val shortcuts=line()
    private val content=stack()
    private val body=ScrollView(owner).apply {
        addView(content)
        isFillViewport=true
    }
    private val tabs=mutableListOf<Button>()
    private val page=road?.roots
    private val listColumn=stack()
    private val detail=stack()
    private val cards=stack()
    private val heroColumn=stack()

    init {
        window.setCanceledOnTouchOutside(true)
        for((n,item) in Tab.entries.withIndex()) {
            val next=button(listOf("Pack","Gear","Craft","Storage")[n]) {
                if(tab!=item) { assigning=null; tab=item; rebuild() }
            }
            tabs.add(next)
            nav.addView(next)
        }
        nav.addView(button("Map"){ onAction(Action.MAP) })
        nav.addView(button("Journal"){ onAction(Action.JOURNAL) })
        nav.addView(button("Links"){ assigning=null; showLinks=!showLinks; drawLinks() })
        root.full(line().apply {
            gravity=Gravity.CENTER_VERTICAL
            share(rail(nav))
            addView(button("Close"){ window.dismiss() })
        })
        root.full(shortcuts)
        root.addView(body,LinearLayout.LayoutParams(-1,0,1f))
        root.full(rail(line().apply {
            // Never leave a dead or fighting party via a work shortcut.
            if(page!=null && !page.dead && road!=null) {
                for(index in listOf(1,2,3,6,4,5,0)) {
                    if(index!=6 && index>=page.tabCount) continue
                    val name=if(index==6) "Camp" else RootsPanel.tabs[index]
                    addView(button(name){ onRoad(road.session,index) })
                }
            }
            addView(button("Workshop"){ onAction(Action.CRAFT) })
            addView(button("Field pack"){ onAction(Action.PACK) })
        }))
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
            if(panelH<dp(350)) showLinks=false
            val textScale=owner.resources.configuration.fontScale.coerceAtLeast(1f)
            split=panelW>=dp(535)*textScale
            columns=(((panelW-dp(32))*(if(split).56f else 1f))/(dp(71)*textScale))
                .toInt().coerceIn(2,6)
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
        drawCards()
        if(tab!=Tab.STORAGE && (split || tab==Tab.GEAR)) drawHero()
    }

    fun showStores(snapshot:NightStores) {
        if(!window.isShowing) return
        stores=snapshot
        if(tab==Tab.STORAGE) rebuild()
    }

    private fun drawStorage() {
        val left=stack()
        val right=if(split) stack() else left
        fun block(parent:LinearLayout,name:String,entries:List<String>,index:Int?=null) {
            if(entries.isEmpty()) return
            parent.full(stack().apply {
                setPadding(dp(5),dp(4),dp(5),dp(6))
                background=style(0xcb231935.toInt())
                full(text(name,teal,16f,true))
                for(line in entries) full(text(line,white))
                if(index!=null && road!=null && page!=null && !page.dead && !road.duel) {
                    val label=if(index==6) "Camp" else RootsPanel.tabs[index]
                    full(button("Open $label"){ onRoad(road.session,index) })
                }
            })
        }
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
        return Item("stock.$tile",name,nightToolArt(tile),status,note,amount,tile)
    }

    private fun pattern(row:KitListing,source:NightEquipment):Item {
        val detail=if(!row.packed || row.id in 3..5) row.cost+"\n" else ""
        return Item("kit.${row.id}",row.name,row.id,row.state,detail+source.inspect(row),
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
        return Item("plan.${recipe.plan.key}",name,nightToolArt(recipe.outputTile),state,
            "$costs → $product",recipe=recipe)
    }

    private fun rebuild() {
        assigning=null
        for((i,choice) in tabs.withIndex()) {
            val active=i==tab.ordinal
            choice.isSelected=active
            FieldworkSkin.craftButton(choice,active,menuTone=true)
            choice.setTextColor(if(active) golden else white)
        }
        for(child in listOf(listColumn,detail,cards,heroColumn)) (child.parent as? LinearLayout)?.removeView(child)
        content.removeAllViews()
        listColumn.removeAllViews()
        if(tab==Tab.STORAGE) {
            drawLinks()
            drawStorage()
            body.scrollTo(0,0)
            return
        }
        if(tab==Tab.PACK && !split && page!=null) listColumn.full(text(supplies(page),teal))
        listColumn.full(filters())
        if(tab==Tab.CRAFT) listColumn.full(search())
        listColumn.full(cards)
        if(split) {
            content.full(line().apply {
                share(listColumn,1.32f)
                share(heroColumn)
            })
        } else {
            if(tab==Tab.GEAR) content.full(heroColumn)
            content.full(listColumn)
        }
        content.full(detail)
        drawCards()
        if(split || tab==Tab.GEAR) drawHero()
        body.scrollTo(0,0)
    }

    private fun filters()=rail(line().apply {
        if(tab==Tab.PACK) {
            addView(button("Sort · "+listOf("Type","Name","Count")[order]) {
                order=(order+1)%3
                prefs.edit().putInt("sort",order).apply()
                rebuild()
            })
            addView(button("Favorites",pinnedOnly) { pinnedOnly=!pinnedOnly; rebuild() })
        } else if(tab==Tab.CRAFT) {
            addView(button("Ready",readyOnly) { readyOnly=!readyOnly; rebuild() })
            addView(button("Pinned",pinnedOnly) { pinnedOnly=!pinnedOnly; rebuild() })
            addView(button("Workshop") { onAction(Action.CRAFT) })
        } else {
            addView(button("All gear",selectedSlot==null){ selectedSlot=null; rebuild() })
            selectedSlot?.let { addView(text(it.title,teal,16f,true)) }
        }
    })

    private fun search()=EditText(owner).apply {
        setText(query)
        hint="Recipe, ingredient or effect"
        contentDescription="Find recipes"
        filters=arrayOf(InputFilter.LengthFilter(64))
        setSingleLine(true)
        minHeight=dp(48)
        textSize=15f
        imeOptions=EditorInfo.IME_ACTION_SEARCH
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

    private fun visible():List<Item> {
        val result=ArrayList<Item>()
        if(tab!=Tab.CRAFT) {
            if(tab==Tab.PACK) for(entry in stock.materials) result.add(material(entry.tile))
            if(tab==Tab.PACK || selectedSlot==null) result.add(material(Tile.AIR))
        } else stock.recipes.forEach { result.add(formula(it)) }
        book?.let { source ->
            val slot=selectedSlot
            for(row in source.patterns) {
                when(tab) {
                    Tab.PACK -> if(!row.packed) continue
                    Tab.GEAR -> if(slot?.let { row.id !in it.patterns } ?:
                        WornSlot.entries.none { row.id in it.patterns }) continue
                    Tab.CRAFT -> Unit
                    Tab.STORAGE -> continue
                }
                result.add(pattern(row,source))
            }
        }
        if(tab==Tab.PACK) when(order) {
            1 -> result.sortBy { it.name }
            2 -> result.sortByDescending { it.amount }
        }
        if(tab==Tab.GEAR) return result
        val words=query.trim().split(Regex("\\s+"))
        return result.filter { it ->
            (!pinnedOnly || it.key in pins) && (tab==Tab.PACK ||
                ((!readyOnly || it.ready) && words.all { word ->
                    "${it.name} ${it.subtitle} ${it.description}".contains(word,true)
                }))
        }
    }

    private fun grid(items:List<View>,perRow:Int)=stack().apply {
        for(group in items.chunked(perRow)) full(line().apply {
            gravity=Gravity.CENTER_VERTICAL
            for(child in group) share(child)
            repeat(perRow-group.size) { share(Space(owner)) }
        })
    }

    private fun drawCards() {
        if(tab==Tab.STORAGE) { drawLinks(); return }
        val items=visible()
        cards.removeAllViews()
        drawLinks()
        val current=items.firstOrNull { it.key==selected } ?: items.firstOrNull()
        if(items.isEmpty()) cards.full(text("No matches. Try another filter."))
        cards.full(grid(items.map { tile ->
            val chosen=current?.key==tile.key
            val wearing=tile.kit?.let { book?.equipped(it) }==true || tile.tile==tool
            val pinned=tile.key in pins
            val quantity=if(tilesOnly(tile)) tile.subtitle else ""
            val caption=when {
                wearing && tile.tile!=null -> "In hand"
                wearing -> tile.subtitle
                pinned -> "Pinned"
                tile.kit?.packed==true -> tile.subtitle
                tile.ready -> "Ready"
                else -> ""
            }
            val label=if(quantity.isNotEmpty()) tile.name+" "+quantity else tile.name
            val tone=if(chosen) golden else if(wearing) teal else white
            button(label,chosen) {
                assigning=null
                selected=tile.key
                drawCards()
                body.post {
                    if(window.isShowing) body.smoothScrollTo(0,(detail.top-dp(6)).coerceAtLeast(0))
                }
            }.apply {
                setOnLongClickListener { startLinkDrag(it,tile.key) }
                text=if(caption.isNotBlank() && caption!=label) "$label\n$caption" else label
                textSize=13f
                setTextColor(tone)
                setPadding(dp(3),dp(8),dp(3),dp(8))
                setCompoundDrawables(null,icons.badge(tile.art,dp(31)),null,null)
                compoundDrawablePadding=dp(2)
                contentDescription="${tile.name}, ${tile.subtitle}"+
                    (if(wearing) ", equipped" else "")+(if(pinned) ", pinned" else "")
            }
        },columns))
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

    private fun inspect(item:Item) {
        selected=item.key
        query=""
        readyOnly=false
        pinnedOnly=false
        selectedSlot=null
        tab=if(item.tile!=null || item.kit?.packed==true) Tab.PACK else Tab.CRAFT
        rebuild()
        body.post { if(window.isShowing) body.smoothScrollTo(0,detail.top) }
    }

    private fun startLinkDrag(view:View,key:String):Boolean {
        if(dragging!=null || !window.isShowing || linked(key)==null) return true
        assigning=null
        if(shortcuts.visibility!=View.VISIBLE) {
            showLinks=true
            drawLinks()
        }
        val draft=LocalCard(key)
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

    private fun dropTarget(index:Int,target:View,event:DragEvent):Boolean {
        val draft=dragging ?: return false
        if(event.localState!==draft) return false
        when(event.action) {
            DragEvent.ACTION_DRAG_ENTERED -> target.isPressed=true
            DragEvent.ACTION_DRAG_EXITED -> target.isPressed=false
            DragEvent.ACTION_DROP -> {
                target.isPressed=false
                return assignLink(index,draft.key)
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                dragging=null
                showLinks=links.any
                root.post { if(window.isShowing) drawCards() }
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
            shortcuts.share(chip)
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
        heroColumn.full(line().apply {
            gravity=Gravity.CENTER_VERTICAL
            addView(HeroPreview(owner,base,still=true).apply { show(hero); showKit(page) },
                LinearLayout.LayoutParams(dp(if(showcase)94 else 65),dp(if(showcase)104 else 84)))
            share(stack().apply {
                full(text(hero?.name ?: "Surveyor",golden,16f,true))
                if(page!=null) {
                    full(text("Life ${page.p[7]}/100",teal))
                    if(showcase) {
                        val hand=NightPortrait.hand(page.worn)
                        if(hand>0) full(text(kitItemName(hand),golden,14f,true))
                        if(NightPortrait.emptyBow(page.worn)) full(text("Load arrows in Quiver",0xffff9e89.toInt()))
                    }
                    full(text(supplies(page),white,13f))
                } else full(text(material(Tile.AIR).name))
            })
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
            else if(page!=null) heroColumn.full(text("Field equipment"))
            return
        }
        val slots=WornSlot.entries.map { slot ->
            val worn=source.worn(slot)
            val locked=slot==WornSlot.SHIELD && source.reserveOffhand()
            val note=worn?.name ?: if(locked) "Both hands" else "Empty"
            button(slot.title,tab==Tab.GEAR && slot==selectedSlot) {
                tab=Tab.GEAR
                selectedSlot=slot
                selected="kit."+(worn ?: source.options(slot).first()).id
                rebuild()
            }.apply {
                textSize=13f
                setPadding(dp(2),dp(6),dp(2),dp(6))
                setTextColor(when { isSelected -> golden; worn!=null -> teal; else -> lilac })
                val badge=icons.badge(worn?.id ?: slot.patterns.first(),dp(25))
                if(worn==null) badge.alpha=80
                setCompoundDrawables(null,badge,null,null)
                text=if(worn!=null || locked) "${slot.title}\n$note" else slot.title
                contentDescription="${slot.title}, $note. Browse slot"
            }
        }
        heroColumn.full(grid(slots,if(columns>=3)3 else 2))
    }

    private fun showDetail(item:Item?) {
        detail.removeAllViews()
        detail.visibility=if(item==null) View.GONE else View.VISIBLE
        if(item==null) return
        detail.setPadding(dp(7),dp(5),dp(7),dp(4))
        detail.background=style(0xea291f42.toInt())
        val subtitle=if(tilesOnly(item)) "${item.amount}/${Sandbox.MAX_EDITS}" else item.subtitle
        detail.full(text("${item.name} · $subtitle",golden,16f,true).apply {
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        })
        detail.full(text(item.description,white))
        detail.full(rail(line().apply {
            val tile=item.tile
            val kit=item.kit
            val recipe=item.recipe
            when {
                tile!=null -> {
                    val name=if(tile==Tile.AIR) "Equip pick" else "Equip ${item.name.lowercase()}"
                    addView(button(name,true) { onEquip(tile) })
                }
                kit!=null -> addView(button("Open in Kit",true){ choosePattern(kit.id) })
                recipe!=null -> addView(button("View recipe",true){ onRecipe(recipe.plan) })
            }
            val pinned=item.key in pins
            addView(button(if(pinned) "Unpin" else "Pin",pinned) {
                if(pinned) pins.remove(item.key) else pins.add(item.key)
                prefs.edit().putStringSet("pins",pins.toSet()).apply()
                drawCards()
            })
            val index=(0..2).firstOrNull { links[it]==item.key }
            addView(button("Link"){ assigning=item.key; drawLinks() })
            if(index!=null) addView(button("Unlink"){
                links.clear(index)
                saveLinks()
                drawCards()
            })
        }))
    }
}
