package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.MiningCapacityRemedy
import com.shamelessabyss.vesperwake.core.Sandbox
import com.shamelessabyss.vesperwake.core.Tile

/** Worker-owned text cache; held mining reuses the text while the inventory is unchanged. */
internal class MiningCapacityNotice {
    private var tile:Tile?=null
    private var earth=-1
    private var moss=-1
    private var stone=-1
    private var lumen=-1
    private var pick=false
    private var label="Stack full. Equip and place some first."

    fun read(world:Sandbox,blocked:Tile):String {
        val e=world.count(Tile.EARTH)
        val m=world.count(Tile.MOSS)
        val s=world.count(Tile.STONE)
        val l=world.count(Tile.LUMEN)
        val p=world.ownsMossboundPick
        if(tile==blocked && earth==e && moss==m && stone==s && lumen==l && pick==p) return label
        tile=blocked; earth=e; moss=m; stone=s; lumen=l; pick=p
        val advice=MiningCapacityRemedy.read(BackpackCatalog.fromStock(e,m,s,l,p),blocked)
        val name=when(advice?.placeable) {
            Tile.EARTH->"Earth"
            Tile.MOSS->"Moss"
            Tile.STONE->"Stone"
            Tile.LUMEN->"Lumen"
            else->null
        }
        val plan=when(advice?.workshopPlan) {
            BackpackCatalog.Plan.PRESS_STONE->"Press Stone"
            BackpackCatalog.Plan.KINDLE_LUMEN->"Kindle Lumen"
            BackpackCatalog.Plan.MOSSBOUND_PICK->"Mossbound Pick"
            null->null
        }
        label=when {
            name==null->"Stack full. Equip and place some first."
            plan==null->"$name full. Equip and place some."
            else->"$name full. Place some or craft $plan."
        }
        return label
    }
}
