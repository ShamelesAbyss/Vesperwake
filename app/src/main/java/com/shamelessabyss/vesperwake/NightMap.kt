// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.SpannableString
import android.text.Spanned
import android.text.style.TtsSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.*
import kotlin.math.*

/** Paused map sheet. Exploration history belongs to the current Field.
 * All trailmark mutations go back through the existing Survey controls. */
internal class NightMap(private val owner:Activity, private val chart:NightChart) {
    var onSurvey:()->Unit={}
    var onManage:()->Unit={}
    var onMark:()->Unit={}

    private fun dp(v:Int)=(v*owner.resources.displayMetrics.density).roundToInt()
    private fun row()=LinearLayout(owner).apply { gravity=Gravity.CENTER_VERTICAL }
    private fun text(label:String,color:Int=FieldworkSkin.title)=TextView(owner).apply {
        text=label
        setTextColor(color)
        setSingleLine()
        textSize=14f
        setPadding(dp(5),dp(3),dp(5),dp(3))
    }
    private fun control(label:String,click:()->Unit)=Button(owner).apply {
        text=label
        contentDescription=label
        isAllCaps=false
        setSingleLine()
        textSize=14f
        FieldworkSkin.craftButton(this,false,menuTone=true)
        setTextColor(FieldworkSkin.title)
        minimumWidth=dp(48)
        minWidth=dp(48)
        minHeight=dp(48)
        setPadding(dp(10),dp(3),dp(10),dp(3))
        setOnClickListener { if(window.isShowing) click() }
    }
    private fun rail(view:View)=HorizontalScrollView(owner).apply {
        addView(view)
        isHorizontalScrollBarEnabled=true
    }
    // AlertController measures custom content as WRAP_CONTENT. With only
    // a weighted zero-height picture that collapses to just the toolbars.
    // Spend the available panel height, including on the first layout.
    private val root=object:LinearLayout(owner) {
        override fun onMeasure(widthSpec:Int,heightSpec:Int) {
            val size=MeasureSpec.getSize(heightSpec)
            val bound=if(size>0)size else owner.window.decorView.height.coerceAtLeast(dp(240))
            super.onMeasure(widthSpec,MeasureSpec.makeMeasureSpec(bound,MeasureSpec.EXACTLY))
        }
    }.apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(6),dp(4),dp(6),dp(4))
        background=GradientDrawable().apply {
            setColor(0xf6141024.toInt())
            setStroke(dp(1),0xff987dac.toInt())
            cornerRadius=dp(12).toFloat()
        }
    }
    val window:AlertDialog=AlertDialog.Builder(owner,R.style.VesperFieldworkDialog).setView(root).create()
    private val mapBody=LinearLayout(owner).apply { orientation=LinearLayout.VERTICAL }
    private val title=text("Field map",FieldworkSkin.amber)
    private val info=text("",0xffb7e9e4.toInt())
    private val image=ImageView(owner).apply {
        scaleType=ImageView.ScaleType.FIT_XY
        setBackgroundColor(0xff110f23.toInt())
    }
    private var pixels:Bitmap?=null
    private var hits:NightHits?=null
    private var painting=0L
    private var editing=false
    private var slot=0
    private var frame=NightChart.Viewport(chart.x,chart.y,.25f)
    private var overview=true
    private var journalFocus:NightHeading?=null
    private val spots=row()
    private val surveyTools=row()
    private val pinTools=row()
    private val tools=rail(row().apply {
        addView(surveyTools)
        addView(pinTools)
    })
    private val pinToggle=control("Pins"){ pinMode(!editing) }
    private val slots=List(NightWaypoint.COUNT) { index ->
        control(NightWaypoint.name(index).toString()) {
            slot=index
            val pin=chart.waypoint(index)
            if(pin==null) draw() else {
                chart.follow(index)
                go(pin.x,pin.y)
                image.announceForAccessibility(chart.spoken(pin.heading))
            }
        }
    }
    private val center=control("Pin center"){ placeCenter() }
    private val erase=control("Clear"){
        chart.erase(slot)
        draw()
        image.announceForAccessibility("Cleared pin "+NightWaypoint.name(slot))
    }
    private val stop=control("Stop following"){ chart.follow(null); pinMode(false) }
    private val guide=control("Guide"){ chooseBearing() }.apply {
        visibility=View.GONE
        tooltipText="Follow a known destination"
    }
    private val gestureHint=text("Tap to center  ·  Drag to pan  ·  Session pins")
    private val caption=rail(row().apply {
        addView(info)
        addView(text("✦ You",Color.WHITE))
        addView(text("Trail",0xffffc772.toInt()))
        addView(text("Water",0xff59bbef.toInt()))
        addView(text("Moss",0xff70d5aa.toInt()))
        addView(text("Rock",0xffb98c9e.toInt()))
    })
    private val showMini=control("Minimap") {
        chart.miniEnabled=!chart.miniEnabled
        miniState()
    }

    init {
        window.setCanceledOnTouchOutside(true)
        root.addView(mapBody,LinearLayout.LayoutParams(-1,-1))
        // On a cover display the coordinates used to scroll off the
        // right edge behind Close. Give them their own narrow caption.
        val separateTitle=owner.resources.configuration.screenHeightDp>=420
        if(separateTitle)mapBody.addView(rail(row().apply {
            addView(title)
            addView(gestureHint)
        }))
        mapBody.addView(row().apply {
            addView(rail(row().apply {
                addView(control("Overview"){ overview=true; draw() })
                addView(control("You"){ go(chart.x,chart.y) })
                addView(control("−"){ zoom(2f) }.apply { contentDescription="Zoom out" })
                addView(control("+"){ zoom(.5f) }.apply { contentDescription="Zoom in" })
                addView(showMini)
                if(!separateTitle)addView(title)
            }),LinearLayout.LayoutParams(0,-2,1f))
            addView(control("Close"){ window.dismiss() })
        })
        mapBody.addView(image,LinearLayout.LayoutParams(-1,dp(64),1f))
        mapBody.addView(row().apply {
            addView(guide)
            addView(caption,LinearLayout.LayoutParams(0,-2,1f))
        })
        surveyTools.apply {
            addView(control("Mark footing"){ onMark() })
            addView(control("Manage"){ onManage() })
            addView(control("Survey"){ onSurvey() })
            addView(spots)
        }
        pinTools.apply {
            visibility=View.GONE
            for(choice in slots) addView(choice)
            addView(center)
            addView(erase)
            addView(stop)
            // A non-gesture route to any charted tile, including with TalkBack.
            addView(control("West"){ pan(frame.x-1,frame.y) })
            addView(control("East"){ pan(frame.x+1,frame.y) })
            addView(control("Up"){ pan(frame.x,frame.y-1) })
            addView(control("Down"){ pan(frame.x,frame.y+1) })
        }
        mapBody.addView(row().apply {
            addView(pinToggle)
            addView(tools,LinearLayout.LayoutParams(0,-2,1f))
        })
        miniState()
        image.addOnLayoutChangeListener { _,l,t,r,b,l0,t0,r0,b0 ->
            if(r-l!=r0-l0 || b-t!=b0-t0) draw()
        }
        image.setOnClickListener {
            if(window.isShowing) {
                if(editing) placeCenter() else go(chart.x,chart.y)
            }
        }
        var pressX=0f
        var pressY=0f
        var single=false
        var dragging=false
        var pressedOn=0L
        image.setOnTouchListener { view,event ->
            when(event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pressX=event.x
                    pressY=event.y
                    pressedOn=painting
                    dragging=false
                    single=true
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> single=false
                MotionEvent.ACTION_MOVE -> if(abs(event.x-pressX)>dp(7) || abs(event.y-pressY)>dp(7))
                    dragging=true
                MotionEvent.ACTION_UP -> if(single) {
                    single=false
                    if(pressedOn!=painting || !window.isShowing || view.width<=0 || view.height<=0)
                        return@setOnTouchListener true
                    val raster=pixels ?: return@setOnTouchListener true
                    val dx=event.x-pressX; val dy=event.y-pressY
                    val drag=dragging || max(abs(dx),abs(dy))>dp(7)
                    if(editing && !drag) {
                        val ink=hits ?: return@setOnTouchListener true
                        placed(chart.pin(slot,ink,ink.pixel(event.x,event.y,view.width,view.height)))
                        return@setOnTouchListener true
                    }
                    val deltaX=if(drag) -dx else event.x-view.width*.5f
                    val deltaY=if(drag) -dy else event.y-view.height*.5f
                    val nx=frame.x+(deltaX*raster.width/view.width*frame.step).roundToInt()
                    val ny=frame.y+(deltaY*raster.height/view.height*frame.step).roundToInt()
                    pan(nx,ny)
                }
            }
            true
        }
    }

    /** Existing location buttons still only recenter. Guide is a deliberate,
     * local choice. None of these menu entries operates the native Survey. */
    private fun chooseBearing() {
        val popup=PopupMenu(owner,guide)
        val active=chart.guidance
        fun option(title:CharSequence,select:()->Unit) {
            popup.menu.add(0,popup.menu.size()+1,0,title).setOnMenuItemClickListener {
                if(window.isShowing) select()
                true
            }
        }
        fun follow(heading:NightHeading,select:()->Boolean) {
            val bearing=chart.compass(heading).drop(2)
            val title=SpannableString("Follow ${heading.title}  ·  $bearing")
            title.setSpan(TtsSpan.TextBuilder("Follow "+chart.spoken(heading)).build(),
                0,title.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            option(title) {
                if(select()) {
                    overview=true
                    pinMode(false)
                    image.announceForAccessibility(chart.spoken(heading))
                } else image.announceForAccessibility("Destination changed. Reopen Guide.")
            }
        }
        chart.cairn?.let { mark ->
            val title=when(mark.family) { 1->"Flint cairn"; 2->"Copper cairn"; else->"Iron cairn" }
            val pick=chart.cairnSlot(mark)
            val label=when {
                pick==null -> "$title  ·  Session pins full"
                chart.waypoint(pick)!=null -> "Follow $title"
                else -> "Pin $title  ·  This session"
            }
            option(label) {
                val point=chart.pinCairn(mark)
                if(point!=null) {
                    overview=true
                    placed(point)
                } else {
                    val message=if(chart.cairn===mark)"Clear a pin first" else "Cairn out of sight"
                    info.text=message
                    info.contentDescription=message
                    image.announceForAccessibility(message)
                }
            }
        }
        chart.notes?.let { survey ->
            val local=WatchNote.read(chart.fires,chart.x,chart.y,chart.region)
            val label=local?.title ?: (survey.places.size.toString()+" of "+SitePage.count+" mapped")
            option("Field notes  ·  "+label) {
                if(chart.notes===survey) openNotes(survey)
            }
        }
        if(chart.clue!=null) option("Stop tracking clue") {
            chart.follow(null)
            pinMode(false)
            image.announceForAccessibility("Field clue off")
        }
        for(loc in chart.destinations) {
            val heading=NightHeading.location(loc) ?: continue
            follow(heading) { chart.guideTo(loc) }
        }
        chart.fires?.bearings?.forEach { point -> follow(point) { chart.guideToSite(point) } }
        for(note in chart.fieldNotes) follow(note) { chart.guideToSite(note) }
        for(site in chart.sites) follow(site) { chart.guideToSite(site) }
        for(index in slots.indices) {
            val mark=chart.waypoint(index) ?: continue
            follow(mark.heading) {
                if(chart.waypoint(index)!==mark) false else {
                    chart.follow(index)
                    true
                }
            }
        }
        if(active!=null) {
            option("Center ${active.title}") {
                if(chart.guidance===active) go(active.x,active.y)
            }
            option("Stop following") {
                if(chart.guidance===active) {
                    chart.follow(null)
                    pinMode(false)
                    image.announceForAccessibility("Map guidance off")
                }
            }
        }
        if(popup.menu.size()>0) popup.show()
    }

    /** Stay inside the same paused map. The map's document, zoom, hit
     * plane and controls survive, and Back cannot leave a second dialog. */
    private fun openNotes(survey:SiteSurvey) {
        val pane=LinearLayout(owner).apply { orientation=LinearLayout.VERTICAL }
        fun back() {
            root.removeView(pane)
            mapBody.visibility=View.VISIBLE
            guide.requestFocus()
            draw()
        }
        val head=row()
        head.addView(control("Map"){ back() })
        head.addView(rail(text("Field notes  ·  "+survey.places.size+" of "+SitePage.count,FieldworkSkin.amber)),
            LinearLayout.LayoutParams(0,-2,1f))
        pane.addView(head)
        val list=LinearLayout(owner).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(6),dp(4),dp(6),dp(8))
        }
        WatchNote.read(chart.fires,chart.x,chart.y,chart.region)?.let { note ->
            list.addView(text(note.title,FieldworkSkin.amber).apply {
                setSingleLine(false)
                setHorizontallyScrolling(false)
                setPadding(dp(8),dp(5),dp(8),dp(2))
            },LinearLayout.LayoutParams(-1,-2))
            list.addView(text(note.history+"\n"+note.advice).apply {
                setSingleLine(false)
                setHorizontallyScrolling(false)
                setPadding(dp(8),dp(3),dp(8),dp(15))
            },LinearLayout.LayoutParams(-1,-2))
        }
        val ink by lazy(LazyThreadSafetyMode.NONE) { LandmarkInk() }
        for(lead in SiteClue.entries) {
            val known=survey.places.firstOrNull { it.code==lead.code }
            val caption=if(known!=null) "Follow "+known.title else "Track "+lead.sign
            val mark=chart.pennant(lead)?.forPage(known!=null) ?: survey.sketch(known)
            val description=if(known==null)chart.clueText(lead) else chart.spoken(known)+" "+(mark?.account() ?: lead.note)
            val choice=control(caption) {
                val ok=if(known==null) chart.followClue(survey,lead) else chart.guideToSite(known)
                back()
                if(ok) {
                    pinMode(false)
                    image.announceForAccessibility(description)
                } else image.announceForAccessibility("Field notes changed. Open Guide again.")
            }.apply {
                setSingleLine(false)
                setHorizontallyScrolling(false)
                gravity=Gravity.START or Gravity.CENTER_VERTICAL
                isSelected=if(known==null)chart.clue==lead else chart.guidance===known
                setTextColor(if(known!=null)known.color else FieldworkSkin.amber)
                if(mark!=null) {
                    setCompoundDrawablesRelative(ink.badge(resources,mark,dp(42)),null,null,null)
                    compoundDrawablePadding=dp(8)
                }
                contentDescription="$caption. $description"
            }
            list.addView(choice,LinearLayout.LayoutParams(-1,-2))
            list.addView(text(description).apply {
                setSingleLine(false)
                setHorizontallyScrolling(false)
                setPadding(dp(8),dp(5),dp(8),dp(15))
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },LinearLayout.LayoutParams(-1,-2))
        }
        pane.addView(ScrollView(owner).apply { addView(list) },LinearLayout.LayoutParams(-1,0,1f))
        mapBody.visibility=View.GONE
        root.addView(pane,LinearLayout.LayoutParams(-1,-1))
        pane.announceForAccessibility("Field notes. Select a terrain clue or follow a mapped site.")
    }

    private fun pinMode(open:Boolean) {
        editing=open
        if(open) slot=slots.indices.firstOrNull { chart.waypoint(it)==null } ?: chart.following?.slot ?: 0
        pinToggle.text=if(open) "Done" else "Pins"
        pinToggle.contentDescription=if(open) "Done editing session pins" else "Pins"
        pinToggle.setTextColor(if(open) FieldworkSkin.amber else FieldworkSkin.title)
        gestureHint.text=if(open) "Tap to pin  ·  Drag to pan  ·  Session only"
            else "Tap to center  ·  Drag to pan  ·  Session pins"
        surveyTools.visibility=if(open) View.GONE else View.VISIBLE
        pinTools.visibility=if(open) View.VISIBLE else View.GONE
        tools.scrollTo(0,0)
        caption.scrollTo(0,0)
        draw()
        if(open) image.announceForAccessibility("Session pins. Tap charted ground or use Pin center.")
    }

    private fun placeCenter() {
        if(editing && window.isShowing) placed(chart.pin(slot,frame.x,frame.y))
    }

    private fun placed(point:NightWaypoint?) {
        if(point==null) {
            info.text="Uncharted · choose a visible tile for ${NightWaypoint.name(slot)}"
            info.contentDescription=info.text
            caption.scrollTo(0,0)
            image.announceForAccessibility(info.text)
            return
        }
        // Disarm after one tap, so a subsequent pan or recenter cannot move it.
        pinMode(false)
        image.announceForAccessibility(chart.spoken(point.heading))
    }

    private fun pinStatus():String {
        for((index,choice) in slots.withIndex()) {
            val name=NightWaypoint.name(index)
            val mark=chart.waypoint(index)
            if(choice.isSelected!=(index==slot)) {
                choice.isSelected=index==slot
                FieldworkSkin.craftButton(choice,index==slot,menuTone=true)
            }
            choice.text=when {
                mark==null -> "$name+"
                chart.following==mark -> "★$name"
                else -> name.toString()
            }
            choice.contentDescription=if(mark==null) "Choose empty pin $name"
                else "Follow "+chart.spoken(mark.heading)
            choice.setTextColor(NightWaypoint.color(index))
        }
        val name=NightWaypoint.name(slot)
        val moving=chart.waypoint(slot)!=null
        erase.isEnabled=moving
        erase.contentDescription="Clear pin $name"
        stop.isEnabled=chart.guidance!=null || chart.clue!=null
        center.contentDescription="Set pin $name at center ${frame.x}, ${frame.y}"
        return "Tap to "+(if(moving) "move" else "set")+" $name · charted tiles"
    }

    private fun miniState() {
        showMini.text=if(chart.miniEnabled) "Minimap on" else "Minimap off"
        showMini.contentDescription=showMini.text
        showMini.isSelected=chart.miniEnabled
        showMini.setTextColor(if(chart.miniEnabled) FieldworkSkin.amber else FieldworkSkin.lilac)
    }

    fun place(follow:NightHeading?=null) {
        val w=window.window ?: return
        w.setDimAmount(.2f)
        w.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        w.setLayout(-1,-1)
        root.minimumHeight=(owner.window.decorView.height*.85f).roundToInt()
        if(follow!=null && chart.guidance===follow) {
            overview=false
            journalFocus=follow
        }
        refresh()
        image.post { if(window.isShowing) {
            draw()
            if(follow!=null && chart.guidance===follow)image.announceForAccessibility(chart.spoken(follow))
        } }
    }

    fun refresh() {
        title.text=if(chart.ready) (chart.currentSite?.let { "${it.title}  ·  " } ?: "")+
            "${chart.region}  ·  ${chart.x}, ${chart.y}"+
            (chart.depth?.let { "  ·  Depth $it" } ?: "")+
            (if(chart.tracksSites) "  ·  ${chart.sites.size}/${SitePage.count} sites" else "") else "Waiting for first sighting"
        spots.removeAllViews()
        fun add(label:String,x:Int,y:Int,color:Int,spoken:String?=null) {
            spots.addView(control("$label  $x, $y"){ go(x,y) }.apply {
                setTextColor(color)
                if(spoken!=null)contentDescription=spoken
            })
        }
        for(loc in chart.destinations) NightHeading.location(loc)?.let {
            add(loc.label,loc.x,loc.y,it.color)
        }
        for(note in chart.fieldNotes) add("Seen  ·  "+note.title,note.x,note.y,note.color)
        for(site in chart.sites) add("${site.code}  ${site.title}",site.x,site.y,site.color)
        for(pin in chart.flags) add((if(chart.bearing==pin) "★ " else "")+"M${pin.id}",
            pin.x,pin.y,NightChart.MARK_INK,chart.markSpoken(pin))
        for(loc in chart.landmarks) add(loc.label,loc.x,loc.y,0xff8fead9.toInt())
        draw()
    }

    private fun pan(x:Int,y:Int) {
        journalFocus=null
        frame=frame.copy(x=x.coerceIn(-1_000_096,1_000_096),y=y.coerceIn(-NightHeading.VERTICAL,NightHeading.VERTICAL-1))
        overview=false
        draw()
    }
    private fun go(x:Int,y:Int) {
        frame=NightChart.Viewport(x,y,.2f)
        pan(x,y)
    }
    private fun zoom(factor:Float) {
        journalFocus=null
        overview=false
        frame=frame.copy(step=(frame.step*factor).coerceIn(.125f,200_000f))
        draw()
    }

    private fun draw() {
        val width=image.width
        val height=image.height
        if(width<=0 || height<=0 || !window.isShowing) return
        // Never let a partially visible hint trail off after the legend.
        // The title row may carry the entire message when space permits.
        fun measured(view:TextView)=view.paint.measureText(view.text.toString())+
            view.paddingLeft+view.paddingRight
        gestureHint.visibility=if(measured(title)+measured(gestureHint)+dp(6)<=width)
            View.VISIBLE else View.GONE
        image.tooltipText=gestureHint.text
        val ratio=max(width/400f,height/216f)
        val w=(width/ratio).roundToInt().coerceIn(32,400)
        val h=(height/ratio).roundToInt().coerceIn(32,216)
        // Refit on a fold until a manual pan, zoom or another guide takes over.
        if(overview || journalFocus!==chart.guidance)journalFocus=null
        if(overview)frame=chart.fit(w,h)
        else journalFocus?.let { frame=chart.journalFrame(it,w,h) }
        val raster=pixels?.takeIf { it.width==w && it.height==h } ?:
            Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).also {
                pixels=it
                image.setImageDrawable(BitmapDrawable(owner.resources,it).apply { setFilterBitmap(false) })
            }
        painting++
        hits=if(editing) hits?.takeIf { it.width==w && it.height==h } ?: NightHits(w,h) else null
        val flagScale=ceil(info.textSize*.85f/(5f*ratio)).toInt().coerceIn(1,3)
        raster.setPixels(chart.pixels(w,h,frame,hits,flagScale),0,w,0,0,w,h)
        image.invalidate()
        val active=chart.guidance
        val available=chart.ready && (chart.fieldNotes.isNotEmpty() || chart.cairn!=null || !chart.fires?.bearings.isNullOrEmpty() || chart.tracksSites || chart.destinations.isNotEmpty() ||
            slots.indices.any { chart.waypoint(it)!=null })
        guide.visibility=if(available) View.VISIBLE else View.GONE
        guide.setTextColor(active?.color ?: FieldworkSkin.amber)
        val lead=chart.clue
        val spoken=active?.let(chart::spoken) ?: lead?.let { it.sign+". "+chart.clueText(it) }
        guide.tooltipText=if(chart.tracksSites)"Field notes and known destinations" else "Follow a known destination"
        guide.contentDescription=when {
            spoken!=null -> "Guide. $spoken Change or stop following."
            chart.tracksSites -> "Guide. Read field notes or follow a known destination."
            else -> "Guide. Choose a known destination."
        }
        val guidance=if(editing) pinStatus()+"  ·  " else ""
        val bearing=active?.let { chart.directions(it)+"  ·  " } ?: lead?.let { chart.clueBearing+"  ·  "+it.sign+"  ·  " }.orEmpty()
        info.setTextColor(if(editing) NightWaypoint.color(slot) else active?.color ?: 0xffb7e9e4.toInt())
        val span=(if(overview) (if(chart.tracksSites) "Overview" else "Session") else "Center ${frame.x}, ${frame.y}")+
            "  ·  ${(w*frame.step).roundToInt()} tiles across"
        val full=guidance+bearing+span
        // Keep heading and range first on large type. Retain the exact
        // offsets in the accessible description even in compact mode.
        val guideWidth=if(available) max(dp(48),guide.paint.measureText("Guide").roundToInt()+dp(20)) else 0
        val room=width-guideWidth-info.paddingLeft-info.paddingRight
        info.text=if(active!=null && !editing && info.paint.measureText(bearing)>room)
            chart.compass(active)+"  ·  ${active.title} at ${active.x}, ${active.y}  ·  "+span else full
        info.contentDescription=if(spoken==null) full else "$guidance$spoken $span"
        val action=if(editing) "Select to pin the center this session." else "Select to center on player."
        val prefix="Explored map. ${title.text}. $guidance"
        val message=SpannableString("$prefix$bearing$span. $action ${gestureHint.text}")
        if(spoken!=null) message.setSpan(TtsSpan.TextBuilder(spoken).build(),
            prefix.length,prefix.length+bearing.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        image.contentDescription=message
    }
}
