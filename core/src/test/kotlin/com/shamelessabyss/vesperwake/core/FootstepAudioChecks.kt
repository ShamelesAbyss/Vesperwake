package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32

fun checkFootstepAudio() {
    val expected=listOf(GlassCue.STEP,GlassCue.STEP_MOSS,GlassCue.STEP_EARTH,
        GlassCue.STEP_STONE,GlassCue.STEP_STONE,GlassCue.STEP_STONE)
    for(tile in Tile.entries) check(FootstepAudio.materialCue(tile)==expected[tile.ordinal])

    // Real seed/save fixtures, with canonical edits clearing headroom. No alternate physics.
    fun fixture(material:Tile,ambiguous:Boolean=false,naturalOre:Boolean=false):Sandbox {
        val base=Sandbox(-73L)
        val col=-3
        val row=when {
            material==Tile.BEDROCK -> 128
            naturalOre -> (20..120).first { base.tile(col,it)==Tile.LUMEN }
            else -> -10
        }
        val edits=sortedMapOf<Long,Tile>()
        fun edit(x:Int,y:Int,t:Tile) {
            if(base.tile(x,y)!=t) edits[(x.toLong() shl 32) or (y.toLong() and 0xffffffffL)]=t
        }
        for(x in col-1..col+1) {
            edit(x,row-2,Tile.AIR); edit(x,row-1,Tile.AIR)
            if(material!=Tile.BEDROCK) edit(x,row,material)
        }
        val data=ByteArray(74+edits.size*9)
        val b=ByteBuffer.wrap(data)
        b.put(base.encode(),0,57)
        b.putDouble(16,if(ambiguous) col.toDouble() else col+.5)
        b.putDouble(24,row-.72); b.putDouble(32,0.0)
        b.putInt(edits.size)
        for((key,tile) in edits) b.putInt((key shr 32).toInt()).putInt(key.toInt()).put(tile.ordinal.toByte())
        b.putLong(0L).put(0.toByte())
        b.putInt(CRC32().apply { update(data,0,data.size-4) }.value.toInt())
        return Sandbox.decode(data)
    }
    fun observe(world:Sandbox,expectedCue:GlassCue?) {
        val saved=world.encode()
        repeat(8) { check(FootstepAudio.cue(world)==expectedCue) }
        check(saved.contentEquals(world.encode()))
        check(saved.contentEquals(Sandbox.decode(saved).encode()))
    }
    for(tile in Tile.entries) {
        val w=fixture(tile)
        if(tile==Tile.AIR) {
            check(!w.isGrounded); observe(w,null)
        } else {
            check(w.isGrounded && w.groundedCell()!=Long.MIN_VALUE)
            check((w.groundedCell() shr 32).toInt()==-3)
            observe(w,expected[tile.ordinal])
            w.tick() // Query also works after the real settling physics step.
            observe(w,expected[tile.ordinal])
        }
    }
    val ore=fixture(Tile.LUMEN,naturalOre=true)
    check(!ore.isPlacedLumen(-3,ore.groundedCell().toInt()))
    observe(ore,GlassCue.STEP_STONE)
    val ambiguous=fixture(Tile.MOSS,ambiguous=true)
    check(ambiguous.isGrounded && ambiguous.groundedCell()==Long.MIN_VALUE)
    observe(ambiguous,GlassCue.STEP)
    val jumping=fixture(Tile.MOSS)
    jumping.tick(Input(jump=true))
    check(!jumping.isGrounded); observe(jumping,null)

    val oldNames="STONE LUMEN PLACE ECHO ARCH EARTH MOSS STEP JUMP LAND CRAFT UI UI_BACK CREATURE ATTACK HIT GUARD DEFEAT LAMP_SETTLE HOME_TONE WAY_YOU_MADE".split(" ")
    val oldFrames=listOf(3528,7497,4410,6615,7938,3087,3307,2425,5292,4851,7938,2425,3087,11025,3528,5733,6174,15435,7056,9702,7938)
    check(GlassCue.entries.take(oldNames.size).map { it.name }==oldNames)
    check(GlassCue.entries.take(oldNames.size).map { it.frames }==oldFrames)
    val added=listOf(GlassCue.STEP_MOSS,GlassCue.STEP_EARTH,GlassCue.STEP_STONE)
    check(GlassCue.entries.drop(oldNames.size)==added)
    check(added.all { it.frames==2425 })
    // checkAudio covers deterministic/distinct WAVs, 301..22999 peaks and zero endpoints for all cues.
    val times=LongArray(GlassCue.entries.size) { Long.MIN_VALUE }
    val group=FootstepAudio.throttleCue(GlassCue.STEP)
    times[group.ordinal]=1000L
    for(cue in added+GlassCue.STEP) {
        check(FootstepAudio.throttleCue(cue)==GlassCue.STEP)
        val previous=times[FootstepAudio.throttleCue(cue).ordinal]
        check(1109L-previous<110L && 1110L-previous>=110L)
    }
    for(cue in GlassCue.entries.filter { it !in added }) check(FootstepAudio.throttleCue(cue)==cue)
    // Independent integration witness for the three sound slices. A shared
    // tread timestamp never replaces the actual gain weights or sound choice.
    val policy=AudioPolicy().apply { resume(); focusChanged(AudioFocusState.GAIN) }
    val settings=AudioSettings()
    val step=StereoGains.UNITY
    val landing=LandingAudio.gains(.1)
    val warning=PositionalAudio.gains(2.0,0.0)
    fun gains(w:StereoGains, options:AudioSettings=settings):Pair<Float,Float> {
        val normal=if(policy.canPlay) options.effective(AudioChannel.SFX)*.55f*policy.routeGain else 0f
        return w.leftAt(normal) to w.rightAt(normal)
    }
    val unweighted=gains(step)
    val impact=gains(landing)
    val directional=gains(warning)
    check(impact.first==impact.second && impact.first in 0f..<unweighted.first)
    check(directional.first in 0f..<directional.second && directional.second<unweighted.second)
    policy.focusChanged(AudioFocusState.DUCK)
    check(gains(landing)==(impact.first*.25f to impact.second*.25f))
    check(gains(warning)==(directional.first*.25f to directional.second*.25f))
    policy.focusChanged(AudioFocusState.GAIN)
    for(weights in listOf(step,landing,warning)) check(gains(weights,settings.copy(enabled=false))==(0f to 0f))
    policy.noisyRoute()
    for(weights in listOf(step,landing,warning)) check(gains(weights)==(0f to 0f))
    println("PRISMA_MIXED_CUES_PASS host: distinct tread, landing and warning behavior through duck/mute/route gates")
    println("MATERIAL_FOOTSTEPS_PASS all tiles, signed packed cells, seeded natural ore, ambiguity, airborne, unchanged saves/ordinals and shared STEP throttle")
}
