// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.HotbarGlyph

private class ProductIcon(private val glyph:HotbarGlyph):Drawable() {
    private val painter=HotbarGlyphPainter()
    override fun draw(canvas:Canvas) {
        painter.draw(canvas,bounds.left.toFloat(),bounds.top.toFloat(),bounds.width().toFloat(),glyph,false,false)
    }
    override fun setAlpha(alpha:Int)=Unit
    override fun setColorFilter(filter:ColorFilter?)=Unit
    @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
}

internal fun TextView.product(plan:BackpackCatalog.Plan?) {
    val icon=plan?.let {
        val glyph=when(it) {
            BackpackCatalog.Plan.PRESS_STONE -> HotbarGlyph.STONE
            BackpackCatalog.Plan.KINDLE_LUMEN -> HotbarGlyph.LUMEN
            BackpackCatalog.Plan.MOSSBOUND_PICK -> HotbarGlyph.PICK
        }
        val size=(36*resources.displayMetrics.density+.5f).toInt()
        ProductIcon(glyph).apply { setBounds(0,0,size,size) }
    }
    compoundDrawablePadding=(10*resources.displayMetrics.density+.5f).toInt()
    setCompoundDrawablesRelative(icon,null,null,null)
}

/** Snapshot only. The worker still validates affordability when an action is taken. */
internal data class FieldworkChoice(val label:String,val recipe:BackpackCatalog.Plan?=null)

internal class FieldworkRows(context:Context, choices:Array<FieldworkChoice>, stock:BackpackCatalog.Snapshot):
    ArrayAdapter<FieldworkChoice>(context,android.R.layout.simple_list_item_1,choices) {
    private val descriptions=choices.map { choice ->
        val plan=choice.recipe ?: return@map choice.label
        val recipe=checkNotNull(stock.formula(plan.key))
        val status=when(recipe.status) {
            BackpackCatalog.Status.READY -> "Ready"
            BackpackCatalog.Status.OUTPUT_STACK_FULL -> "Stack full"
            BackpackCatalog.Status.ALREADY_OWNED -> "Already owned"
            BackpackCatalog.Status.NEEDS_INGREDIENTS -> "Missing materials"
        }
        val amounts=recipe.ingredients.joinToString(" · ") {
            it.tile.name.lowercase().replaceFirstChar(Char::uppercase)+" "+it.held+"/"+it.required
        }
        SpannableStringBuilder(choice.label).apply {
            append("\n")
            val start=length
            append(status).append(" · ").append(amounts)
            val tint=if(recipe.status==BackpackCatalog.Status.READY) 0xff9ee3cc.toInt() else FieldworkSkin.amber
            setSpan(ForegroundColorSpan(tint),start,length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    override fun getView(position:Int,convertView:View?,parent:ViewGroup):View {
        val row=super.getView(position,convertView,parent) as TextView
        FieldworkSkin.listRow(row)
        row.textSize=15f
        row.layoutParams?.height=ViewGroup.LayoutParams.WRAP_CONTENT
        row.product(getItem(position)?.recipe)
        row.text=descriptions[position]
        return row
    }
}
