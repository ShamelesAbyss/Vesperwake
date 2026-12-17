package com.shamelessabyss.vesperwake.core

/** Read-only field inventory. No new persistence, equipment slots, or simulated resources. */
object BackpackCatalog {
    private val materials=listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN)
    enum class Tool { FIELD_PICK, MOSSBOUND_PICK }
    enum class Plan(val key:String, internal val recipe:Recipe?) {
        PRESS_STONE("press-stone",Recipe.PRESS_STONE),
        KINDLE_LUMEN("kindle-lumen",Recipe.KINDLE_LUMEN),
        MOSSBOUND_PICK("mossbound-pick",null)
    }
    enum class Status { READY, NEEDS_INGREDIENTS, OUTPUT_STACK_FULL, ALREADY_OWNED }
    data class Stack(val tile:Tile,val count:Int,val placeable:Boolean)
    data class Ingredient(val tile:Tile,val required:Int,val held:Int) {
        val missing:Int get()=(required-held).coerceAtLeast(0)
    }
    data class Formula(val plan:Plan,val ingredients:List<Ingredient>,val outputTile:Tile?,
                       val outputQuantity:Int,val outputTool:Tool?,val status:Status, val maxBatch:Int=0)
    data class Snapshot(val materials:List<Stack>,val equippedPick:Tool,val recipes:List<Formula>) {
        fun material(tile:Tile):Stack?=materials.firstOrNull{it.tile==tile}
        fun formula(key:String):Formula?=recipes.firstOrNull{it.plan.key==key}
    }

    fun read(world:Sandbox):Snapshot = project(world::count,world.ownsMossboundPick,world::maxCraftBatch)

    /** UI may project its immutable worker-published snapshot, never read live terrain. */
    fun fromStock(earth:Int,moss:Int,stone:Int,lumen:Int,ownsMossboundPick:Boolean):Snapshot {
        require(listOf(earth,moss,stone,lumen).all{it in 0..Sandbox.MAX_EDITS})
        fun count(tile:Tile)=when(tile) {
            Tile.EARTH->earth; Tile.MOSS->moss; Tile.STONE->stone; Tile.LUMEN->lumen
            Tile.AIR,Tile.BEDROCK->0
        }
        return project(::count,ownsMossboundPick){it.batchCapacity(::count)}
    }

    private fun project(count:(Tile)->Int,owned:Boolean,capacity:(Recipe)->Int):Snapshot {
        val stacks=materials.map{Stack(it,count(it),true)}
        val recipes=Plan.entries.map { plan ->
            val recipe=plan.recipe
            val costs=stacks.mapNotNull { stack ->
                val cost=recipe?.cost(stack.tile) ?: when(stack.tile) {
                    Tile.MOSS->1; Tile.STONE->2; else->0
                }
                if(cost<=0) null else Ingredient(stack.tile,cost,stack.count)
            }
            val max=if(recipe==null) {
                if(!owned && costs.all{it.missing==0}) 1 else 0
            } else capacity(recipe)
            val status=when {
                recipe==null && owned -> Status.ALREADY_OWNED
                costs.any{it.missing>0} -> Status.NEEDS_INGREDIENTS
                recipe!=null && max==0 -> Status.OUTPUT_STACK_FULL
                else -> Status.READY
            }
            Formula(plan,costs,recipe?.output,recipe?.units?:1,if(recipe==null) Tool.MOSSBOUND_PICK else null,status,max)
        }
        return Snapshot(stacks,if(owned) Tool.MOSSBOUND_PICK else Tool.FIELD_PICK,recipes)
    }
}
