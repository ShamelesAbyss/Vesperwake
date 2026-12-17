package com.shamelessabyss.vesperwake.core

data class PackSnapshot(val earth:Int,val moss:Int,val stone:Int,val lumen:Int,val ownsPick:Boolean,
    val selected:HotbarGlyph?=null)
data class PackMaterial(val itemId:PackEquipment.ItemId,val glyph:HotbarGlyph,val count:Int,val note:String,val selected:Boolean) {
    val spoken:String get()="${glyph.label}, $count. $note"+if(selected) " Selected for building." else ""
}
data class FieldPack(val materials:List<PackMaterial>,val tools:List<PackEquipment.Tool>) {
    val hasMossboundPick:Boolean get()=tools.any { it.id==PackEquipment.ItemId.MOSSBOUND_PICK }

    companion object {
        const val TITLE="Field Pack"
        const val MATERIALS="Survey stock"
        const val TOOLS="Tool roll"
        const val EMPTY="No materials carried. Hold Use in Mine mode to gather your first earth."
        const val RECIPE_STONE="Press Stone: two Earth become one Stone."
        const val RECIPE_LUMEN="Kindle Lumen: spend one Moss, one Stone and one Lumen; receive two Lumen."
        fun read(source:PackSnapshot):FieldPack = read(BackpackCatalog.fromStock(source.earth,source.moss,
            source.stone,source.lumen,source.ownsPick),source.selected)

        /** The Android caller passes its one pinned modal snapshot; the Backpack never owns stock. */
        fun read(source:BackpackCatalog.Snapshot,selected:HotbarGlyph?):FieldPack {
            val inventory=PackEquipment.read(source)
            val stock=inventory.materials.filter { it.count>0 }.map { entry ->
                val (glyph,note)=when(entry.id) {
                    PackEquipment.ItemId.EARTH -> HotbarGlyph.EARTH to "Fill gaps or press into stone."
                    PackEquipment.ItemId.MOSS -> HotbarGlyph.MOSS to "A living material for camp and crafting."
                    PackEquipment.ItemId.STONE -> HotbarGlyph.STONE to "Solid building material and a camp footing."
                    PackEquipment.ItemId.LUMEN -> HotbarGlyph.LUMEN to "Mineral light for building and exploration."
                    PackEquipment.ItemId.FIELD_PICK,PackEquipment.ItemId.MOSSBOUND_PICK ->
                        error("Tools cannot appear as material stacks")
                }
                PackMaterial(entry.id,glyph,entry.count,note,glyph==selected)
            }
            return FieldPack(stock,inventory.tools)
        }
    }
}
