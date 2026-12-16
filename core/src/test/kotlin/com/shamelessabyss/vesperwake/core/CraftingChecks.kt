package com.shamelessabyss.vesperwake.core
import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkCrafting() {
    fun fixture(moss: Int, earth: Int, stone: Int, lumen: Int): Sandbox {
        val saved = Sandbox(5).encode()
        val b = ByteBuffer.wrap(saved)
        b.position(41)
        b.putInt(moss).putInt(earth).putInt(stone).putInt(lumen)
        val crc = CRC32().apply { update(saved, 0, saved.size - 4) }
        b.putInt(saved.size - 4, crc.value.toInt())
        return Sandbox.decode(saved).also { check(saved.contentEquals(it.encode())) }
    }
    fun rejects(s: Sandbox, recipe: Recipe) {
        val before=s.encode()
        check(!s.canCraft(recipe) && !s.craft(recipe))
        check(before.contentEquals(s.encode()))
    }
    rejects(fixture(0,1,0,0),Recipe.PRESS_STONE)
    rejects(fixture(2,2,Sandbox.MAX_EDITS,1),Recipe.PRESS_STONE)
    rejects(fixture(2,1,2,0),Recipe.KINDLE_LUMEN)
    rejects(fixture(1,0,1,Sandbox.MAX_EDITS),Recipe.KINDLE_LUMEN)
    val i=fixture(1,2,0,Sandbox.MAX_EDITS-1)
    val before=i.encode()
    check(i.canCraft(Recipe.PRESS_STONE) && before.contentEquals(i.encode()))
    check(i.craft(Recipe.PRESS_STONE) && i.count(Tile.EARTH)==0 && i.count(Tile.STONE)==1)
    check(i.craft(Recipe.KINDLE_LUMEN))
    check(i.count(Tile.MOSS)==0 && i.count(Tile.STONE)==0 && i.count(Tile.LUMEN)==Sandbox.MAX_EDITS)
    check(Sandbox.decode(i.encode()).count(Tile.LUMEN)==Sandbox.MAX_EDITS)
    val world=Sandbox(7)
    val turf=(0..20).first { world.tile(0,it)==Tile.MOSS }
    check(world.mine(0,turf+1) && world.mine(0,turf+2))
    check(world.craft(Recipe.PRESS_STONE))
    check(world.place(1,turf-3,Tile.STONE))
    check(Sandbox.decode(world.encode()).tile(1,turf-3)==Tile.STONE)
    println("Craft transactions: costs, overflow, overlapping ingredient, use and v1 round trip passed")
}
