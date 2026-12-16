package com.shamelessabyss.vesperwake.core

import java.nio.file.Files

fun checkFirstLightRoute() {
    val root=Files.createTempDirectory("vesper-first-light")
    val original=WorldSlot.LEGACY; val target=WorldSlot.TWO
    val blocked=WorldSlot.THREE; val retained=WorldSlot.ONE
    val paths=listOf(root.resolve(original.basename),root.resolve(retained.basename),
        root.resolve(target.basename),root.resolve(target.basename+".new"),root.resolve(blocked.basename+".bak"))
    fun listing()=Files.list(root).use{items->items.map{it.fileName.toString()}.sorted().toList()}
    try {
        val legacy=Sandbox.begin(-19).also{w->repeat(65){w.tick()}}.encode()
        val other=Sandbox.begin(8).also{w->repeat(34){w.tick()}}.encode()
        val backup=Sandbox.begin(-7).encode()
        Files.write(paths[0],legacy); Files.write(paths[1],other); Files.write(paths[4],backup)
        val folder=SlotDirectory(root)
        val prior=listing(); val seedField=FirstLightRoute.SEED.toString()
        check(FirstLightRoute.SEED==6L && WorldSlots.parseSeed(seedField)==6L)
        check(FieldRoutePreset.fromSeedField(seedField)==FieldRoutePreset.FIRST_LIGHT)
        check(FieldRoutePreset.fromSeedField("42")==null && FieldRoutePreset.fromSeedField("-")==null)
        val road=FieldRoutePreset.VITRIAL_ROAD
        val roadSeed=road.seed.toString()
        check(road.seed==-8L && FieldRoutePreset.fromSeedField(roadSeed)==road)
        val roadDraft=checkNotNull(WorldSlots.draft(target,folder.files(target),roadSeed))
        check(roadDraft.encode().contentEquals(Sandbox.begin(road.seed).encode()) && prior==listing())
        println("VITRIAL_ROUTE_PREFILL_PASS: signed seed, ordinary world, zero file changes until Create")
        check(folder.open(target).state==SlotState.VACANT && folder.open(blocked).state==SlotState.READ_ONLY)
        val draft=checkNotNull(WorldSlots.draft(target,folder.files(target),seedField))
        val fresh=Sandbox.begin(6L)
        check(draft.encode().contentEquals(fresh.encode()) && prior==listing())
        check(folder.create(original,seedField).seed==-19L)
        check(folder.create(retained,seedField).seed==8L)
        check(folder.create(blocked,seedField).state==SlotState.READ_ONLY)
        check(prior==listing())
        val created=folder.create(target,seedField)
        val world=checkNotNull(created.world)
        check(created.seed==6L && created.mayAutosave && world.clockTicks==0L)
        check(world.encode().contentEquals(fresh.encode()))
        check(Files.readAllBytes(paths[2]).contentEquals(fresh.encode()) && Files.notExists(paths[3]))
        check(Files.readAllBytes(paths[0]).contentEquals(legacy) && Files.readAllBytes(paths[1]).contentEquals(other))
        check(Files.readAllBytes(paths[4]).contentEquals(backup))
        check(listing()==(prior+target.basename).sorted())
        check(folder.create(target,"7").seed==6L && Files.readAllBytes(paths[2]).contentEquals(fresh.encode()))
    } finally {
        for(path in paths) Files.deleteIfExists(path)
        Files.delete(root)
    }
    println("First Light: seed six prefill/draft non-writing, prior slots preserved, explicit pristine copy only")
}
