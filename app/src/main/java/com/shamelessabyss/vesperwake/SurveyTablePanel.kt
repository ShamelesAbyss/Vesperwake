package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.CartographersSeal
import com.shamelessabyss.vesperwake.core.SurveyColumnLayout
import com.shamelessabyss.vesperwake.core.SurveyContour
import com.shamelessabyss.vesperwake.core.SurveyTableExhibit

/** Read-only debug panel entered from the Journal; owns no world, save or gameplay input. */
internal fun surveyTablePanel(context:Context,exhibit:SurveyTableExhibit=SurveyTableExhibit.read()):ScrollView {
    fun dp(n:Int)=(n*context.resources.displayMetrics.density+.5f).toInt()
    val root=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    val chart=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL }
    root.addView(chart)
    var current=exhibit
    fun redraw(next:SurveyTableExhibit) {
        current=next
        chart.removeAllViews()
        chart.addView(surveyChartBody(context,next))
    }
    redraw(current)

    val controls=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(14),0,dp(14),dp(18))
    }
    fun word(value:String):TextView=TextView(context).apply {
        text=value; textSize=14f; setTextColor(0xffdacfe9.toInt())
        setPadding(0,dp(6),0,dp(8))
    }
    fun action(label:String)=Button(context).apply {
        text=label; isAllCaps=false; minHeight=dp(48)
    }
    val caption=word("Cartographer’s Seal")
    ViewCompat.setAccessibilityHeading(caption,true)
    controls.addView(caption)
    controls.addView(word("Share a preview recipe. This never opens or changes an expedition."))
    val seal=word(current.seal).apply {
        tag="survey-seal-code"
        typeface=Typeface.MONOSPACE
        setTextIsSelectable(true)
        visibility=View.GONE
    }
    val reveal=action("Show current seal")
    reveal.setOnClickListener {
        val show=seal.visibility!=View.VISIBLE
        seal.visibility=if(show) View.VISIBLE else View.GONE
        reveal.text=if(show) "Hide current seal" else "Show current seal"
    }
    controls.addView(reveal); controls.addView(seal)
    val input=EditText(context).apply {
        tag="survey-seal-input"
        hint="Paste a preview seal"
        setSingleLine(true)
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        // One excess character lets the codec explicitly reject a truncated paste.
        filters=arrayOf(InputFilter.LengthFilter(CartographersSeal.MAX_LENGTH+1))
        setTextColor(0xfff5eafa.toInt())
        setHintTextColor(0xffb8a8c8.toInt())
        minHeight=dp(48)
        visibility=View.GONE
    }
    val apply=action("Load preview from seal").apply { visibility=View.GONE }
    val status=word("").apply {
        tag="survey-seal-status"
        accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        visibility=View.GONE
    }
    val enter=action("Enter another seal")
    enter.setOnClickListener {
        val show=input.visibility!=View.VISIBLE
        input.visibility=if(show) View.VISIBLE else View.GONE
        apply.visibility=if(show) View.VISIBLE else View.GONE
        enter.text=if(show) "Close seal entry" else "Enter another seal"
        if(!show) status.visibility=View.GONE
    }
    apply.setOnClickListener {
        val next=SurveyTableExhibit.fromSeal(input.text.toString())
        if(next==null) {
            status.text="Unsupported or mistyped seal. The current preview is unchanged."
        } else {
            redraw(next)
            seal.text=current.seal
            status.text="Preview loaded. No expedition was opened."
        }
        status.visibility=View.VISIBLE
    }
    controls.addView(enter); controls.addView(input); controls.addView(apply); controls.addView(status)
    root.addView(controls)
    return ScrollView(context).apply {
        setBackgroundColor(0xff171321.toInt())
        addView(root)
    }
}

