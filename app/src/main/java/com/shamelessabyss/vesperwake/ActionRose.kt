// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.view.*
import android.widget.*
import kotlin.math.*

/** A short-lived chooser. Only the host can supply or perform an action.
 * Contextual verbs are ephemeral and never occupy saved favorite slots. */
internal object ActionRose {
    private const val STORE="field_action_rose"
    private const val ORDER="stars"
    private val names=arrayOf("Trail","Grove","Dig","Market","River","Kit","Cabin","","Loft","Build",
        "House plan","Pack","Map","Journal")
    internal fun name(id:Int)=names[id]
    private fun fixed(id:Int)=id in names.indices && names[id].isNotEmpty()

    // Slots 23..25 are positions, never stable identities. Snapshot the
    // verb that supplied the label. A favorite still stores only its route.
    internal fun glyph(id:Int,road:WaterRoad?):Int {
        if(id==22)return ActionRoseArt.FISH
        if(id !in 23..25 || road==null)return id
        return when(road.slot(id-20)) {
            80 -> if((road.wild?.get(22) ?: 0) and 2!=0)ActionRoseArt.DRILL else ActionRoseArt.CUT
            81,82,99 -> ActionRoseArt.CHIME
            83,92 -> ActionRoseArt.LIFT
            84 -> ActionRoseArt.CUT
            85 -> ActionRoseArt.HUNT
            86,87,88 -> ActionRoseArt.STRIKE
            89 -> ActionRoseArt.RELIC
            90 -> ActionRoseArt.ESCAPE
            91 -> ActionRoseArt.HERB
            93 -> ActionRoseArt.DRILL
            94 -> ActionRoseArt.LAMP
            95 -> ActionRoseArt.CENTER
            96 -> 9
            97 -> ActionRoseArt.ECHO
            98 -> ActionRoseArt.WAX
            in 100..119 -> ActionRoseArt.HERB
            else -> id
        }
    }

    internal fun localTerms(road:WaterRoad?):String? {
        val p=road?.wild ?: return null
        if(road.roots?.open!=false || p[0]!=0x574c4431 || p[14]!=0 || p[26]==90)return null
        if(road.slot(4)==81 && road.slot(5)==82)return "Chime · 3 stone · Null or Rot is permanent"
        val terms=mutableListOf<String>()
        if(road.passingGarden) {
            val kind=if(SeamGarden.echo(p))"Nullbloom" else "Gilded Rot"
            val brew=if(SeamGarden.echo(p))"Echo" else "Wax"
            terms.add("$kind · One lamp on each side for $brew")
        }
        if(road.slot(3)==96)terms.add("Seal · 1 Lumen")
        when(road.slot(5)) {
            85 -> if(p[11] in 1..10)terms.add("Hunt · ${road.offering(p[11])} on claim")
            93 -> terms.add("Forge drill · 12 stone + 1 Lumen")
            94 -> terms.add("Lamp · 1 earth + 1 stone")
            97,98 -> if(p[22] and 1==0 && SeamGarden.wayside(p))
                terms.add("Brew · One extra life in a hunt within 30 seconds")
        }
        if(road.slot(4)==99)terms.add("Chime · 3 stone")
        return terms.takeIf { it.isNotEmpty() }?.joinToString(if(road.passingGarden)"\n" else "     ")
    }

    // Keep both irreversible choices together in All, alongside the price.
    internal fun wheelEligible(id:Int,road:WaterRoad?)=
        id !in 23..25 || road==null || when(road.slot(id-20)) {
            81,82,93,96,99 -> false
            else -> true
        }

