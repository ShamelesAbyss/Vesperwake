// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.SpannableString
import android.text.format.Formatter
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.shamelessabyss.vesperwake.core.*
import java.text.DateFormat
import java.util.Date

internal data class SlotSummary(val item:WorldListing,val state:SlotState,val seed:Long?,val notice:String?,
                                val terrain:String,val discoveries:String,val bytes:Long,val ticks:Long?,
                                val card:TrailCard?=null,val hunts:Pair<Int,Int>?=null,val forge:List<Int>?=null,
                                val affliction:Int?=null) {
    val slot get()=item.slot
    val displayName get()=if(state==SlotState.READY)item.caption else slot.displayName
}

/** Shared title and pause picker. Search only touches immutable identity
 * prefixes. Full save decoding stays on WorldLane, one page at a time. */
internal class ExpeditionLibrary(
    private val activity:Activity,
    private val directory:SlotDirectory,
    private val current:WorldSlot?,
    private val present:(AlertDialog)->Unit,
    private val owns:(DialogInterface)->Boolean,
    private val choose:(SlotSummary)->Unit,
    private val restore:(()->Unit)?=null,
    private val export:(()->Unit)?=null,
) {
    private val handler=Handler(Looper.getMainLooper())
    private val wardrobe=HeroWardrobe(activity)
    private var entries=listOf<WorldListing>()
    private var query=""
    private var sort=0
    private var removed=false
    private var managing=false
    private var page=0
    private val pageSize=7
    private val title get()=when {
        removed -> "Recently deleted"
        managing -> "Manage worlds"
        current==null -> "Choose expedition"
        else -> "Expeditions"
    }
    private fun builder()=FieldworkSkin.builder(activity)
    private fun dp(n:Int)=(n*activity.resources.displayMetrics.density+.5f).toInt()
    private fun active()=current ?: runCatching {
        WorldSlot.remembered(expeditionPreferences(activity).getString("active",null))
    }.getOrNull() ?: WorldSlot.LEGACY
    private fun message(text:String) {
        Toast.makeText(activity,text,Toast.LENGTH_LONG).show()
    }
    // A write, directory scan and page verification can form one uninterrupted
    // chain. Reuse its owned progress window only while handing off to the next
    // step. Replacing it used to lose focus and relayout the game at every step.
    private var continuing:AlertDialog?=null
    private fun <T> work(label:String,read:()->T,done:(T)->Unit) {
        val waiting=continuing?.takeIf { owns(it) }?.apply {
            setTitle(this@ExpeditionLibrary.title)
            setMessage(label)
        } ?: builder().setTitle(title).setMessage(label).setNegativeButton("Close",null).create().also(present)
        WorldLane.worker.execute {
            val result=runCatching(read)
            handler.post {
                if(!owns(waiting)) return@post
                result.fold({ value ->
                    continuing=waiting
                    try { done(value) } finally { continuing=null }
                }) {
                    present(builder().setTitle(title)
                        .setMessage("Couldn’t verify the local world files. Check storage and reopen the list.")
                        .setPositiveButton("Close",null).create())
                }
            }
        }
    }

    fun show(newWorld:Boolean=false,resumeOriginal:Boolean=false) {
        work("Checking local world saves…",{
            if(newWorld) {
                val spare=directory.vacantSlots(current).firstOrNull()
                val launch=spare?.let { read(wardrobe.listing(it)) }
                if(launch?.state==SlotState.VACANT)return@work emptyList<WorldListing>() to launch
            }
            val list=directory.slots().map(wardrobe::listing)
            val original=list.first()
            val first=if(resumeOriginal && !original.deleted) read(original) else null
            val launch=when {
                first?.state==SlotState.READY -> first
                first?.state==SlotState.VACANT && directory.vacantSlots().size==list.size-1 ->
                    directory.vacantSlots().firstOrNull()?.let { read(wardrobe.listing(it)) }
                        ?.takeIf { it.state==SlotState.VACANT }
                else -> null
            }
            list to launch
        }) { (list,launch) ->
            entries=list
            if(launch!=null)choose(launch) else load()
        }
    }

    private fun read(item:WorldListing):SlotSummary {
        val x=directory.open(item.slot)
        if(x.state==SlotState.VACANT)wardrobe.releaseVacant(item.slot)
        return SlotSummary(item,x.state,x.seed,x.notice,x.terrainLabel(),x.discoveryLabel(),
            directory.storageBytes(item.slot),x.world?.clockTicks,
            if(x.state==SlotState.READY)TrailCard.load(activity.cacheDir,item) else null,x.world?.savedHunts,x.world?.savedForge,
            x.world?.savedAffliction)
    }

    private fun load() {
        val filtered=entries.filter { it.deleted==removed && it.matches(query) }
        val sorted=when(sort) {
            1 -> filtered.sortedBy { (it.name ?: it.slot.displayName).lowercase() }
            2 -> filtered.sortedByDescending { it.saved }
            3 -> filtered.sortedByDescending { it.visit.last }
            4 -> filtered.sortedByDescending { it.visit.created }
            5 -> filtered.sortedByDescending { it.visit.activeMs }
            else -> filtered
        }
        val last=((sorted.size-1)/pageSize).coerceAtLeast(0)
        page=page.coerceIn(0,last)
        val slice=sorted.subList(page*pageSize,minOf(sorted.size,(page+1)*pageSize))
        work("Checking saves…",{ slice.map(::read) }) { rows -> list(rows,last) }
    }

    private fun label(row:SlotSummary):String {
        val state=when(row.state) {
            SlotState.VACANT -> if(row.slot==WorldSlot.LEGACY) {
                if(current==null)"start Classic world" else "Classic · default seed"
            } else if(current==null)"empty · create world" else "empty"
            SlotState.READY -> "seed ${row.seed}"
            SlotState.READ_ONLY -> if(current==null)"read-only · kept" else "seed ${row.seed}, read-only"
            SlotState.DAMAGED -> if(current==null)"damaged · kept" else "damaged, preserved"
            SlotState.INTERRUPTED -> if(current==null)"interrupted · kept" else "interrupted, preserved"
        }
        val omen=ForgeChoice.savedAffliction(row.affliction)?.let { " · $it" }.orEmpty()
        if(current==null)return "${row.displayName}${row.terrain}${row.discoveries} · $state$omen"
        val here=if(current==row.slot)" · active" else ""
        return "${row.displayName}${row.terrain} · $state$here${row.discoveries}$omen"
    }

    private fun header(stillVisible:()->Boolean):View {
        val stacked=activity.resources.configuration.run { screenWidthDp<300*fontScale }
        val line=LinearLayout(activity).apply {
            orientation=if(stacked)LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity=Gravity.CENTER_VERTICAL
            setPadding(dp(12),dp(6),dp(8),0)
        }
        line.addView(TextView(activity).apply {
            text=title
            FieldworkSkin.heading(this)
            textSize=17f
        },if(stacked)LinearLayout.LayoutParams(-1,-2) else LinearLayout.LayoutParams(0,-2,1f))
        val actions=LinearLayout(activity)
        line.addView(actions,LinearLayout.LayoutParams(if(stacked)-1 else -2,-2))
        fun action(caption:String,block:()->Unit) {
            actions.addView(Button(activity).apply {
                text=caption
                isAllCaps=false
                textSize=14f
                minWidth=0
                minimumWidth=0
                FieldworkSkin.craftButton(this)
                setPadding(dp(9),dp(6),dp(9),dp(6))
                setOnClickListener { if(stillVisible())block() }
            },if(stacked)LinearLayout.LayoutParams(0,-2,1f) else LinearLayout.LayoutParams(-2,-2))
        }
        action("Search",::search)
        action(if(removed || managing)"Done" else "Manage") {
            if(removed) { removed=false; managing=false; query="" }
            else managing=!managing
            load()
        }
        return line
    }
    private fun list(rows:List<SlotSummary>,last:Int) {
        val labels=rows.map(::label).toMutableList()
        if(rows.isEmpty())labels.add(if(removed)"No deleted worlds found" else "No matches · change search")
        val fresh=if(!removed && !managing && query.isEmpty() &&
            rows.none { it.slot!=WorldSlot.LEGACY && it.state==SlotState.VACANT })
            labels.size.also { labels.add("New expedition") } else -1
        val next=if(page<last) labels.size.also { labels.add("Next page · ${page+2} of ${last+1}") } else -1
        val previous=if(page>0) labels.size.also { labels.add("Previous page · $page of ${last+1}") } else -1
        val badges=rows.map { it.card?.badge(activity.resources,dp(44),dp(28)) }
        val adapter=object:ArrayAdapter<String>(activity,android.R.layout.simple_list_item_1,labels) {
            override fun areAllItemsEnabled()=false
            override fun isEnabled(position:Int):Boolean {
                val row=rows.getOrNull(position) ?: return position==previous || position==next || position==fresh
                return when {
                    removed -> row.item.deleted
                    managing -> row.state==SlotState.READY && row.item.binding!=null
                    current==null -> row.state==SlotState.READY || row.state==SlotState.VACANT
                    else -> expeditionRowActionable(row.slot==current,row.state==SlotState.READ_ONLY,BuildConfig.DEBUG)
                }
            }
            override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
                val text=super.getView(position,convertView,parent) as TextView
                val row=rows.getOrNull(position)
                val active=row!=null && row.slot==current
                FieldworkSkin.page(text,active)
                FieldworkSkin.listRow(text,isEnabled(position))
                text.text=SpannableString(labels[position]).apply {
                    val end=row?.displayName?.length ?: length
                    val color=if(active)FieldworkSkin.seaGlass else if(isEnabled(position))FieldworkSkin.amber else FieldworkSkin.dim
                    setSpan(StyleSpan(Typeface.BOLD),0,end,0)
                    setSpan(ForegroundColorSpan(color),0,end,0)
                }
                // simple_list_item_1 normally has a fixed one-line height.
                // Keep the seed, active marker and discoveries readable on a folded screen.
                text.layoutParams.height=ViewGroup.LayoutParams.WRAP_CONTENT
                text.textSize=15f
                text.setPadding(dp(14),dp(12),dp(14),dp(12))
                text.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
                text.setCompoundDrawablesRelative(if(position<rows.size) badges[position] ?:
                    MenuSeal(if(row?.state==SlotState.VACANT && row.slot!=WorldSlot.LEGACY)4 else 1).apply {
                    setBounds(0,0,dp(22),dp(22))
                } else null,null,null,null)
                return text
            }
        }
        lateinit var visible:AlertDialog
        val menu=builder().setCustomTitle(header { owns(visible) }).setAdapter(adapter) { dialog,i ->
            if(!owns(dialog) || !adapter.isEnabled(i))return@setAdapter
            when {
                i==fresh -> show(newWorld=true)
                i==next -> { page++;load() }
                i==previous -> { page--;load() }
                managing || removed -> manage(rows[i])
                else -> choose(rows[i])
            }
        }.setNegativeButton(if(current==null)"Cancel" else "Close",null)
        if(managing || removed) {
            menu.setPositiveButton(if(removed)"Worlds" else "Recently deleted") { d,_ ->
                if(owns(d)) { removed=!removed; managing=removed; page=0;query="";load() }
            }
        } else {
            if(restore!=null)menu.setPositiveButton("Restore a copy") { d,_ -> if(owns(d))restore.invoke() }
            if(export!=null)menu.setNeutralButton("Export save copy") { d,_ -> if(owns(d))export.invoke() }
        }
        visible=menu.create()
        present(visible)
    }

    private fun search() {
        val input=EditText(activity).apply {
            hint="Name, number or seed"
            contentDescription="Search worlds by name, number or seed"
            setSingleLine()
            filters=arrayOf(InputFilter.LengthFilter(80))
            setText(query)
        }
        val order=Spinner(activity).apply {
            contentDescription="Sort worlds"
            FieldworkSkin.options(this,
                arrayOf("World number","Name","Last saved","Last played","Newest","Playtime"))
            setSelection(sort)
        }
        val form=LinearLayout(activity).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(16),0,dp(16),0)
            addView(input);addView(order)
        }
        present(builder().setTitle("Find a world").setView(ScrollView(activity).apply { addView(form) })
            .setNegativeButton("Back") { d,_ -> if(owns(d))load() }
            .setNeutralButton("Clear") { d,_ -> if(owns(d)){ query="";sort=0;page=0;load() } }
            .setPositiveButton("Apply") { d,_ -> if(owns(d)){
                query=input.text.toString().trim();sort=order.selectedItemPosition;page=0;load()
            } }.create())
    }

    private fun manage(row:SlotSummary) {
        val item=row.item
        val details=mutableListOf<String>()
        val identity=item.binding?.split('/').orEmpty()
        if(identity.firstOrNull()=="continental") {
            val sizes=listOf("Tiny","Small","Medium","Large","Vast","Colossal","Titanic")
            val size=identity.getOrNull(4)?.toIntOrNull()?.let(sizes::getOrNull)
            details.add("$size · Generator ${identity[1]}${row.discoveries}")
        }
        ForgeChoice.savedAffliction(row.affliction)?.let { details.add("World affliction  $it") }
        row.hunts?.let { (initial,cleared)->
            val tier=when(initial) {0->"Easy";1->"Medium";else->"Hard"}
            details.add("Initial difficulty  $tier · Boss victories  $cleared")
        }
        row.card?.let { details.add("Survey near "+it.region) }
        val date=DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT)
        val visit=item.visit
        if(visit.created>0)details.add("Created "+date.format(Date(visit.created)))
        if(visit.last>0) {
            details.add("Last played "+date.format(Date(visit.last)))
            val min=visit.activeMs/60000
            details.add("Active here since Rainforge  "+if(min==0L)"under 1 min" else "${min/60}h ${min%60}m")
        }
        if(item.saved>0)details.add("Saved "+date.format(Date(item.saved)))
        val minutes=(row.ticks ?: 0L)/3600
        details.add("World time  ${minutes/60}h ${minutes%60}m · "+Formatter.formatFileSize(activity,row.bytes))
        val actions=linkedMapOf<String,()->Unit>()
        val canDelete=active()!=item.slot
        if(removed)actions["Restore to worlds"]={revise(row,deleted=false)}
        else {
            actions["Rename"]={rename(row)}
            val scale=identity.getOrNull(4)?.toIntOrNull()
            val difficulty=row.hunts?.first
            val code=if(row.forge!=null && row.seed!=null && scale!=null && difficulty!=null)
                ForgeSpec.share(row.seed,scale,difficulty,row.forge.toIntArray(),row.affliction ?: 0) else null
            if(code!=null)details.add("Share the landscape, seed, size and difficulty. "+
                if(row.affliction in 1..3)"The code keeps this affliction. Progress and Hero stay here."
                else "A new world with this code uses Fatebound. Progress and Hero stay here.")
            if(code!=null)actions["Copy Forge code"]={
                activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                    ClipData.newPlainText("Vesperwake Forge code",code))
                message("Copied Forge code")
                manage(row)
            }
            actions["Copy seed"]={
                activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(
                    ClipData.newPlainText("Vesperwake seed",row.seed.toString()))
                manage(row)
            }
            actions[if(code==null)"Share seed" else "Share Forge code"]={
                val send=Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT,code ?: row.seed.toString())
                try { activity.startActivity(Intent.createChooser(send,if(code==null)"Share Vesperwake seed" else "Share Forge code")) }
                catch(_:android.content.ActivityNotFoundException){message("No sharing app available.")}
                manage(row)
            }
            if(identity.firstOrNull()=="classic")actions["Duplicate saved Classic world"]={duplicate(row)}
            if(canDelete)actions["Move to Recently deleted"]={confirmDelete(row)}
            else details.add("Open a different world before deleting this one.")
        }
        val heading=TextView(activity).apply {
            text=item.caption+"\nSeed "+(row.seed ?: item.seed)+row.terrain+"\n"+details.joinToString("\n")
            setTextColor(FieldworkSkin.title)
            setPadding(dp(18),dp(12),dp(18),dp(6))
        }
        // Let the complete card scroll on compact displays and at large font sizes.
        lateinit var sheet:AlertDialog
        val body=LinearLayout(activity).apply {
            orientation=LinearLayout.VERTICAL
            addView(heading)
            row.card?.let { card->
                addView(ImageView(activity).apply {
                    setImageDrawable(card.badge(activity.resources,dp(156),dp(100)))
                    scaleType=ImageView.ScaleType.FIT_CENTER
                    contentDescription="Surveyed terrain near "+card.region
                },LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(100)))
            }
            for((caption,action) in actions)addView(Button(activity).apply {
                text=caption
                isAllCaps=false
                FieldworkSkin.craftButton(this)
                setOnClickListener { if(owns(sheet))action() }
            })
        }
        sheet=builder().setView(ScrollView(activity).apply { addView(body) })
            .setNegativeButton("Back") { d,_ -> if(owns(d))load() }.create()
        present(sheet)
    }

    private fun rename(row:SlotSummary) {
        val input=EditText(activity).apply {
            hint=row.slot.displayName
            contentDescription="World name"
            filters=arrayOf(InputFilter.LengthFilter(32))
            setSingleLine()
            setText(row.item.name.orEmpty())
        }
        val prompt=builder().setTitle("Rename "+row.slot.displayName)
            .setMessage("Leave blank to use the original label.").setView(input)
            .setNegativeButton("Back"){d,_ -> if(owns(d))manage(row)}
            .setPositiveButton("Save",null).create()
        present(prompt)
        if(!owns(prompt))return
        prompt.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if(!owns(prompt))return@setOnClickListener
            val name=input.text.toString().trim()
            if(name.isNotEmpty() && !HeroIdentity.validName(name))input.error="Use a name without control characters or vertical bars."
            else revise(row,name)
        }
    }

    private fun confirmDelete(row:SlotSummary) {
        present(builder().setTitle("Move to Recently deleted?")
            .setMessage("${row.displayName}${row.terrain}\nSeed ${row.seed}\n\nThe world leaves your list. Its save, backups and Hero stay on this device. Restore it from Manage → Recently deleted. This does not free storage.")
            .setNegativeButton("Cancel"){ d,_ -> if(owns(d))manage(row) }
            .setPositiveButton("Move"){ d,_ -> if(owns(d))revise(row,deleted=true) }.create())
    }

    private fun revise(row:SlotSummary,name:String?=null,deleted:Boolean=false) {
        work("Checking "+row.displayName+"…",{
            wardrobe.revise(row.item,active(),name,deleted)
        }) { ok ->
            if(ok) {
                query=""
                message(when { name!=null -> "Name saved"; deleted -> "Moved to Recently deleted";else -> "World restored" })
                if(!deleted)removed=false
            } else message("Couldn’t confirm the update. Check the world and try again.")
            show()
        }
    }

    private fun duplicate(row:SlotSummary) {
        work("Checking the saved Classic expedition…",{
            val preview=directory.previewPortableExport(row.slot)
            val target=directory.vacantSlots(active()).firstOrNull()
            if(preview!=null && target!=null && preview.seed==row.seed && wardrobe.listing(row.slot)==row.item)
                preview to target else null
        }) { plan ->
            if(plan==null) {
                message("Couldn’t verify this Classic save.")
                show()
                return@work
            }
            val (preview,target)=plan
            present(builder().setTitle("Duplicate ${row.displayName}?")
                .setMessage("Copy the last saved Classic world, seed ${row.seed}, into ${target.displayName}? Heroes and unsaved changes stay with the original.")
                .setNegativeButton("Cancel") { d,_ -> if(owns(d))manage(row) }
                .setPositiveButton("Duplicate") { d,_ ->
                    if(owns(d))work("Verifying the new copy…",{
                        target!=active() && wardrobe.listing(row.slot)==row.item &&
                            directory.duplicateClassic(preview,target)
                    }) { ok ->
                        if(ok) { query=target.displayName;managing=false }
                        message(if(ok)"Copy ready in ${target.displayName}" else "Copy could not be confirmed. Check the worlds list.")
                        show()
                    }
                }.create())
        }
    }
}