private fun surveyChartBody(context:Context,exhibit:SurveyTableExhibit):LinearLayout {
    fun dp(n:Int)=(n*context.resources.displayMetrics.density+.5f).toInt()
    val root=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL; setPadding(dp(14),dp(12),dp(14),dp(18)) }
    fun text(value:String,size:Float,color:Int)=TextView(context).apply {
        text=value; textSize=size; setTextColor(color); setPadding(0,0,0,dp(7))
    }
    val ivory=0xfff5eafa.toInt()
    val soft=0xffdacfe9.toInt()
    val amber=0xffffe1ae.toInt()
    root.addView(text(exhibit.heading,22f,ivory).apply {
        ViewCompat.setAccessibilityHeading(this,true)
    })
    root.addView(text(SurveyTableExhibit.NOTICE,16f,amber))
    root.addView(text(exhibit.scope,15f,soft))
    root.addView(text("Seed: ${exhibit.seedLabel}",14f,soft))

    val specimen=SurveyExhibitView(context,exhibit.contour)
    root.addView(specimen,LinearLayout.LayoutParams(-1,dp(150).coerceAtLeast(105)))
    root.addView(text("Broken marks: Glassblight shallow crust potential. Curved marks: Hushwell deep attenuation potential. Inactive signals remain unmarked.",14f,soft))
    val status=text("",16f,ivory)
    val previous=Button(context).apply { minHeight=dp(48) }
    val next=Button(context).apply { minHeight=dp(48) }
    root.addView(status)
    // Vertical native actions: each wraps at large font rather than competing for half the width.
    root.addView(previous); root.addView(next)
    val inspector=SurveyLegendBinding(exhibit.cursor(),status,previous,next,specimen::select)
    specimen.bind(inspector)
    return root
}

internal class SurveyExhibitView(context:Context,private val contour:SurveyContour):View(context) {
    private val painter=SurveyContourPainter()
    private val ink=Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xffffdaa2.toInt(); strokeWidth=2f }
    private var selected:Int?=null
    private var tap:SurveyConfirmedTap?=null

    init {
        isFocusable=false // Enabled only once there is a drawable specimen.
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO // exact data is available through accessible native controls
    }
    fun select(slot:Int?) { if(selected!=slot) { selected=slot; invalidate() } }
    fun bind(binding:SurveyLegendBinding) {
        tap=SurveyConfirmedTap(ViewConfiguration.get(context).scaledTouchSlop.coerceIn(0,160).toFloat()) { x ->
            binding.selectAt(x,width,height)
        }
        setOnKeyListener { _,_,event -> binding.onKey(event) }
    }

    override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
        super.onMeasure(widthMeasureSpec,heightMeasureSpec)
        if(!SurveyColumnLayout.drawable(measuredWidth,measuredHeight,contour.columns)) setMeasuredDimension(measuredWidth,0) // Native text/controls remain.
    }
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int) {
        super.onSizeChanged(w,h,oldw,oldh)
        // A pointer anchored to the old pixels must not select a different column after resize.
        tap?.cancel()
        isFocusable=SurveyColumnLayout.drawable(w,h,contour.columns)
    }
    override fun onWindowFocusChanged(hasWindowFocus:Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if(!hasWindowFocus) tap?.cancel()
    }
    override fun onDetachedFromWindow() {
        tap?.cancel()
        super.onDetachedFromWindow()
    }
    override fun onDraw(canvas:Canvas) {
        super.onDraw(canvas)
        if(!SurveyColumnLayout.drawable(width,height,contour.columns)) return
        painter.draw(canvas,contour,width,height)
        val slot=selected ?: return
        val inset=SurveyColumnLayout.inset(width,height)
        val x=inset+(width-2f*inset)*(slot+.5f)/contour.columns
        canvas.drawLine(x,height*.10f,x,height*.945f,ink)
    }
    override fun onTouchEvent(event:MotionEvent):Boolean {
        val gate=tap ?: return false
        if(!SurveyColumnLayout.drawable(width,height,contour.columns)) { gate.cancel(); return false }
        if(gate.observe(event)) performClick()
        // ScrollView may intercept a scroll and issue CANCEL; no parent interception is blocked.
        return true
    }
    override fun performClick():Boolean {
        super.performClick()
        return true
    }
}