    fun dialog(context:Context,selected:Int,enabled:IntArray,drawer:Boolean=false,animate:Boolean=true,
               haptics:Boolean=false,extra:Map<Int,String> = emptyMap(),road:WaterRoad?=null,onChoose:(Int)->Unit):AlertDialog {
        val routes=enabled.filter(::fixed).distinct()
        // Keep local discoveries on the wheel even with five favorites.
        // An active movement or fishing command still has priority.
        val local=road!=null && road.slot(5) in listOf(85,97,98)
        val order:Iterable<Int> = if(local)listOf(21,22,25,23,24) else (21..25)
        val current=order.mapNotNull { id->
            extra[id]?.trim()?.takeIf { it.isNotEmpty() }?.let { id to it }
        }.toMap()
        val choices=current.keys+routes
        val prefs=context.getSharedPreferences(STORE,Context.MODE_PRIVATE)
        val stars=prefs.getString(ORDER,"").orEmpty().split(',').mapNotNull(String::toIntOrNull)
            .filter(::fixed).distinct().toMutableList()
        val quick=current.keys.filter { wheelEligible(it,road) }
        fun wheel():List<Int> = (quick.take(1)+stars.filter { it in routes }+routes+
            quick).distinct().take(6)
        val root=RosePanel(context,drawer,animate,haptics)
        val window=AlertDialog.Builder(context,android.R.style.Theme_Material_Dialog_Alert)
            .setView(root).create()
        var taken=false
        fun pick(id:Int) {
            if(taken || id !in choices || !window.isShowing)return
            taken=true
            window.dismiss()
            onChoose(id)
        }
        fun loadWheel() {
            root.populate(wheel(),current,selected,road,::pick)
        }
        loadWheel()
        root.onWheel={ loadWheel(); root.open(false) }
        root.close={ window.cancel() }
        if(road?.passingGarden==true)root.garden(SeamGarden.echo(checkNotNull(road.wild)))
        val terms=localTerms(road)
        if(choices.isEmpty())root.guide("No actions available here.")
        else if(terms!=null)root.guide(terms)
        else if(current.isEmpty())root.guide("Star a favorite to keep it on the wheel.")
        for(id in choices) {
            val label=current[id] ?: names[id]
            root.entry(id,glyph(id,road),label,id==selected,id in stars,{pick(id)}) { pinned->
                stars.remove(id)
                if(pinned)stars.add(0,id)
                prefs.edit().putString(ORDER,stars.joinToString(",")).apply()
                // A fold may bring the wheel back without a button press.
                loadWheel()
            }
        }
        window.setCanceledOnTouchOutside(true)
        window.setOnKeyListener { _,code,event->
            if(code!=KeyEvent.KEYCODE_BACK || !root.canReturn() || drawer)false else {
                if(event.action==KeyEvent.ACTION_UP && !event.isCanceled)root.onWheel()
                true
            }
        }
        window.setOnShowListener {
            // Leave the outdoor corners visible around the compass.
            window.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            root.arrive()
        }
        return window
    }
}

private fun Context.dp(amount:Int)=(resources.displayMetrics.density*amount).roundToInt()
private const val paper=0xfffaeddb.toInt()
private const val honey=0xfff6c57f.toInt()
private const val brass=0xffa26654.toInt()
private const val mint=0xff98eed3.toInt()
private const val night=0xff151127.toInt()
private const val frost=0xffb3a6d5.toInt()

private fun Canvas.stamp(ink:Paint,rect:RectF,id:Int,cx:Float,cy:Float,side:Float) {
    val half=side*.5f
    rect.set(cx-half,cy-half,cx+half,cy+half)
    ink.isFilterBitmap=false
    ink.alpha=255
    drawBitmap(ActionRoseArt.icon(id),null,rect,ink)
}

/** Each petal is a separate focusable Android control. Its illustration
 * and label share the same physical target, including at large densities. */
