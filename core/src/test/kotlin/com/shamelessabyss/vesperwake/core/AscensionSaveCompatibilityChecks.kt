package com.shamelessabyss.vesperwake.core

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.util.Base64
import java.util.zip.CRC32

/**
 * Frozen synthetic Vesperwake v0.0.2 bytes from public release source
 * ac78ab186a250c5e454f94292793ff145c5417d3, compiled separately from this core.
 * Captured Sandbox.encode() and PortableWorldSave.encode() at:
 * - PortableMossboundJumpChecks.kt: checkpoint after earning the pick and 4 jump ticks.
 * - EarnedKindleBuildChecks.kt: committed after placing both earned shaft lamps.
 * The fixtures contain only game-generated data from seed 6; no user saves.
 */
internal fun checkVesperAscensionSaveCompatibility(onFrozen: ((ByteArray, ByteArray) -> Unit)?=null) {
    fun restore(raw: String, portable: String): Sandbox {
        val decoder = Base64.getDecoder()
        val bytes = decoder.decode(raw)
        val envelope = decoder.decode(portable)
        val crc = CRC32().apply { update(bytes, 0, bytes.size - 4) }
        check(ByteBuffer.wrap(bytes).getInt(bytes.size - 4) == crc.value.toInt())
        check(PortableWorldSave.encode(bytes).contentEquals(envelope))
        val document = PortableWorldSaveInput.read(ByteArrayInputStream(envelope))
        check(document.saveVersion == 3 && document.seed == 6L)
        check(document.originalBytes().contentEquals(bytes))
        onFrozen?.invoke(bytes.copyOf(),envelope.copyOf())
        return Sandbox.decode(document.originalBytes()).also { check(it.encode().contentEquals(bytes)) }
    }

    val jumping = restore(
        "VlNQUgAAAAMAAAAAAAAABr/4KPXCj1wpQCaEWhysCDC/zS8an752yAEAAAAAAAAAAAAAAAAAAAAAAAAABf////4AAAAIAP////4AAAAJAP////4AAAAKAP////4AAAALAP////4AAAAMAAAAAAAAAABSAQBu120=",
        "VldTRQEAAAB3Udao2kUDiYPqn7/Fra1B0zm4yWc3vewpKKN1Zt9NCoxWU1BSAAAAAwAAAAAAAAAGv/go9cKPXClAJoRaHKwIML/NLxqfvnbIAQAAAAAAAAAAAAAAAAAAAAAAAAAF/////gAAAAgA/////gAAAAkA/////gAAAAoA/////gAAAAsA/////gAAAAwAAAAAAAAAAFIBAG7XbQ==",
    )
    check(jumping.clockTicks == 82L && jumping.ownsMossboundPick && jumping.verticalVelocity < 0.0)
    check(jumping.requiredMiningTicks(Tile.STONE) == 7 && jumping.count(Tile.STONE) == 0)
    check(jumping.tile(-2, 8) == Tile.AIR && jumping.tile(-2, 12) == Tile.AIR)
    repeat(55) { jumping.tick(Input(jump = true)) }
    check(jumping.isGrounded && jumping.tile(-2, 13) == Tile.STONE)

    val lamps = restore(
        "VlNQUgAAAAMAAAAAAAAABr/4KPXCj1wpQDJG6XjU/g8AAAAAAAAAAAAAAAAAAAAABAAAAAQAAAAAAAAAC/////4AAAAIAP////4AAAAJAP////4AAAAKAP////4AAAALAP////4AAAAMAP////4AAAANBP////4AAAAOBP////4AAAAPAP////4AAAAQAP////4AAAARAP////4AAAASAAAAAAAAAACvAAV5JNQ=",
        "VldTRQEAAACtLPvNqOJTT8jcy74Xyw3FCu7MGudmJPkwBRuBHMZvroFWU1BSAAAAAwAAAAAAAAAGv/go9cKPXClAMkbpeNT+DwAAAAAAAAAAAAAAAAAAAAAEAAAABAAAAAAAAAAL/////gAAAAgA/////gAAAAkA/////gAAAAoA/////gAAAAsA/////gAAAAwA/////gAAAA0E/////gAAAA4E/////gAAAA8A/////gAAABAA/////gAAABEA/////gAAABIAAAAAAAAAAK8ABXkk1A==",
    )
    check(lamps.clockTicks == 175L && !lamps.ownsMossboundPick)
    check(lamps.lumenOriginAt(-2, 13) == LumenOrigin.INSTALLED_LAMP && lamps.lumenOriginAt(-2, 14) == LumenOrigin.INSTALLED_LAMP)
    check(lamps.count(Tile.MOSS) == 0 && lamps.count(Tile.EARTH) == 4)
    check(lamps.count(Tile.STONE) == 4 && lamps.count(Tile.LUMEN) == 0)
    check(lamps.tile(-2, 18) == Tile.AIR)
    println("ASCENSION_SAVE_COMPATIBILITY_PASS: two frozen v0.0.2 raw and portable saves, CRC, earned tool, held jump, installed lamps")
}
