package com.shamelessabyss.vesperwake.core

/** A read-only projection of existing inventory state. Does not equip, spend, or introduce slots. */
object PackEquipment {
    enum class ItemId(val key:String) {
        EARTH("material.earth"), MOSS("material.moss"), STONE("material.stone"), LUMEN("material.lumen"),
        FIELD_PICK("tool.field-pick"), MOSSBOUND_PICK("tool.mossbound-pick")
    }
    enum class ToolRole { EFFECTIVE_IN_MINE, STARTER_REPLACED }
    data class Material(val id:ItemId,val tile:Tile,val count:Int,val capacity:Int,val placeable:Boolean)
    data class Tool(val id:ItemId,val role:ToolRole)
    data class View(val materials:List<Material>,val tools:List<Tool>)

    private val starter=Tool(ItemId.FIELD_PICK,ToolRole.EFFECTIVE_IN_MINE)
    private val replaced=Tool(ItemId.FIELD_PICK,ToolRole.STARTER_REPLACED)
    private val upgraded=Tool(ItemId.MOSSBOUND_PICK,ToolRole.EFFECTIVE_IN_MINE)

    fun read(snapshot:BackpackCatalog.Snapshot):View {
        val materials=snapshot.materials.map { stack ->
            val id=when(stack.tile) {
                Tile.EARTH -> ItemId.EARTH
                Tile.MOSS -> ItemId.MOSS
                Tile.STONE -> ItemId.STONE
                Tile.LUMEN -> ItemId.LUMEN
                Tile.AIR,Tile.BEDROCK -> error("Only carried materials belong in the pack")
            }
            Material(id,stack.tile,stack.count,Sandbox.MAX_EDITS,stack.placeable)
        }
        val tools=when(snapshot.equippedPick) {
            BackpackCatalog.Tool.FIELD_PICK -> listOf(starter)
            BackpackCatalog.Tool.MOSSBOUND_PICK -> listOf(replaced,upgraded)
        }
        return View(materials,tools)
    }
}