@Suppress("ViewConstructor")
private class RoseKey(context:Context,val icon:Int,val caption:String,private val petal:Boolean,
                      private val haptics:Boolean,private val art:Int=icon,private val tap:(RoseKey)->Unit):Button(context,null,0) {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign=Paint.Align.CENTER
        typeface=Typeface.create("sans-serif-medium",Typeface.BOLD)
    }
    private val target=RectF()
    private val dp=resources.displayMetrics.density
    private val font=dp*resources.configuration.fontScale
    private var line1=""
    private var line2=""
    private var textHeight=0f
    init {
        setPadding(0,0,0,0)
        minWidth=0
        minHeight=0
        background=null
        isFocusable=true
        isHapticFeedbackEnabled=haptics
        contentDescription=caption
        setOnClickListener {
            if(isAttachedToWindow && isShown) {
                if(haptics)performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                tap(this)
            }
        }
    }
    fun pin(active:Boolean) {
        isSelected=active
        contentDescription=if(active)"Unstar $caption" else "Star $caption"
        invalidate()
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        if(!petal)return
        val label=if(icon==10)"Plan" else caption
        letters.textSize=min(font*14f,h*.22f)
        val split=if(icon>=21 && letters.measureText(label)>w*.88f)label.indices.filter { label[it].isWhitespace() }
            .minByOrNull { abs(label.length/2-it) } else null
        line1=if(split!=null)label.substring(0,split).trim() else label
        line2=if(split!=null)label.substring(split+1).trim() else ""
        val limit=w*.86f
        letters.textSize=min(font*14f,h*(if(line2.isEmpty()).22f else .178f))
        val measured=max(letters.measureText(line1),letters.measureText(line2))
        if(measured>limit)letters.textSize=max(11f*dp,letters.textSize*limit/measured)
        // Long contextual names retain their full label in the drawer and
        // accessibility tree. The compact ribbon never spills into a peer.
        fun fit(text:String):String {
            if(letters.measureText(text)<=limit)return text
            val k=letters.breakText(text,true,limit-letters.measureText("…"),null)
            return text.take(k).trimEnd()+"…"
        }
        line1=fit(line1)
        line2=fit(line2)
        textHeight=letters.descent()-letters.ascent()
    }
    override fun onDraw(c:Canvas) {
        val w=width.toFloat()
        val h=height.toFloat()
        val cx=w*.5f
        val down=isPressed
        val focus=isFocused || down
        val pinned=icon==ActionRoseArt.PIN
        val edge=when { focus->mint;isSelected->honey;else->0xff9e83ac.toInt() }
        val light=if(focus)0xff225e68.toInt() else if(isSelected)0xff7f444e.toInt() else 0xff353059.toInt()
        val saved=c.save()
        if(down)c.translate(0f,dp*1.5f)
        val stripe=if(!petal)0f else textHeight*(if(line2.isEmpty())1 else 2)+dp*3
        val cy=(h-stripe)*.5f
        val radius=min(w*.46f,cy-dp)
        fun round(r:Float,color:Int) {
            ink.color=color
            c.drawCircle(cx,cy,r,ink)
        }
        if(petal || focus || icon==ActionRoseArt.CLOSE) {
            round(radius,night)
            round(radius-dp,if(isSelected)0xffda8853.toInt() else edge)
            round(radius-dp*3,night)
            round(radius-dp*4,light)
            ink.style=Paint.Style.STROKE
            ink.strokeWidth=dp*1.3f
            ink.color=if(isSelected)0xfffb9b61.toInt() else 0xff655284.toInt()
            c.drawArc(cx-radius+4*dp,cy-radius+4*dp,cx+radius-4*dp,cy+radius-4*dp,22f,136f,false,ink)
            ink.color=if(isSelected || focus)paper else 0xffd9c8dc.toInt()
            c.drawArc(cx-radius+2*dp,cy-radius+2*dp,cx+radius-2*dp,cy+radius-2*dp,203f,119f,false,ink)
            ink.style=Paint.Style.FILL
            if(isSelected)for(i in 0..1) {
                val x=cx+(if(i==0)-1 else 1)*(radius-dp*2)
                ink.color=night
                c.drawRect(x-dp*3,cy-dp*4,x+dp*3,cy+dp*4,ink)
                ink.color=honey
                c.drawRect(x-dp,cy-dp*4,x+dp,cy+dp*4,ink)
                c.drawRect(x-dp*3,cy-dp,x+dp*3,cy+dp,ink)
            }
        }
        val stamp=if(pinned && !isSelected)ActionRoseArt.UNPIN else art
        c.stamp(ink,target,stamp,cx,cy,radius*(if(petal)1.64f else 1.25f))
        if(petal) {
            val top=h-stripe
            val cut=dp*3
            ink.color=if(isSelected || focus)edge else 0xff8d6784.toInt()
            c.drawRect(cut,top,w-cut,h,ink)
            c.drawRect(0f,top+cut,w,h-cut,ink)
            ink.color=if(isSelected)0xff522d43.toInt() else 0xff201934.toInt()
            c.drawRect(cut+dp,top+dp,w-cut-dp,h-dp,ink)
            c.drawRect(dp,top+cut+dp,w-dp,h-cut-dp,ink)
            ink.color=if(isSelected)honey else frost
            val middle=(top+h)*.5f
            c.drawRect(dp,middle-dp,dp*3,middle+dp,ink)
            c.drawRect(w-dp*3,middle-dp,w-dp,middle+dp,ink)
            letters.color=if(isSelected)honey else if(focus)mint else paper
            val baseline=top+1.5f*dp-letters.ascent()
            c.drawText(line1,cx,baseline,letters)
            if(line2.isNotEmpty())c.drawText(line2,cx,baseline+textHeight,letters)
        }
        c.restoreToCount(saved)
    }
}

