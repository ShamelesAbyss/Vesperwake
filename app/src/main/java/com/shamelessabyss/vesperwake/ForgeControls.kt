// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.animation.ValueAnimator
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.core.view.ViewCompat

internal open class ForgeControls(val host:Activity) {
    protected val density=host.resources.displayMetrics.density
    protected val motion=ValueAnimator.areAnimatorsEnabled() && !ControlStore(host).read().reduceWeatherMotion
    protected val gold=FieldworkSkin.amber
    protected val mint=FieldworkSkin.seaGlass
    protected val ivory=FieldworkSkin.title
    protected val dusk=FieldworkSkin.dim
    protected val match=ViewGroup.LayoutParams.MATCH_PARENT
    protected val wrap=ViewGroup.LayoutParams.WRAP_CONTENT
    protected val artwork=ForgeArt()
    protected val sheet by lazy(LazyThreadSafetyMode.NONE) { HeroAtlas.base(host) }
    protected fun dp(n:Int)=(n*density+.5f).toInt()

    protected fun row()=LinearLayout(host).apply { gravity=Gravity.CENTER_VERTICAL }
    protected fun column()=LinearLayout(host).apply { orientation=LinearLayout.VERTICAL }
    protected fun LinearLayout.full(child:View,gap:Int=0){
        addView(child,LinearLayout.LayoutParams(match,wrap).apply { topMargin=dp(gap) })
    }
    protected fun LinearLayout.part(child:View,share:Float=1f,gap:Int=0) {
        addView(child,LinearLayout.LayoutParams(0,wrap,share).apply { marginStart=dp(gap) })
    }
    protected fun words(value:String,sp:Int=14,tone:Int=FieldworkSkin.body,display:Boolean=false)=TextView(host).apply {
        text=value
        textSize=sp.toFloat()
        if(display)typeface=Typeface.create("serif",Typeface.BOLD)
        setTextColor(tone)
        setLineSpacing(0f,1.04f)
    }
    protected fun heading(title:String)=words(title,19,gold,true).apply {
        ViewCompat.setAccessibilityHeading(this,true)
    }
    protected fun edit(label:String,hintText:String,length:Int,numeric:Boolean=false)=EditText(host).apply {
        contentDescription=label
        hint=hintText
        inputType=if(numeric) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions=EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        setSingleLine()
        textSize=if(numeric)14f else 16f
        filters=arrayOf(InputFilter.LengthFilter(length))
        minHeight=dp(48)
        setPadding(dp(11),dp(5),dp(10),dp(5))
        setHintTextColor(dusk)
        setTextColor(ivory)
        background=ForgeFrame(density)
    }
    protected fun action(label:String,highlight:Boolean=false,press:()->Unit)=Button(host).apply {
        isAllCaps=false
        text=label
        textSize=15f
        typeface=Typeface.create(if(highlight)"serif" else "sans-serif-medium",Typeface.BOLD)
        minWidth=0; minimumWidth=0
        minHeight=dp(48); minimumHeight=dp(48)
        setPadding(dp(7),dp(6),dp(7),dp(6))
        stateListAnimator=null
        background=ForgeFrame(density,highlight)
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),
            intArrayOf(dusk,if(highlight)gold else ivory)))
        setOnClickListener { press() }
    }
    protected fun toggle(label:String,enabled:Boolean,checked:Boolean,change:(Boolean)->Unit)=CheckBox(host).apply {
        text=label
        textSize=15f
        isEnabled=enabled
        isChecked=checked
        background=ForgeFrame(density)
        buttonTintList=null
        buttonDrawable=ForgeCheck(density)
        setTextColor(if(enabled)ivory else dusk)
        setPadding(dp(5),dp(6),dp(8),dp(6))
        minHeight=dp(48)
        setOnClickListener { change(isChecked) }
    }
    protected fun portrait(hero:HeroIdentity?)=HeroPreview(host,sheet,true).apply { show(hero) }
    protected fun scene(id:Int)=ImageView(host).apply {
        scaleType=ImageView.ScaleType.FIT_CENTER
        setImageBitmap(artwork.scene(id))
    }
    /** One labelled target per illustrated row. Children never intercept a
     * press, nor do they duplicate the action in TalkBack's focus order. */
    protected fun card(title:String,detail:String,visual:View?=null,selected:Boolean=false,
                       press:(()->Unit)?=null)=row().apply {
        setPadding(dp(10),dp(9),dp(10),dp(9))
        minimumHeight=dp(54)
        background=ForgeFrame(density)
        isSelected=selected
        if(visual!=null) {
            visual.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val hero=visual is HeroPreview
            addView(visual,LinearLayout.LayoutParams(dp(if(hero)56 else 78),dp(if(hero)76 else 52)))
        }
        part(column().apply {
            importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            full(words(title,16,if(selected)gold else ivory,true))
            if(detail.isNotBlank())full(words(detail,13,if(selected)mint else FieldworkSkin.body),2)
        },gap=if(visual!=null)10 else 0)
        if(press!=null) {
            isFocusable=true
            val marker=words(if(selected)"◆" else "›",if(selected)16 else 24,gold).apply {
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setPadding(dp(5),0,0,0)
            }
            addView(marker)
            setOnClickListener { press() }
            accessibilityDelegate=object:View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host,info)
                    info.className=Button::class.java.name
                }
            }
        }
        importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription=title+if(detail.isBlank())"" else ". "+detail
    }
    protected fun slider(index:Int,settings:IntArray,change:()->Unit)=column().apply {
        val title=ForgeSpec.names[index]
        background=ForgeFrame(density)
        setPadding(dp(11),dp(8),dp(11),dp(1))
        val value=words("",14,mint).apply {
            gravity=Gravity.END
            minimumWidth=paint.measureText("Standard").toInt()+dp(2)
        }
        val panel=this
        val control=SeekBar(host).apply {
            // Accessibility SET_PROGRESS and D-pad navigation use the same
            // signed steps as VWF1, including on API 26–29.
            min=-3
            max=3
            keyProgressIncrement=1
            progress=settings[index]
            contentDescription=title
            isFocusable=true
            setOnFocusChangeListener { _,focused -> panel.isSelected=focused }
            splitTrack=false
            progressTintList=ColorStateList.valueOf(mint)
            progressBackgroundTintList=ColorStateList.valueOf(0xff675281.toInt())
            thumbTintList=ColorStateList.valueOf(gold)
        }
        fun step(delta:Int)=action(if(delta<0)"−" else "+") {
            control.progress=(control.progress+delta).coerceIn(control.min,control.max)
        }.apply {
            contentDescription=if(delta<0)"Decrease $title" else "Increase $title"
            setPadding(0,0,0,0)
            textSize=18f
        }
        val less=step(-1)
        val more=step(1)
        fun sync() {
            val v=settings[index]
            value.text=when { v==0->"Standard"; v>0->"+$v"; else->"−${-v}" }
            val spoken=when { v==0->"Standard, zero"; v>0->"Plus $v"; else->"Minus ${-v}" }
            ViewCompat.setStateDescription(control,spoken)
            ViewCompat.setStateDescription(less,spoken)
            ViewCompat.setStateDescription(more,spoken)
            // Don't let keyboard focus jump out of the group when the
            // selected step button disables at the end of the range.
            if((v==control.min && less.hasFocus()) || (v==control.max && more.hasFocus()))
                control.requestFocus()
            less.isEnabled=v>control.min
            more.isEnabled=v<control.max
        }
        sync()
        control.setOnSeekBarChangeListener(object:SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar:SeekBar)=Unit
            override fun onStopTrackingTouch(bar:SeekBar)=Unit
            override fun onProgressChanged(bar:SeekBar,n:Int,user:Boolean) {
                if(settings[index]!=n){
                    settings[index]=n
                    sync()
                    change()
                }
            }
        })
        val name=words(title,15,ivory)
        // Reserve the widest value even away from zero. Avoid moving the
        // track out from under a finger when crossing Standard.
        full(object:LinearLayout(host) {
            init {
                importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                gravity=Gravity.CENTER_VERTICAL
                addView(name,LayoutParams(0,wrap,1f))
                addView(value)
            }
            override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int) {
                val needed=name.paint.measureText(title)+value.minimumWidth+dp(10)
                val stacked=needed>MeasureSpec.getSize(widthMeasureSpec)
                val mode=if(stacked)VERTICAL else HORIZONTAL
                if(orientation!=mode) {
                    orientation=mode
                    val lp=name.layoutParams as LayoutParams
                    lp.width=if(stacked)match else 0
                    lp.weight=if(stacked)0f else 1f
                }
                super.onMeasure(widthMeasureSpec,heightMeasureSpec)
            }
        })
        full(row().apply {
            val target=dp(48)
            addView(less,target,target)
            addView(control,LinearLayout.LayoutParams(0,target,1f))
            addView(more,target,target)
        },3)
    }
}
