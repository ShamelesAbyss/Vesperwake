package com.shamelessabyss.vesperwake.core


/** Nonempty stock proof using actual movement, ray, and mining through natural seed terrain. */
fun checkEarnedInspectionStock() {
    val w=Sandbox.begin(FirstLightRoute.SEED)
    repeat(9) { w.tick(Input(1)) }
    for(row in 8..18) {
        val material=when(row) {8->Tile.MOSS; in 9..12->Tile.EARTH; in 13..17->Tile.STONE;else->Tile.LUMEN}
        check(w.tile(-2,row)==material)
        val ticks=w.requiredMiningTicks(material)
        repeat(ticks) { n ->
            w.tick()
            check(ToolRay.trace(w.x,w.y,0.0,1.0,1.0,w::tile).mine==ToolRay.Cell(-2,row))
            check(w.workMine(-2,row)==if(n==ticks-1) MineResult.MINED else MineResult.WORKING)
        }
    }
    repeat(48) { w.tick() }
    val before=w.encode()
    val stock=BackpackCatalog.read(w)
    val want=listOf(Tile.EARTH to 4,Tile.MOSS to 1,Tile.STONE to 5,Tile.LUMEN to 1)
    check(stock.materials.map{it.tile to it.count}==want && stock.equippedPick==BackpackCatalog.Tool.FIELD_PICK)
    val lumen=checkNotNull(stock.formula("kindle-lumen"))
    check(lumen.status==BackpackCatalog.Status.READY && lumen.outputQuantity==2 &&
        lumen.ingredients.associate { it.tile to it.required }==mapOf(Tile.MOSS to 1,Tile.STONE to 1,Tile.LUMEN to 1))
    check(lumen.maxBatch==1)
    val card=checkNotNull(MaterialInspection.read(stock,Tile.LUMEN,Tile.MOSS))
    check(card.count==1 && !card.selected && card.links.single().let {
        it.required==1 && it.produced==2 && it.netPerCraft==1 &&
        it.formula.status==BackpackCatalog.Status.READY
    })
    val separate=Sandbox.decode(before) // Discarded recipe validation only, never the inspector save.
    check(separate.craft(Recipe.KINDLE_LUMEN))
    check(listOf(Tile.EARTH,Tile.MOSS,Tile.STONE,Tile.LUMEN).map { separate.count(it) }==listOf(4,0,4,2))
    check(w.encode().contentEquals(before) && Sandbox.decode(before).encode().contentEquals(before))
    println("Read-only inspector fixture: seed=6 tick=${w.clockTicks} stock=$want Field Pick; untouched byte round-trip; Kindle clone net +1.")
}