private class RosePanel(context:Context,drawer:Boolean,private val motion:Boolean,private val haptics:Boolean)
    :FrameLayout(context) {
    var onWheel:()->Unit={}
    var close:()->Unit={}
    private val wheel=Wheel(context)
    private val list=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    private val scroll=ScrollView(context).apply { addView(list) }
    private val drawerPanel=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        background=VesperSurface(context,VesperSurface.Kind.FRAME)
        setPadding(context.dp(10),context.dp(16),context.dp(10),context.dp(10))
    }
    private val wheelKey=RoseKey(context,ActionRoseArt.WHEEL,"Show action wheel",false,haptics) { onWheel() }
    private var all=drawer
    private var room=false

    init {
        val size=context.dp(48)
        val head=LinearLayout(context)
        head.gravity=Gravity.CENTER_VERTICAL
        head.addView(wheelKey,size,size)
        head.addView(TextView(context).apply {
            text="Quick actions"
            typeface=Typeface.create("serif",Typeface.BOLD)
            textSize=18f
            gravity=Gravity.CENTER
            setTextColor(honey)
            if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
        },LinearLayout.LayoutParams(0,-2,1f))
        head.addView(closeKey(),size,size)
        drawerPanel.addView(head,-1,-2)
        drawerPanel.addView(View(context).apply { setBackgroundColor(brass) },-1,context.dp(1))
        drawerPanel.addView(scroll,LinearLayout.LayoutParams(-1,0,1f))
        addView(wheel)
        addView(drawerPanel)
    }
    private fun closeKey()=RoseKey(context,ActionRoseArt.CLOSE,"Close actions",false,haptics){ close() }
    // A pocket illustration of the recipe, shown only when the player
    // asks to inspect a flower. It never has a hit target or live state.
    fun garden(echo:Boolean) {
        list.addView(object:View(context) {
            val ink=Paint(0)
            val rect=RectF()
            val petal=if(echo)0xffb794ff.toInt() else 0xfff99855.toInt()
            val rim=if(echo)0xffa2ecff.toInt() else 0xffffe494.toInt()
            override fun onDraw(c:Canvas) {
                val s=minOf(height/42f,width/194f)
                val save=c.save()
                c.translate(width*.5f,0f)
                c.scale(s,s)
                fun pixel(x:Int,y:Int,w:Int,h:Int,color:Int) {
                    ink.color=color
                    c.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),ink)
                }
                pixel(-67,33,134,2,0xff47385a.toInt())
                pixel(-1,23,2,10,mint)
                for(sign in -1..1 step 2) {
                    val offset=c.save()
                    c.scale(sign.toFloat(),1f)
                    pixel(1,31,5,2,0xff5dad9e.toInt())
                    pixel(4,29,6,2,0xff5dad9e.toInt())
                    pixel(7,27,4,2,mint)
                    pixel(13,33,22,1,0xff957090.toInt())
                    pixel(45,33,19,1,honey)
                    pixel(70,32,6,2,brass)
                    pixel(79,32,2,2,honey)
                    pixel(22,18,16,1,0xff72516a.toInt())
                    pixel(25,16,5,5,petal)
                    pixel(26,17,3,3,rim)
                    pixel(38,12,2,2,honey)
                    pixel(73,20,2,6,honey)
                    pixel(71,22,6,2,honey)
                    pixel(68,12,2,2,rim)
                    c.stamp(ink,rect,ActionRoseArt.LAMP,54f,19f,30f)
                    c.restoreToCount(offset)
                }
                c.stamp(ink,rect,if(echo)ActionRoseArt.ECHO else ActionRoseArt.WAX,0f,14f,28f)
                c.restoreToCount(save)
            }
        },-1,context.dp(42))
    }
    fun guide(message:String) {
        list.addView(TextView(context).apply {
            setPadding(context.dp(10),context.dp(8),context.dp(10),context.dp(8))
            setTextColor(frost)
            text=message
            textSize=14f
            gravity=Gravity.CENTER
        },-1,-2)
    }
    fun entry(id:Int,art:Int,label:String,current:Boolean,pinned:Boolean,pick:()->Unit,pin:(Boolean)->Unit) {
        val row=LinearLayout(context).apply { gravity=Gravity.CENTER_VERTICAL }
        val action=object:TextView(context) {
            val ink=Paint(0).apply {isFilterBitmap=false}
            val tile=RectF()
            override fun onDraw(c:Canvas) {
                val glow=isPressed || isFocused
                val rim=when {
                    glow -> paper
                    current || art==ActionRoseArt.CHIME -> honey
                    art==ActionRoseArt.HUNT -> 0xffff9789.toInt()
                    id>=21 -> mint
                    else -> 0xff87729e.toInt()
                }
                val size=context.dp(36).toFloat()
                val x=context.dp(27).toFloat()
                val y=height*.5f
                ink.color=rim
                c.drawCircle(x,y,size*.57f,ink)
                ink.color=night
                c.drawCircle(x,y,size*.53f,ink)
                c.stamp(ink,tile,art,x,y,size*.91f)
                super.onDraw(c)
            }
            override fun getAccessibilityClassName():CharSequence=Button::class.java.name
        }.apply {
            background=VesperSurface(context,when {
                current -> VesperSurface.Kind.CURRENT
                art==ActionRoseArt.HUNT -> VesperSurface.Kind.MENU
                id>=21 -> VesperSurface.Kind.ACTION
                else -> VesperSurface.Kind.PAGE
            })
            isSelected=current
            text=label
            gravity=Gravity.CENTER_VERTICAL
            minimumHeight=context.dp(54)
            setPadding(context.dp(54),context.dp(6),context.dp(20),context.dp(6))
            setTextColor(when {
                current || art==ActionRoseArt.CHIME -> honey
                art==ActionRoseArt.HUNT -> 0xffffb9a5.toInt()
                id>=21 -> mint
                else -> paper
            })
            if(id>=21)typeface=Typeface.create("serif",Typeface.BOLD)
            textSize=16f
            isFocusable=true
            setOnClickListener {
                if(isAttachedToWindow && isShown) {
                    if(haptics)performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    pick()
                }
            }
        }
        row.addView(action,LinearLayout.LayoutParams(0,-2,1f))
        if(id<21) {
            row.addView(RoseKey(context,ActionRoseArt.PIN,label,false,haptics) {
                it.pin(!it.isSelected)
                pin(it.isSelected)
            }.apply { this.pin(pinned) },context.dp(50),context.dp(50))
        }
        list.addView(row,-1,-2)
        list.addView(View(context),-1,context.dp(3))
    }
    fun populate(ids:List<Int>,extra:Map<Int,String>,selected:Int,road:WaterRoad?,pick:(Int)->Unit) {
        wheel.removeAllViews()
        for(id in ids) {
            val label=extra[id] ?: ActionRose.name(id)
            val key=RoseKey(context,id,label,true,haptics,ActionRose.glyph(id,road)){ pick(id) }
            key.isSelected=id==selected
            wheel.addView(key)
        }
        wheel.addView(RoseKey(context,ActionRoseArt.ALL,"All",true,haptics){ open(true) }
            .apply {contentDescription="All actions and favorites"})
        wheel.addView(closeKey())
    }
    fun open(drawer:Boolean) {
        all=drawer
        refresh()
        requestLayout()
        arrive()
    }
    fun arrive() {
        if(!motion)return
        val panel=if(drawerPanel.visibility==VISIBLE)drawerPanel else wheel
        panel.animate().cancel()
        panel.alpha=.68f
        panel.scaleX=.95f
        panel.scaleY=.95f
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(125).start()
    }
    fun canReturn()=all && room
    private fun refresh() {
        wheel.visibility=if(room && !all)VISIBLE else GONE
        drawerPanel.visibility=if(room && !all)GONE else VISIBLE
        wheelKey.visibility=if(room)VISIBLE else GONE
    }
    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
        val w=resolveSize(context.dp(400),widthMeasureSpec)
        val h=resolveSize(context.dp(410),heightMeasureSpec)
        val side=min(w,h)
        room=side>=context.dp(270) && resources.configuration.fontScale<=1.4f && wheel.childCount>2
        refresh()
        val panel=if(all || !room)drawerPanel else wheel
        val wide=if(panel===wheel)side else min(context.dp(440),w)
        val tall=if(panel===wheel)side else h
        panel.measure(MeasureSpec.makeMeasureSpec(wide,MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(tall,MeasureSpec.EXACTLY))
        setMeasuredDimension(w,h)
    }
    override fun onLayout(changed:Boolean,left:Int,top:Int,right:Int,bottom:Int) {
        val panel=if(all || !room)drawerPanel else wheel
        val x=(width-panel.measuredWidth)/2
        val y=(height-panel.measuredHeight)/2
        panel.layout(x,y,x+panel.measuredWidth,y+panel.measuredHeight)
    }
}

