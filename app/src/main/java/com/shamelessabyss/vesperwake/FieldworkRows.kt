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

internal data class FieldworkChoice(val label:String, val recipe:BackpackCatalog.Plan?=null)

/** Snapshot only. The worker still validates eligibility; non-recipe actions have no recipe evidence. */
internal class FieldworkRows(context:Context, private val options:List<FieldworkChoice>, stock:BackpackCatalog.Snapshot):
    ArrayAdapter<String>(context,android.R.layout.simple_list_item_1,options.map { it.label }) {
    private val descriptions=options.map { choice ->
        val plan=choice.recipe ?: return@map SpannableStringBuilder(choice.label)
        val recipe=stock.formula(plan.key) ?: return@map SpannableStringBuilder(choice.label)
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
        val pad = (14 * row.resources.displayMetrics.density + .5f).toInt()
        val vertical = (10 * row.resources.displayMetrics.density + .5f).toInt()
        row.setPadding(pad,vertical,pad,vertical)
        row.layoutParams?.height=ViewGroup.LayoutParams.WRAP_CONTENT
        row.setSingleLine(false)
        row.maxLines=Int.MAX_VALUE
        row.ellipsize=null
        row.minHeight=(52 * row.resources.displayMetrics.density + .5f).toInt()
        row.setTextColor(FieldworkSkin.title)
        row.textSize=15f
        row.product(options.getOrNull(position)?.recipe)
        row.text=descriptions.getOrNull(position) ?: getItem(position)
        return row
    }
}
