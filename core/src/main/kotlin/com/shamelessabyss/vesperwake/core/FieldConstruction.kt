package com.shamelessabyss.vesperwake.core

/** Construction consumes carried terrain directly, never a second inventory item. */
enum class FieldConstruction(val mossCost:Int,val stoneCost:Int) {
    TRAIL_CAMP(1,1);

    data class Quote(val construction:FieldConstruction,val moss:BackpackCatalog.Ingredient,
                     val stone:BackpackCatalog.Ingredient) {
        val ingredients:List<BackpackCatalog.Ingredient> get()=listOf(moss,stone)
        val materialsReady:Boolean get()=moss.missing==0 && stone.missing==0
    }

    /** Stock observation only. The worker still resolves the live site with campBuildCheck. */
    fun quote(catalog:BackpackCatalog.Snapshot):Quote {
        fun ingredient(tile:Tile,required:Int)=BackpackCatalog.Ingredient(tile,required,catalog.material(tile)?.count?:0)
        return Quote(this,ingredient(Tile.MOSS,mossCost),ingredient(Tile.STONE,stoneCost))
    }
}
