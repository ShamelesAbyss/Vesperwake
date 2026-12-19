package com.shamelessabyss.vesperwake

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.widget.Button
import android.widget.TextView

/** Shared expedition palette and focus treatment. Does not replace widgets or own input. */
internal object FieldworkSkin {
    val title=0xfff5eafa.toInt()
    val body=0xffe0d2eb.toInt()
    val amber=0xffffdda6.toInt()
    val dim=0xffbdaecf.toInt()
    val lilac=0xffd9c3f1.toInt()
    private val outline=0xff6b537f.toInt()

    private fun Context.dp(v:Int)=(resources.displayMetrics.density*v+.5f).toInt()

    fun decorateShown(dialog:AlertDialog, styleList:Boolean = false) {
        val root=dialog.window ?: return
        val ctx=dialog.context
        val shell=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf(
            0xff151020.toInt(),0xff241832.toInt(),0xff191223.toInt()
        )).apply {
            cornerRadius=ctx.dp(19).toFloat()
            setStroke(ctx.dp(1).coerceAtLeast(1),outline)
        }
        val seam=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(
            0x00bc68ec,0xffa371ca.toInt(),0xffd7ad81.toInt(),0x00d7ad81
        ))
        val cut=LayerDrawable(arrayOf(shell,seam)).apply {
            setLayerHeight(1,ctx.dp(2).coerceAtLeast(1))
            setLayerGravity(1,Gravity.TOP or Gravity.FILL_HORIZONTAL)
            setLayerInset(1,ctx.dp(22),ctx.dp(2),ctx.dp(22),0)
        }
        root.setBackgroundDrawable(cut)
        if (styleList) dialog.listView?.apply {
            divider=android.graphics.drawable.ColorDrawable(0x445f527d)
            dividerHeight=ctx.dp(1)
            selector=android.graphics.drawable.ColorDrawable(0x66593074)
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(amber)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(lilac)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(lilac)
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
        fun tile(a:Int,b:Int,edge:Int,stroke:Int):Drawable =
            GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(a,b)).apply {
                cornerRadius=ctx.dp(8).toFloat()
                setStroke(ctx.dp(stroke).coerceAtLeast(1),edge)
            }
        val state=StateListDrawable().apply {
            addState(intArrayOf(-android.R.attr.state_enabled),tile(0xff21192e.toInt(),0xff21192e.toInt(),0xff53445f.toInt(),1))
            addState(intArrayOf(android.R.attr.state_focused),tile(0xff472c61.toInt(),0xff37234f.toInt(),amber,2))
            addState(intArrayOf(),if(primary) tile(0xff48325b.toInt(),0xff342451.toInt(),amber,1)
                else if(menuTone) tile(0xf01c1632.toInt(),0xf0221a3d.toInt(),0xff967bb0.toInt(),1)
                else tile(0xff442a5c.toInt(),0xff37234f.toInt(),0xff9a74b6.toInt(),1))
        }
        button.background=InsetDrawable(RippleDrawable(ColorStateList.valueOf(0x66dfb2fc),state,
            tile(-1,-1,-1,1)),0,ctx.dp(4),0,ctx.dp(4))
        button.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),
            intArrayOf(dim,amber)))
        // Native button still owns its click, focus, and enabled state; no fixed text/height.
        button.minHeight=ctx.dp(48)
    }
}
