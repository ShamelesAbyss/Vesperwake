package com.shamelessabyss.vesperwake.core

fun checkCampMaterialHints() {
    val stone="Mine Stone or use Press Stone in the Workshop (2 Earth → 1 Stone)."
    val hints=listOf(
        "Need 1 Moss and 1 Stone. Mine surface Moss. $stone",
        "Need 1 Moss. Mine surface Moss.",
        "Need 1 Stone. $stone",
        "Materials ready. Find two naturally open tiles with solid footing."
    )
    for(moss in 0..2) for(stoneCount in 0..2) {
        val catalog=BackpackCatalog.fromStock(earth=0,moss=moss,stone=stoneCount,lumen=0,ownsMossboundPick=false)
        val quote=FieldConstruction.TRAIL_CAMP.quote(catalog)
        val expected=(if(moss>0) 2 else 0)+(if(stoneCount>0) 1 else 0)
        check(quote.materialHint()==hints[expected])
        check(quote.materialsReady==(expected==3))
        check(catalog.material(Tile.MOSS)?.count==moss && catalog.material(Tile.STONE)?.count==stoneCount)
    }
    println("CAMP_MATERIAL_HINT_PASS: checked nine stock combinations and exact Workshop cost")
}
