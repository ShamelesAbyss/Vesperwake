package com.shamelessabyss.vesperwake.core

data class PackSnapshot(val earth:Int,val moss:Int,val stone:Int,val lumen:Int,val ownsPick:Boolean,
    val selected:HotbarGlyph?=null)
data class PackMaterial(val glyph:HotbarGlyph,val count:Int,val note:String,val selected:Boolean) {
    val spoken:String get()="${glyph.label}, $count. $note"+if(selected) " Selected for building." else ""
}
data class FieldPack(val materials:List<PackMaterial>,val hasMossboundPick:Boolean) {
    companion object {
        const val TITLE="Field Pack"
        const val MATERIALS="Survey stock"
        const val TOOLS="Tool roll"
        const val EMPTY="No materials carried. Hold Use in Mine mode to gather your first earth."
        const val RECIPE_STONE="Press Stone: two Earth become one Stone."
        const val RECIPE_LUMEN="Kindle Lumen: spend one Moss, one Stone and one Lumen; receive two Lumen."
        // Available equipment is derived from verified ownership, not hotbar selection.
        fun read(source:PackSnapshot):FieldPack {
            val stock=ArrayList<PackMaterial>(4)
            fun add(glyph:HotbarGlyph,quantity:Int,note:String) {
                if(quantity>0) stock.add(PackMaterial(glyph,quantity,note,glyph==source.selected))
            }
            add(HotbarGlyph.EARTH,source.earth,"Fill gaps or press into stone.")
            add(HotbarGlyph.MOSS,source.moss,"A living material for camp and crafting.")
            add(HotbarGlyph.STONE,source.stone,"Solid building material and a camp footing.")
            add(HotbarGlyph.LUMEN,source.lumen,"Mineral light for building and exploration.")
            return FieldPack(stock,source.ownsPick)
        }
    }
}
