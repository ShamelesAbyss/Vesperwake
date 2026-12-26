// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import com.shamelessabyss.vesperwake.VesperSurface.Kind

/** Shared expedition palette and focus treatment. Does not replace widgets or own input. */
internal object FieldworkSkin {
    val title=0xfff5eafa.toInt()
    val body=0xffe0d2eb.toInt()
    val amber=0xffffdda6.toInt()
    val dim=0xffbdaecf.toInt()
    val lilac=0xffd9c3f1.toInt()
    val seaGlass=0xffa1e4d7.toInt()

    private fun Context.dp(v:Int)=(resources.displayMetrics.density*v+.5f).toInt()

    // Retain native dismissal and callback ordering while allowing long action
    // labels, seeds and player-chosen names to span more than a single line.
    fun builder(owner:Context):AlertDialog.Builder =
        object:AlertDialog.Builder(owner,R.style.VesperFieldworkDialog) {
            override fun setItems(items:Array<out CharSequence>?,listener:DialogInterface.OnClickListener?):AlertDialog.Builder {
                if(items==null)return super.setItems(items,listener)
                val rows=object:ArrayAdapter<CharSequence>(context,android.R.layout.simple_list_item_1,items.toList()) {
                    override fun getView(position:Int,convert:View?,parent:ViewGroup):View {
                        val row=super.getView(position,convert,parent) as TextView
                        page(row)
                        listRow(row)
                        row.layoutParams?.height=ViewGroup.LayoutParams.WRAP_CONTENT
                        row.textSize=15f
                        return row
                    }
                }
                return setAdapter(rows,listener)
            }
        }

