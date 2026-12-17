package com.shamelessabyss.vesperwake

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckedTextView
import com.shamelessabyss.vesperwake.core.QuickUseChoices
import com.shamelessabyss.vesperwake.core.Tile

/** Keep native choice semantics, but never marquee or shrink the stock/current label. */
internal fun fieldworkChoiceRows(context:Context,labels:Array<String>):ArrayAdapter<String> =
    object:ArrayAdapter<String>(context,android.R.layout.simple_list_item_single_choice,labels) {
        override fun getView(position:Int,convertView:View?,parent:ViewGroup):View =
            (super.getView(position,convertView,parent) as CheckedTextView).apply {
                setSingleLine(false)
                setHorizontallyScrolling(false)
                maxLines=Int.MAX_VALUE
                ellipsize=null
                minHeight=maxOf(minHeight,(48*resources.displayMetrics.density+.5f).toInt())
            }
    }

/** The checked row is a draft. Neither opening nor staging a row changes gameplay. */
internal fun packEquipDialog(
    context:Context,
    options:List<QuickUseChoices.Option>,
    upgradedPick:Boolean,
    owns:(DialogInterface)->Boolean,
    equip:(Tile)->Unit,
    cancel:()->Unit
):AlertDialog {
    val labels=options.map { choice ->
        val title=when(choice.tile) {
            Tile.AIR->if(upgradedPick) "Mine · Mossbound Pick" else "Mine · Field pick"
            Tile.EARTH->"Earth · ${choice.count} available"
            Tile.MOSS->"Moss · ${choice.count} available"
            Tile.STONE->"Stone · ${choice.count} available"
            Tile.LUMEN->"Lumen · ${choice.count} available"
            Tile.BEDROCK->error("Bedrock is not an equip choice")
        }
        title+if(choice.selected) " · Current" else ""
    }.toTypedArray()
    var draft:Tile?=null
    val builder=AlertDialog.Builder(context,R.style.VesperFieldworkDialog)
    return builder.setTitle("Equip from pack")
        .setSingleChoiceItems(fieldworkChoiceRows(builder.context,labels),options.indexOfFirst { it.selected }) { origin,index ->
            if(owns(origin)) {
                // Zero stock is displayed, not a policy change: the Hotbar permits readying
                // a build mode before stock is acquired, and the world still checks every use.
                draft=options.getOrNull(index)?.tile
                (origin as AlertDialog).getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=draft!=null
            }
        }
        .setNegativeButton("Cancel") { origin,_->if(owns(origin)) cancel() }
        .setPositiveButton("Equip") { origin,_->if(owns(origin)) draft?.let(equip) }
        .create()
}
