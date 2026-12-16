package com.shamelessabyss.vesperwake.core

fun checkTrailmarks() {
    val flat: (Int, Int) -> Tile = { _, y -> if (y >= 1) Tile.EARTH else Tile.AIR }
    val pins = Trailmarks()
    val flag = checkNotNull(pins.placeAt(flat, 4, 0))
    check(pins.placeAt(flat, 4, 0) == flag && pins.list().size == 1)
    check(pins.placeAt(flat, 0, -2) == null)
    check(pins.routeAt(flat, 0, 0) == TrailRoute(flag, 4, 1))
    check(pins.routeAt(flat, 5, 0) == TrailRoute(flag, 1, -1))
    check(pins.routeAt(flat, 4, 0) == TrailRoute(flag, 0, 0) && pins.routeAt(flat, -20, 0) == null)
    val wall: (Int, Int) -> Tile = { x, y -> if (x == 2 || y >= 1) Tile.EARTH else Tile.AIR }
    val gap: (Int, Int) -> Tile = { x, y -> if (y >= (if (x == 2) 4 else 1)) Tile.EARTH else Tile.AIR }
    val ledge: (Int, Int) -> Tile = { x, y -> if (y >= (if (x == 2) 0 else 1)) Tile.EARTH else Tile.AIR }
    val ceiling: (Int, Int) -> Tile = { x, y -> if (y >= 1 || (x == 1 && y == -1)) Tile.EARTH else Tile.AIR }
    check(pins.routeAt(wall, 0, 0) == null && pins.routeAt(gap, 0, 0) == null)
    check(pins.routeAt(ledge, 0, 0) == null && pins.routeAt(ceiling, 0, 0) == null)
    for (x in 5..11) check(pins.placeAt(flat, x, 0) != null)
    check(pins.list().size == 8 && pins.placeAt(flat, 12, 0) == null)
    check(pins.remove(flag.id) && !pins.remove(flag.id) && pins.placeAt(flat, 12, 0) != null)
    fun ground(world: Sandbox, x: Int) = (1..18).first { world.tile(x, it) == Tile.MOSS }
    val seed = (0L..1024L).first { val s = Sandbox(it); s.weatherAt(1) == Weather.RAIN && ground(s, 1) == ground(s, 0) }
    val rain = Sandbox(seed)
    repeat(30) { rain.tick() }
    val rainPins = Trailmarks()
    val soil = ground(rain, 1)
    val side = checkNotNull(rainPins.placeAt(rain::tile, 1, soil - 1))
    val first = rainPins.route(rain)
    check(first?.mark == side && first === rainPins.route(rain))
    check(rain.workMine(1, soil) == MineResult.MINED && rainPins.route(rain) == null)
    repeat(30) { rain.tick() }
    check(rain.tile(1, soil) == Tile.MOSS && rainPins.route(rain)?.mark == side)
    check(Trailmarks().route(Sandbox.decode(rain.encode())) == null)
    println("Trailmarks: range, capacity, route bounds and real mine/regrowth invalidation passed")
}

fun checkFocusedTrailmarkArrival() {
    val world=Sandbox.begin(-117)
    repeat(40) { world.tick() }
    val marks=Trailmarks()
    check(marks.arrival(world)==null)
    val pin=checkNotNull(marks.place(world))
    check(marks.arrival(world)==pin)
    check(marks.focus(pin.id) && marks.arrival(world)==pin)
    val exact=world.encode()
    check(marks.arrival(Sandbox.decode(exact))==null)
    world.tick(Input(jump=true))
    var ambiguousFrames=0
    repeat(40) {
        val bearing=marks.focusedBearing(world)
        if(world.groundedCell()==Long.MIN_VALUE && bearing?.columns==0 && bearing.depth==0) {
            check(marks.arrival(world)==null)
            ambiguousFrames++
        }
        world.tick()
    }
    check(ambiguousFrames>0)
    val settled=world.encode()
    check(marks.arrival(world)==pin && world.encode().contentEquals(settled))
    repeat(30) {
        world.tick(Input(moveAxis=((4.5-world.x)/.11).coerceIn(-1.0,1.0)))
    }
    val alternate=checkNotNull(marks.place(world))
    check(alternate.id!=pin.id && marks.arrival(world)==null)
    check(marks.focus(alternate.id) && marks.arrival(world)==alternate)
    check(marks.focus(pin.id) && marks.arrival(world)==null)
    check(marks.focus(alternate.id) && marks.arrival(world)==alternate)
    check(world.mine(alternate.x,alternate.y+1) && marks.arrival(world)==null)
    check(marks.remove(alternate.id) && marks.arrival(world)==null)
    println("TRAILMARK_ARRIVAL_PASS: seed -117 grounded return, same-cell jump and foreign world denied")
}
