package com.shamelessabyss.vesperwake

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import com.shamelessabyss.vesperwake.core.QuickUseChoices
import com.shamelessabyss.vesperwake.core.Tile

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
    return AlertDialog.Builder(context,R.style.VesperFieldworkDialog)
        .setTitle("Equip from pack")
        .setSingleChoiceItems(labels,options.indexOfFirst { it.selected }) { origin,index ->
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
