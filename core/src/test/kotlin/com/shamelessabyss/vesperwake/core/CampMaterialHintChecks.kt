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
    val rate=Recipe.PRESS_STONE.cost(Tile.EARTH)
    for(earth in 0..rate+1) for(moss in 0..2) for(stoneCount in 0..2) {
        val catalog=BackpackCatalog.fromStock(earth,moss,stoneCount,0,false)
        val guide=campMaterialGuidance(catalog)
        val quote=FieldConstruction.TRAIL_CAMP.quote(catalog)
        check(guide.showPressStone==(stoneCount==0))
        check(guide.text.contains("Materials ready")==quote.materialsReady)
        if(stoneCount==0) {
            check(guide.text.contains("Mine surface Moss") == (moss==0))
            check(guide.text.contains("enough Earth") == (earth>=rate))
            check(guide.text.contains("${rate-earth} more Earth") == (earth<rate))
            check(!guide.text.contains("footing"))
        }
    }
    val world=Sandbox.begin(6)
    val pristine=world.encode()
    check(campMaterialGuidance(BackpackCatalog.read(world)).showPressStone)
    check(world.encode().contentEquals(pristine))
    println("CAMP_MATERIAL_HINT_PASS: checked nine original stock combinations, 36 adaptive observations, exact Workshop cost and byte-neutral pristine world")
}