    fun decorateShown(dialog:AlertDialog, styleList:Boolean = false) {
        val root=dialog.window ?: return
        val ctx=dialog.context
        root.setBackgroundDrawable(VesperSurface(ctx,Kind.FRAME))
        // Keep Android's title, message, scrolling and button roles intact. Dynamic
        // inspector titles and assistive technology still address the same views.
        fun style(view:View) {
            when(view) {
                is AdapterView<*> -> Unit
                is ViewGroup -> for(i in 0 until view.childCount)style(view.getChildAt(i))
                is EditText -> input(view)
                is CheckBox -> {
                    view.buttonTintList=ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),
                        intArrayOf(android.R.attr.state_checked),intArrayOf()),intArrayOf(dim,seaGlass,amber))
                    view.setTextColor(colors(body))
                }
                is TextView -> when {
                    view.id==android.R.id.message -> {
                        view.setTextColor(body)
                        view.setLineSpacing(0f,1.09f)
                    }
                    view.id>0 && runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()=="alertTitle" ->
                        heading(view)
                }
            }
        }
        style(root.decorView)
        dialog.listView?.apply {
            divider=ColorDrawable(if(styleList)0x445f527d else 0x444d4060)
            dividerHeight=ctx.dp(1)
            selector=ColorDrawable(0x88726892.toInt())
        }
        val actions=mutableListOf<Button>()
        fun footer(id:Int) {
            val button=dialog.getButton(id) ?: return
            if(button.visibility!=View.VISIBLE)return
            craftButton(button,id==AlertDialog.BUTTON_POSITIVE)
            button.isAllCaps=false
            button.minWidth=ctx.dp(48)
            button.minimumWidth=ctx.dp(48)
            button.setPadding(ctx.dp(10),ctx.dp(6),ctx.dp(10),ctx.dp(6))
            actions.add(button)
        }
        footer(AlertDialog.BUTTON_POSITIVE)
        footer(AlertDialog.BUTTON_NEUTRAL)
        footer(AlertDialog.BUTTON_NEGATIVE)
        fitActions(actions)
    }

    // Android's action bar normally reserves just its first button's height
    // when stacked beside scrolling content. Reserve the measured stack on
    // taller screens, retaining a scrollable footer for very short windows.
    private fun fitActions(actions:List<Button>) {
        if(actions.size<2)return
        val bar=actions.first().parent as? LinearLayout ?: return
        val viewport=bar.parent as? ScrollView ?: return
        if(actions.any { it.parent!==bar })return
        val size=bar.resources.configuration
        val width=bar.context.dp((size.screenWidthDp-18).coerceAtLeast(48))
        bar.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED))
        val full=bar.measuredHeight+viewport.paddingTop+viewport.paddingBottom
        val room=bar.context.dp(maxOf(48,size.screenHeightDp*45/100))
        if(bar.orientation==LinearLayout.VERTICAL)viewport.minimumHeight=minOf(full,room)
    }

    fun heading(view:TextView)=with(view) {
        typeface=Typeface.create(Typeface.SERIF,Typeface.BOLD)
        setTextColor(amber)
        textSize=19f
        if(Build.VERSION.SDK_INT>=28)isAccessibilityHeading=true
    }

    fun input(view:EditText)=with(view) {
        background=VesperSurface(context,Kind.INK)
        setPadding(context.dp(12),context.dp(8),context.dp(12),context.dp(8))
        setTextColor(title)
        setHintTextColor(dim)
        minHeight=context.dp(48)
    }

    fun options(spinner:Spinner,labels:Array<String>)=with(spinner) {
        minimumHeight=context.dp(48)
        val arrow=VesperSurface(context,Kind.PICKER)
        if(layoutDirection==View.LAYOUT_DIRECTION_RTL)arrow.isAutoMirrored=true
        background=arrow
        setPaddingRelative(context.dp(12),0,context.dp(30),0)
        setPopupBackgroundDrawable(ColorDrawable(0xff211b32.toInt()))
        adapter=object:ArrayAdapter<String>(context,android.R.layout.simple_spinner_item,labels) {
            override fun getView(position:Int,convert:View?,parent:ViewGroup):View {
                val label=super.getView(position,convert,parent) as TextView
                label.setTextColor(seaGlass)
                label.setSingleLine(false)
                label.ellipsize=null
                label.textSize=16f
                label.setPadding(0,context.dp(5),0,context.dp(5))
                label.gravity=Gravity.START or Gravity.CENTER_VERTICAL
                return label
            }
        }.apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
    }

    private fun colors(color:Int)=ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),
        intArrayOf()),intArrayOf(dim,color))

    fun page(view:TextView,active:Boolean=false) {
        with(view) {
            background=InsetDrawable(VesperSurface(context,if(active)Kind.CURRENT else Kind.PAGE),
                context.dp(3),context.dp(2),context.dp(3),context.dp(2))
            setLineSpacing(0f,1.1f)
        }
    }

    fun listRow(view:TextView,available:Boolean=true) = with(view) {
        val pad=context.dp(14)
        setPadding(pad,context.dp(10),pad,context.dp(10))
        compoundDrawablePadding=context.dp(12)
        minHeight=context.dp(52)
        setSingleLine(false)
        maxLines=Int.MAX_VALUE
        ellipsize=null
        setTextColor(if(available) title else dim)
        isEnabled=available
    }

    fun recipeHeading(view:TextView) { view.setTextColor(title) }
    fun recipeBody(view:TextView) { view.setTextColor(body) }

    fun craftButton(button:Button,primary:Boolean=false,menuTone:Boolean=false) {
        val ctx=button.context
        val kind=if(primary)Kind.ACTION else if(menuTone)Kind.MENU else Kind.KEY
        val start=button.paddingStart
        val end=button.paddingEnd
        val top=button.paddingTop
        val bottom=button.paddingBottom
        button.background=InsetDrawable(VesperSurface(ctx,kind),ctx.dp(1),ctx.dp(2),ctx.dp(1),ctx.dp(2))
        button.setTextColor(colors(if(primary || menuTone)amber else title))
        // The map and kit rails set their own line counts and padding before
        // each tab highlight. Preserve that geometry when only the tint changes.
        if(menuTone)button.setPaddingRelative(start,top,end,bottom) else {
            button.setSingleLine(false)
            button.ellipsize=null
            button.setPadding(ctx.dp(12),ctx.dp(8),ctx.dp(12),ctx.dp(8))
        }
        // Native button still owns its click, focus, and enabled state; no fixed text/height.
        button.minHeight=ctx.dp(48)
    }
}