/** Six evenly spaced compass bearings and a seventh target in the hub.
 * Entirely replace the wheel with native scrolling rows if it won't fit. */
private class Wheel(context:Context):FrameLayout(context) {
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG)
    private val density=resources.displayMetrics.density
    private var light:RadialGradient?=null
    init { setWillNotDraw(false) }

    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
        val side=min(MeasureSpec.getSize(widthMeasureSpec),MeasureSpec.getSize(heightMeasureSpec))
        val key=min((side*.27f).roundToInt(),context.dp(100))
        for(i in 0 until childCount) {
            val size=if(i==childCount-1)context.dp(48) else key
            val spec=MeasureSpec.makeMeasureSpec(size,MeasureSpec.EXACTLY)
            getChildAt(i).measure(spec,spec)
        }
        setMeasuredDimension(side,side)
    }
    override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int) {
        val n=childCount-2
        val radius=width*.342
        val center=width*.5
        for(i in 0 until childCount) {
            val v=getChildAt(i)
            val size=v.measuredWidth
            val angle=if(i<n)2*PI*i/n-(if(n==2)0.0 else PI*.5) else 0.0
            val x=when(i) {
                n+1->width-size
                n->(center-size*.5).roundToInt()
                else->(center+cos(angle)*radius-size*.5).roundToInt()
            }
            val y=when(i) {
                n+1->0
                n->(center-size*.5).roundToInt()
                else->(center+sin(angle)*radius-size*.5).roundToInt()
            }
            v.layout(x,y,x+size,y+size)
        }
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        light=if(w==0)null else RadialGradient(w*.5f,h*.5f,w*.5f,
            intArrayOf(0xff332e64.toInt(),0xff211c43.toInt(),0xff161332.toInt(),0x00161332),
            floatArrayOf(.02f,.58f,.94f,1f),Shader.TileMode.CLAMP)
    }
    override fun onDraw(c:Canvas) {
        val mid=width*.5f
        val unit=width/192f
        val saved=c.save()
        ink.shader=light
        c.drawCircle(mid,mid,mid,ink)
        c.translate(mid,mid)
        ink.shader=null
        ink.style=Paint.Style.STROKE
        ink.strokeWidth=density*1.25f
        fun orbit(r:Int,color:Int) {
            ink.color=color
            c.drawCircle(0f,0f,r*unit,ink)
        }
        orbit(89,brass);orbit(87,honey);orbit(84,0xff754c63.toInt())
        orbit(67,0xff423450.toInt());orbit(45,0xff624970.toInt());orbit(33,0xff998192.toInt())
        ink.style=Paint.Style.FILL
        // Engraved minute marks and star dust between the six bearings.
        for(j in 0..59) {
            val major=j%5==0
            ink.color=if(major)honey else 0xff896073.toInt()
            c.drawRect(-unit*.45f,(if(major)79 else 81)*unit,unit*.45f,84*unit,ink)
            val at=unit*(34+(j*19)%43)
            if(!major) {
                ink.color=if(j%4==0)0xffb28b9e.toInt() else 0xff64547e.toInt()
                c.drawRect(-unit*.5f,at,unit*.5f,at+unit,ink)
            }
            c.rotate(6f)
        }
        for(j in 0..11) {
            ink.color=if(j%2==0)brass else 0xff695272.toInt()
            c.drawRect(-.5f*unit,28*unit,.5f*unit,86*unit,ink)
            if(j%2!=0) {
                ink.color=brass
                c.drawRect(-2*unit,73*unit,2*unit,84*unit,ink)
                c.drawRect(-4*unit,76*unit,4*unit,81*unit,ink)
                ink.color=honey
                c.drawRect(-unit,72*unit,unit,85*unit,ink)
                c.drawRect(-3*unit,78*unit,3*unit,79*unit,ink)
                ink.color=mint
                c.drawRect(-unit,40*unit,unit,49*unit,ink)
                c.drawRect(-3*unit,43*unit,3*unit,46*unit,ink)
                ink.color=night
                c.drawRect(-unit,44*unit,unit,45*unit,ink)
            }
            c.rotate(30f)
        }
        c.restoreToCount(saved)
    }
}
