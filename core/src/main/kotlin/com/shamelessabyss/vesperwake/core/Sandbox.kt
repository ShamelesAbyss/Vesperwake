package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.floor

enum class MineResult { REJECTED, ALREADY_WORKED, WORKING, MINED, EDIT_LIMIT, STOCK_LIMIT, INSUFFICIENT_TOOL, VEIN_LIMIT }
enum class Weather { CLEAR, RAIN }
enum class Tile { AIR, MOSS, EARTH, STONE, LUMEN, BEDROCK }
enum class LumenOrigin { NATURAL_ORE, INSTALLED_LAMP }
enum class PlacementStatus { READY, INVALID_MATERIAL, OUT_OF_REACH, NO_STOCK, OCCUPIED, BODY_OVERLAP, EDIT_LIMIT }
enum class SwitchbackStatus { READY, INVALID_DIRECTION, OUT_OF_REACH, NEEDS_STONE, OCCUPIED, UNSUPPORTED, HEADROOM, BODY_OVERLAP, EDIT_LIMIT }
enum class CampBuildStatus { READY, OUT_OF_REACH, NEEDS_MATERIALS, OCCUPIED, EXCAVATED, UNSUPPORTED, BODY_OVERLAP, EDIT_LIMIT }
/** One deliberate attempt; never infer a committed placement from a reticle preview. */
sealed interface PlacementResult {
    data object Placed:PlacementResult
    data class Rejected(val status:PlacementStatus):PlacementResult {
        init { require(status!=PlacementStatus.READY) }
    }
}
data class Input(val move: Int = 0, val jump: Boolean = false, val moveAxis: Double = move.coerceIn(-1,1).toDouble())

enum class Recipe(val output: Tile, val units: Int) {
    PRESS_STONE(Tile.STONE, 1), KINDLE_LUMEN(Tile.LUMEN, 2);
    fun cost(tile: Tile): Int = when (this) {
        PRESS_STONE -> if (tile == Tile.EARTH) 2 else 0
        KINDLE_LUMEN -> if (tile == Tile.MOSS || tile == Tile.STONE || tile == Tile.LUMEN) 1 else 0
    }

    internal fun batchCapacity(count:(Tile)->Int):Int {
        var limit=Sandbox.MAX_EDITS
        for(i in Tile.MOSS.ordinal..Tile.LUMEN.ordinal) {
            val tile=Tile.entries[i]
            val held=count(tile)
            val required=cost(tile)
            if(held<required) return 0
            val delta=(if(tile==output) units else 0)-required
            // Require the recipe's original input before each step. A self-producing
            // ingredient can be a prerequisite without being depleted by every craft.
            limit=minOf(limit,when {
                delta>0 -> (Sandbox.MAX_EDITS-held)/delta
                delta<0 -> 1+(held-required)/(-delta)
                else -> Sandbox.MAX_EDITS
            })
        }
        return limit
    }
}


/** Optional single-authority native Rust engine delegate for VesperWorld. */
interface NativeWorldAuthority {
    fun generatedElevation(x:Int):Int? = null
    fun projectedTile(x:Int,y:Int):Tile? = null
    fun stepTick(moveAxis: Double, jumpPressed: Boolean, outPose3: DoubleArray, outMeta3: LongArray): Int
    fun workMine(tx: Int, ty: Int): Int
    /** Optional work completed on the held seam, immediately after WORKING. */
    fun stoneProgress(tx:Int,ty:Int):Int=0
    fun place(tx: Int, ty: Int, tileOrdinal: Int): Int
    fun craft(recipeOrdinal: Int, amount: Int): Boolean
    fun craftPick(): Boolean
    fun buildCamp(x0: Int, y0: Int): Boolean
    fun buildSwitchback(x0: Int, y0: Int, dir: Int): Boolean
    fun pilotCut(tx: Int, ty: Int, dir: Int): Boolean
    fun spendLumen(): Boolean
    fun readSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int
    fun encode(): ByteArray?
}

/** Tiles are sampled on demand; immutable seed plus a bounded edit journal owns terrain state. */
class Sandbox(val seed: Long) {
    companion object {
        const val SWITCHBACK_STONE_COST = 3
        const val HZ = 60
        const val MAX_EDITS = 8192
        private const val MAX_DEPLETED_VEINS = 20480
        private val continentalHeights = intArrayOf(512, 768, 1024, 1536, 2048, 3072, 4096)

        internal fun validVeinFrame(counts: Int, length: Int, continental: Boolean): Boolean {
            val edits = counts and 65535
            val veins = counts ushr 16
            return edits <= MAX_EDITS && veins in 1..MAX_DEPLETED_VEINS &&
                length == VeinPositions.size(edits, veins, continental)
        }
        const val DAY_TICKS = 14_400L
        const val WEATHER_TICKS = 1_800L
        const val MAX_SAVE_LENGTH = 104 + 9 * MAX_EDITS
        private const val LIMIT = 1_000_000
        // Match the inclusive right-edge collision sample on freshly decoded poses.
        private const val BODY_RIGHT_EDGE = .279999
        private const val MAGIC = 0x56535052
        private val tiles = Tile.entries
        private fun crc(bytes: ByteArray, length: Int) = CRC32().apply { update(bytes, 0, length) }.value.toInt()
        /** New expeditions start on nearby natural footing. Decoded positions are never relocated. */
        fun begin(seed: Long): Sandbox {
            val world = Sandbox(seed)
            for (width in 3 downTo 1) {
                for (distance in 0..48) {
                    for (direction in -1..1 step 2) {
                        if (distance == 0 && direction == 1) continue
                        val x = distance * direction
                        val surface = world.surface(x)
                        if ((x-width..x+width).all { world.surface(it) == surface }) {
                            world.x = x + .5
                            world.y = surface - 1.0
                            return world
                        }
                    }
                }
            }
            return world
        }
        fun decode(bytes: ByteArray): Sandbox = decodeSnapshot(bytes, continentalMirror = false)

        internal fun decodeNativeSlotMirror(bytes: ByteArray): Sandbox =
            if (ContinentalSlotSave.matches(bytes))
                decodeSnapshot(ContinentalSlotSave.innerSnapshot(bytes), continentalMirror = true, size = bytes[32].toInt()).also {
                    it.savedForge=ContinentalSlotSave.verifiedForge(bytes)
                    it.savedTerrainProfile=ContinentalSlotSave.verifiedProfile(bytes)
                    it.savedDiscoveryCount=ContinentalSlotSave.verifiedDiscoveryCount(bytes)
                    it.savedAffliction=ContinentalSlotSave.verifiedAffliction(bytes)
                    it.savedHunts=ContinentalSlotSave.verifiedHunts(bytes)
                }
            else decode(bytes)

        private fun decodeSnapshot(bytes: ByteArray, continentalMirror: Boolean, size: Int = -1): Sandbox {
            require(bytes.size in 65..MAX_SAVE_LENGTH)
            val b = ByteBuffer.wrap(bytes)
            require(b.getInt(bytes.size - 4) == crc(bytes, bytes.size - 4))
            require(b.int == MAGIC)
            val version = b.int; require(version in 1..6)
            val world = Sandbox(b.long)
            world.continentalMirror = continentalMirror
            world.x = b.double; world.y = b.double; world.vy = b.double
            val jump = b.get().toInt()
            require(jump in 0..1); world.jumpHeld = jump == 1
            for (i in Tile.MOSS.ordinal..Tile.LUMEN.ordinal) {
                val count = b.int; require(count in 0..MAX_EDITS); world.inventory[i] = count
            }
            val counts = b.int
            val n = if (version == 6) counts and 65535 else counts
            val spent = if (version == 6) counts ushr 16 else 0
            if (version == 6) {
                require(validVeinFrame(counts, bytes.size, continentalMirror))
                require(b.long == world.seed)
                // ContinentalSlotSave.innerSnapshot already checked both copies of the UUID.
                if (continentalMirror) b.position(b.position() + 16)
            }
            else require(n in 0..MAX_EDITS && bytes.size == (when(version) { 1 -> 65; 2 -> 73; 3 -> 74; 4 -> 90; else -> 104 }) + n * 9)
            var previous = -1
            val positions = if (version == 6) VeinPositions(b, n) else null
            repeat(n) {
                val x: Int
                val y: Int
                if (positions != null) {
                    val word = positions.read()
                    require(word > previous)
                    previous = word
                    val pos = world.unpackCell(word, size)
                    x = (pos shr 32).toInt()
                    y = pos.toInt()
                } else {
                    x = b.int
                    y = b.int
                }
                val t = b.get().toInt()
                require(t in 0..Tile.LUMEN.ordinal)
                if (continentalMirror) require(x in -65536..65535 && y in -4096..4095)
                else require(world.editable(x, y) && world.natural(x, y) != tiles[t])
                require(world.edits.put(world.key(x, y), tiles[t]) == null)
                if(tiles[t]==Tile.LUMEN) world.lampCount++
                if (!continentalMirror && world.classicVein(x, y))
                    world.depleted.add(world.packClassic(x, y))
            }
            if (version == 6) {
                previous = -1
                var restored = false
                val markers = VeinPositions(b, spent)
                repeat(spent) {
                    val word = markers.read()
                    require(word > previous)
                    previous = word
                    val pos = world.unpackCell(word, size)
                    if (pos !in world.edits) restored = true
                    if (!continentalMirror) {
                        require(world.classicVein((pos shr 32).toInt(), pos.toInt()))
                        world.depleted.add(word)
                        require(world.depleted.size <= spent)
                    }
                }
                require(restored)
            }
            if (version >= 2) { world.clockTicks = b.long; require(world.clockTicks >= 0) }
            if (version >= 3) {
                val owns = b.get().toInt(); require(owns in 0..1)
                world.ownsMossboundPick = owns == 1
            }
            if (version >= 4) {
                // Preserve the native journal verbatim across portable export and detached copies.
                val start = b.position()
                val flags = b.int
                val fiber = b.int
                val cut = b.long
                require(flags in 0..16383 && fiber in 0..99 && cut in -1L..world.clockTicks)
                fun requires(mask:Int, dependencies:Int) =
                    flags and mask == 0 || flags and dependencies == dependencies
                require(requires(16,2) && requires(32,17) && requires(64,16) &&
                    requires(384,104) && requires(512,256) && requires(1024,36) && requires(8192,4608) &&
                    flags and 384 != 384)
                world.roadJournal = bytes.copyOfRange(start, b.position())
            }
            if (version >= 5) {
                // Validate and preserve the 14-byte Living Planet extension verbatim.
                val lpStart = b.position()
                val preset = b.get().toInt() and 0xFF
                val tier = b.get().toInt() and 0xFF
                val flint = b.int
                val copper = b.int
                val iron = b.int
                require(preset in 0..6 && tier in 0..2 &&
                    flint in 0..MAX_EDITS && copper in 0..MAX_EDITS && iron in 0..MAX_EDITS)
                world.livingPlanetTail = bytes.copyOfRange(lpStart, b.position())
            }
            require(world.vy in -.30.. .42)
            if (continentalMirror) {
                require(world.x in -65536.0..65536.0 && world.y in -4096.0..4096.0)
            } else {
                require(world.x in (-LIMIT + .28)..(LIMIT - BODY_RIGHT_EDGE) && world.y in -96.0..128.0)
                require(!world.blocked(world.x, world.y))
            }
            return world
        }
    }
    var savedAffliction:Int? = null
        private set
    var savedForge:List<Int>? = null
        private set
    var savedTerrainProfile: Int = 0
        private set
    /** Last decoded WAY1 receipt. Never used to grant active gameplay progress. */
    var savedHunts: Pair<Int,Int>? = null
        private set
    var savedDiscoveryCount: Int? = null
        private set
    private var continentalMirror = false
    val usesContinentalGenerator: Boolean get() = continentalMirror || nativeContinental
    private val inventory = IntArray(tiles.size)
    private val edits = mutableMapOf<Long, Tile>()
    // Only detached Classic exports can be encoded in Kotlin. The native
    // authority validates Continental mineral provenance and its exact datum.
    private val depleted = java.util.TreeSet<Int>()
    private fun packClassic(x: Int, y: Int) = ((x + 1048576) shl 8) or (y + 128)
    private fun packClassic(pos: Long) = packClassic((pos shr 32).toInt(), pos.toInt())
    private fun unpackCell(word: Int, size: Int): Long {
        if (continentalMirror) {
            val x = (word ushr 13) - 65536
            val y = (word and 8191) - 4096
            val half = if (size == 6) 65536 else 512 shl size
            val height = continentalHeights[size]
            require(x in -half until half && y in -height until height)
            return key(x, y)
        }
        val x = (word ushr 8) - 1048576
        val y = (word and 255) - 128
        require(editable(x, y))
        return key(x, y)
    }

    // Validate Classic VSPR records against the same immutable seed salts as
    // VesperWorld::virgin_mineral. No gameplay grants are derived here.
    private fun classicVein(x: Int, y: Int): Boolean {
        if (natural(x, y) != Tile.STONE) return false
        val depth = y - surface(x)
        return (depth in 2..18 && hash(x, y, 0x464C4E54) % 13 == 0) ||
            (depth >= 6 && hash(x, y, 0x434F5050) % 17 == 0) ||
            (depth >= 12 && hash(x, y, 0x49524F4E) % 23 == 0)
    }
    /** Optional pre-commit native authorization hook. When non-null, returning false blocks ALL mutation. */
    var editAuthorizer: ((tileX: Int, tileY: Int, newMaterial: Tile, playerX: Double, playerY: Double) -> Boolean)? = null
    /** Optional side-effect callback invoked strictly after a tile edit commits. */
    var onEditCommitted: ((tileX: Int, tileY: Int, newMaterial: Tile) -> Unit)? = null
    /** When non-null (live Android), Rust VesperWorld is the sole writer; Kotlin keeps only a read-only cache. */
    var nativeAuthority: NativeWorldAuthority? = null
        set(value) {
            if (field !== value) {
                footingEpoch = -1L
                invalidateField()
            }
            field = value
        }
    var nativeContinental: Boolean = false
        set(value) {
            if (field != value) invalidateField()
            field = value
        }
    private val snapPose = DoubleArray(3)
    private val snapInv = IntArray(6)
    private val snapMeta = LongArray(4)

    /** Refresh read-only Kotlin cache strictly from the authoritative Rust VesperWorld snapshot. */
    fun syncFromNativeSnapshot() {
        val na = nativeAuthority ?: return
        if (na.readSnapshot(snapPose, snapInv, snapMeta) != 0) return
        if (x != snapPose[0] || y != snapPose[1] || vy != snapPose[2] ||
            clockTicks != snapMeta[0] || terrainEpoch != snapMeta[1]) footingEpoch = -1L
        x = snapPose[0]
        y = snapPose[1]
        vy = snapPose[2]
        for (i in Tile.MOSS.ordinal..Tile.LUMEN.ordinal) inventory[i] = snapInv[i]
        clockTicks = snapMeta[0]
        val newEpoch = snapMeta[1]
        ownsMossboundPick = snapMeta[2] != 0L
        if (nativeContinental && lampCount != snapMeta[3].toInt()) invalidateField()
        lampCount = snapMeta[3].toInt()
        if (newEpoch != terrainEpoch) {
            terrainEpoch = newEpoch
        }
    }

    private fun syncEditsFromNativeBytes() {
        val na = nativeAuthority ?: return
        val bytes = na.encode() ?: return
        val decoded = decodeNativeSlotMirror(bytes)
        continentalMirror = decoded.continentalMirror
        savedAffliction = decoded.savedAffliction
        savedForge = decoded.savedForge
        savedTerrainProfile = decoded.savedTerrainProfile
        savedDiscoveryCount = decoded.savedDiscoveryCount
        savedHunts = decoded.savedHunts
        edits.clear()
        edits.putAll(decoded.edits)
        depleted.clear()
        depleted.addAll(decoded.depleted)
        roadJournal = decoded.roadJournal
        livingPlanetTail = decoded.livingPlanetTail
        footingEpoch = -1L
        x = decoded.x
        y = decoded.y
        vy = decoded.vy
        jumpHeld = decoded.jumpHeld
        clockTicks = decoded.clockTicks
        ownsMossboundPick = decoded.ownsMossboundPick
        lampCount = decoded.lampCount
        for (i in Tile.MOSS.ordinal..Tile.LUMEN.ordinal) inventory[i] = decoded.inventory[i]
        terrainEpoch++
    }
    var x = 0.5; private set
    var y = surface(0) - 1.0; private set
    private var vy = 0.0
    /** The native step knows about one-way supports that are air in the terrain raster.
     * Its footing bit belongs only to the matching pose and terrain revision. */
    private var footingEpoch = -1L
    /** Last completed step, never persisted or consulted by physics. */
    internal var groundedLastTick=false
        private set
    private var jumpHeld = false
    /** Read-only presentation/input query; the existing tick remains physics authority. */
    val isGrounded:Boolean get() = if (footingEpoch == terrainEpoch) groundedLastTick
        else vy>=0.0 && blocked(x,y+.04)
    /** World-lane presentation snapshot in tiles/tick; positive falls, negative rises. */
    val verticalVelocity:Double get() = vy
    val isJumpHeld:Boolean get() = jumpHeld
    var clockTicks = 0L; private set
    /** 0 at dawn, .25 at noon, .5 at dusk, .75 at midnight. */
    val dayPhase: Double get() = (clockTicks % DAY_TICKS).toDouble() / DAY_TICKS
    fun weatherAt(column: Int): Weather {
        val episode = clockTicks / WEATHER_TICKS
        val mixed = (episode xor (episode ushr 32)).toInt()
        val region = Math.floorDiv(column, 96)
        return if (RegionClimate.at(column).rainForRoll(hash(region, mixed, 0x57454154) % 5)) Weather.RAIN else Weather.CLEAR
    }
    private fun regrowMossInRain() {
        if(edits.isEmpty()) return
        val center = floor(x).toInt()
        for (column in center - 12..center + 12) {
            if(!RegionClimate.at(column).isGrowthTick(clockTicks)) continue
            val top = surface(column)
            val key = key(column, top)
            // A canonical AIR edit here proves the generated Moss was dug in an editable column.
            // The next natural layer is Earth; consult only an override for that layer.
            if (edits[key] != Tile.AIR || (edits[key(column,top+1)] ?: Tile.EARTH) != Tile.EARTH ||
                weatherAt(column) != Weather.RAIN) continue
            if (column + 1 > x - .28 && column < x + .28 && top + 1 > y - .72 && top < y + .72) continue
            var exposed = true
            // Above the datum the base is AIR, so a canonical override there is always solid.
            for (ty in top - 1 downTo -96) if (edits.containsKey(key(column,ty))) { exposed = false; break }
            if (exposed) { edits.remove(key); terrainEpoch++ }
        }
    }
    var terrainEpoch = 0L; private set
    private var lampCount=0
    internal val hasInstalledLumen:Boolean get()=lampCount>0
    /** Use current inventory and saved installed edits, not the order a tutorial was clicked. */
    fun currentSurveyStep():SurveyStep = when {
        lampCount>0 -> SurveyStep.DONE
        count(Tile.LUMEN)>0 -> SurveyStep.LIGHT
        count(Tile.STONE)>0 || ownsMossboundPick -> SurveyStep.CRYSTAL
        count(Tile.EARTH)>=2 -> SurveyStep.STONE
        else -> SurveyStep.EARTH
    }


    private fun hash(x: Int, y: Int, salt: Int): Int {
        var v = seed xor (x.toLong() * -7046029254386353131L) xor (y.toLong() * -4658895280553007687L) xor salt.toLong()
        v = (v xor (v ushr 30)) * -4658895280553007687L
        v = (v xor (v ushr 27)) * -7723592293110705685L
        return ((v xor (v ushr 31)).toInt() ushr 1)
    }
    /** Immutable generated elevation; edits do not shift the geological datum. */
    internal fun groundDatum(column:Int):Int = surface(column)
    /** Renderer/audio query delegates to the same generator; never creates a second world. */
    fun groundElevation(column:Int):Int = surface(column)
    private fun surface(x: Int): Int {
        if(nativeContinental) nativeAuthority?.generatedElevation(x)?.let { return it }
        val c = Math.floorDiv(x, 16); val offset = Math.floorMod(x, 16)
        val a = hash(c, 0, 7) % 9 - 4; val b = hash(c + 1, 0, 7) % 9 - 4
        return 8 + Math.floorDiv(a * (16 - offset) + b * offset, 16)
    }
    private fun natural(x: Int, y: Int): Tile =
        if(!editable(x,y)) Tile.BEDROCK else naturalAtDatum(x,y,surface(x))

    private fun naturalAtDatum(x:Int,y:Int,datum:Int):Tile {
        val depth=y-datum
        if (depth < 0) return Tile.AIR
        if (depth == 0) return Tile.MOSS
        if (depth <= 4) return Tile.EARTH
        val cx = Math.floorDiv(x, 12); val cy = Math.floorDiv(y, 8)
        val lx = Math.floorMod(x, 12) - 5; val ly = Math.floorMod(y, 8) - 3
        if (depth >= 8 && hash(cx, cy, 83) % 3 == 0 && lx*lx + 2*ly*ly < 20) return Tile.AIR
        return if (hash(x, y, 41) % 57 < 3) Tile.LUMEN else Tile.STONE
    }
    internal data class WildlifeGround(val y:Int,val tile:Tile)

    /** Exact first non-air in Wildlife's historical -96..18 scan, with one surface evaluation. */
    internal fun firstWildlifeGround(x:Int):WildlifeGround? {
        if(nativeContinental) {
            val elevation=surface(x)
            val land=tile(x,elevation)
            return if(land==Tile.AIR || land==Tile.BEDROCK) null else WildlifeGround(elevation,land)
        }
        if(!editable(x,-96)) return WildlifeGround(-96,Tile.BEDROCK)
        val datum=surface(x)
        val start=if(edits.isEmpty()) maxOf(-96,datum) else -96
        for(y in start..18) {
            val candidate=edits[key(x,y)] ?: naturalAtDatum(x,y,datum)
            if(candidate!=Tile.AIR) return WildlifeGround(y,candidate)
        }
        return null
    }

    /** True for columns whose entire sky band above the visible raster is known to be open. */
    internal fun openSkyAbove(left:Int,top:Int,columns:Int):BooleanArray {
        if(nativeContinental) return BooleanArray(columns) { i -> openSkyAboveColumn(left+i,top) }
        require(columns in 1..128 && left.toLong()+columns-1<=Int.MAX_VALUE)
        val open=BooleanArray(columns)
        if(top>128) return open
        var stillOpen=0
        for(i in 0 until columns) {
            val x=left+i
            if(!editable(x,-96)) continue
            val datum=surface(x)
            var clear=true
            for(y in datum until top) {
                if((edits[key(x,y)] ?: naturalAtDatum(x,y,datum))!=Tile.AIR) {
                    clear=false
                    break
                }
            }
            if(clear) { open[i]=true; stillOpen++ }
        }
        if(stillOpen!=0 && top>-96) {
            val right=left+(columns-1)
            // Above the natural surface, only committed terrain edits can block sky.
            for((packed,tile) in edits) {
                if(tile==Tile.AIR || packed.toInt()>=top) continue
                val x=(packed shr 32).toInt()
                if(x in left..right && open[x-left]) {
                    open[x-left]=false
                    if(--stillOpen==0) break
                }
            }
        }
        return open
    }

    /** Exact single-column sky test without allocating a viewport-sized mask. */
    internal fun openSkyAboveColumn(x:Int,top:Int):Boolean {
        if(nativeContinental) return top <= surface(x)
        if(top>128 || !editable(x,-96)) return false
        if(top<=-96) return true
        val datum=surface(x)
        for(y in datum until top)
            if((edits[key(x,y)] ?: naturalAtDatum(x,y,datum))!=Tile.AIR) return false
        val airEnd=minOf(top,datum)
        // A sparse map is cheaper to inspect directly. A dense map is irrelevant
        // except for this one bounded column. Non-AIR overrides alone block this band.
        if(edits.size<=airEnd+96) {
            for((packed,tile) in edits)
                if(tile!=Tile.AIR && (packed shr 32).toInt()==x && packed.toInt()<airEnd) return false
        } else {
            for(y in airEnd-1 downTo -96)
                if(edits.containsKey(key(x,y))) return false
        }
        return true
    }

    private fun key(x: Int, y: Int) = (x.toLong() shl 32) or (y.toLong() and 0xffffffffL)
    private fun editable(x: Int, y: Int) = x > -LIMIT && x < LIMIT && y in -96..127
    fun tile(x: Int, y: Int): Tile =
        if(nativeContinental) nativeAuthority?.projectedTile(x,y) ?: Tile.BEDROCK
        else edits[key(x, y)] ?: natural(x, y)
    // World-lane projection only. A fresh ARC1 edit can change lamp provenance
    // without refreshing the decoded journal, even when the lamp count is stable.
    private var fieldBytes = ByteArray(0)
    private var fieldEpoch = -1L
    private var fieldLeft = 0
    private var fieldTop = 0
    private var fieldCols = 0
    private var fieldRows = 0
    internal var lightRevision = 0L
        private set

    private fun invalidateField() {
        fieldEpoch = -1L
        lightRevision++
    }

    /** Copy the first plane of a successful sample_lit_field before JNI reuses its buffer. */
    fun observeContinentalField(left:Int, top:Int, cols:Int, rows:Int, packed:ByteArray) {
        if (!nativeContinental || !continentalMirror || savedTerrainProfile < 4) return
        if (cols !in 1..128 || rows !in 1..128 || packed.size < cols * rows ||
            left > Int.MAX_VALUE - (cols-1) || top > Int.MAX_VALUE - (rows-1)) {
            invalidateField()
            return
        }
        val n = cols * rows
        val sameView = fieldLeft == left && fieldTop == top && fieldCols == cols && fieldRows == rows
        if (fieldEpoch == terrainEpoch && sameView) {
            var i = 0
            while (i < n && packed[i] == fieldBytes[i]) i++
            if (i == n) return
        }
        // sample_field may fall back to a plain tile window. Never promote
        // unclassified deposits if the window contradicts the native snapshot.
        var visible = 0
        for (i in 0 until n) {
            val raw = packed[i].toInt() and 255
            if (raw == Tile.LUMEN.ordinal) visible++
            if ((raw and 7) > Tile.BEDROCK.ordinal || visible > lampCount) {
                invalidateField()
                return
            }
        }
        if (fieldBytes.size < n) fieldBytes = ByteArray(n)
        packed.copyInto(fieldBytes, endIndex = n)
        val modified = fieldEpoch != terrainEpoch || sameView
        fieldEpoch = terrainEpoch
        fieldLeft = left
        fieldTop = top
        fieldCols = cols
        fieldRows = rows
        lightRevision++
        // A placed light continues to illuminate the halo after scrolling out of
        // view. Correct the mirror once on a changed world, never on ordinary pans.
        if (modified) {
            var recorded = 0
            val it = edits.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                if (e.value != Tile.LUMEN) continue
                val raw = continentalCell((e.key shr 32).toInt(), e.key.toInt())
                if (raw == Tile.LUMEN.ordinal) recorded++
                else if (!hasInstalledLumen || raw >= 0) it.remove()
            }
            if (recorded < visible) for (i in 0 until n) {
                if (fieldBytes[i].toInt() == Tile.LUMEN.ordinal)
                    edits[key(left + i % cols, top + i / cols)] = Tile.LUMEN
            }
        }
    }

    private fun continentalCell(x:Int, y:Int):Int {
        if (fieldEpoch != terrainEpoch) return -1
        val dx = x.toLong() - fieldLeft
        val dy = y.toLong() - fieldTop
        if (dx < 0 || dx >= fieldCols || dy < 0 || dy >= fieldRows) return -1
        return fieldBytes[dy.toInt() * fieldCols + dx.toInt()].toInt() and 255
    }

    internal fun appearanceTile(x:Int, y:Int):Tile {
        val packed = continentalCell(x,y)
        return if (packed < 0) tile(x,y) else tiles[packed and 7]
    }

    internal fun isPlacedLumen(x: Int, y: Int): Boolean {
        if (usesContinentalGenerator) {
            if (!hasInstalledLumen) return false
            val packed = continentalCell(x,y)
            // C4+ encodes a journal lamp as 4 and a natural deposit as 4 | (4 << 3).
            // Older profiles have no tags. Only canonical Rust edits identify their lamps.
            return if (packed >= 0) packed == Tile.LUMEN.ordinal else edits[key(x,y)] == Tile.LUMEN
        }
        return edits[key(x, y)] == Tile.LUMEN && natural(x, y) != Tile.LUMEN
    }

    /** Observe the exact committed cell from the simulation lane, not the reticle or view. */
    fun lumenOriginAt(x:Int,y:Int):LumenOrigin?=when {
        isPlacedLumen(x,y) -> LumenOrigin.INSTALLED_LAMP
        tile(x,y)==Tile.LUMEN -> LumenOrigin.NATURAL_ORE
        else -> null
    }
    fun count(tile: Tile): Int = inventory[tile.ordinal]
    internal fun spendLumenCharge():Boolean {
        nativeAuthority?.let { na ->
            val ok = na.spendLumen()
            if (ok) syncFromNativeSnapshot()
            return ok
        }
        val slot=Tile.LUMEN.ordinal
        if(inventory[slot]<=0) return false
        inventory[slot]--
        return true
    }
    fun maxCraftBatch(recipe:Recipe):Int = recipe.batchCapacity(::count)
    fun canCraft(recipe:Recipe):Boolean = maxCraftBatch(recipe)>0
    fun craft(recipe:Recipe):Boolean = craft(recipe,1)

    /** Apply the exact quantity atomically, or leave all authoritative stock unchanged. */
    fun craft(recipe:Recipe,amount:Int):Boolean {
        nativeAuthority?.let { na ->
            val ok = na.craft(recipe.ordinal, amount)
            if (ok) syncFromNativeSnapshot()
            return ok
        }
        if(amount !in 1..MAX_EDITS || amount>maxCraftBatch(recipe)) return false
        for(i in Tile.MOSS.ordinal..Tile.LUMEN.ordinal) {
            val tile=tiles[i]
            val delta=(if(tile==recipe.output) recipe.units else 0)-recipe.cost(tile)
            inventory[i]=(inventory[i].toLong()+delta.toLong()*amount).toInt()
        }
        return true
    }
    /** Read-only shelter admission; an excavated tile is not a naturally open one. */
    fun campBuildCheck(x0:Int,y0:Int):CampBuildStatus {
        if(!reachable(x0,y0) || !reachable(x0+1,y0)) return CampBuildStatus.OUT_OF_REACH
        val plan=FieldConstruction.TRAIL_CAMP
        if(count(Tile.MOSS)<plan.mossCost || count(Tile.STONE)<plan.stoneCost) return CampBuildStatus.NEEDS_MATERIALS
        for(col in x0..x0+1) {
            if(tile(col,y0)!=Tile.AIR) return CampBuildStatus.OCCUPIED
            if(natural(col,y0)!=Tile.AIR) return CampBuildStatus.EXCAVATED
            if(!campFooting(col,y0+1)) return CampBuildStatus.UNSUPPORTED
            if(col+1>x-.28 && col<x+.28 && y0+1>y-.72 && y0<y+.72) return CampBuildStatus.BODY_OVERLAP
        }
        return if(edits.size>MAX_EDITS-2) CampBuildStatus.EDIT_LIMIT else CampBuildStatus.READY
    }
    /** Builds a shelter atomically from the same materials used for ordinary construction. */
    fun buildCamp(x0:Int,y0:Int):Boolean {
        nativeAuthority?.let { na ->
            val ok = na.buildCamp(x0, y0)
            if (ok) syncEditsFromNativeBytes()
            return ok
        }
        if(campBuildCheck(x0,y0)!=CampBuildStatus.READY) return false
        edits[key(x0,y0)]=Tile.STONE; edits[key(x0+1,y0)]=Tile.MOSS
        val plan=FieldConstruction.TRAIL_CAMP
        inventory[Tile.STONE.ordinal]-=plan.stoneCost
        inventory[Tile.MOSS.ordinal]-=plan.mossCost
        terrainEpoch++
        return true
    }
    private fun campFooting(tx:Int,ty:Int):Boolean =
        editable(tx,ty) && tile(tx,ty)!=Tile.AIR
    fun isCamp(tx:Int,ty:Int):Boolean = editable(tx,ty) && editable(tx+1,ty) &&
        edits[key(tx,ty)]==Tile.STONE && edits[key(tx+1,ty)]==Tile.MOSS &&
        natural(tx,ty)==Tile.AIR && natural(tx+1,ty)==Tile.AIR &&
        campFooting(tx,ty+1) && campFooting(tx+1,ty+1)
    /** Preview one supported two-tread Stone step; the actual build rechecks before committing. */
    fun switchbackCheck(x0:Int,y0:Int,direction:Int):SwitchbackStatus {
        if(direction!=1 && direction!=-1) return SwitchbackStatus.INVALID_DIRECTION
        if(!reachable(x0,y0)) return SwitchbackStatus.OUT_OF_REACH
        val riseX=x0+direction
        if(!reachable(riseX,y0) || !reachable(riseX,y0-1)) return SwitchbackStatus.OUT_OF_REACH
        if(count(Tile.STONE)<SWITCHBACK_STONE_COST) return SwitchbackStatus.NEEDS_STONE
        if(tile(x0,y0)!=Tile.AIR || tile(riseX,y0)!=Tile.AIR || tile(riseX,y0-1)!=Tile.AIR)
            return SwitchbackStatus.OCCUPIED
        if(!campFooting(x0,y0+1) || !campFooting(riseX,y0+1)) return SwitchbackStatus.UNSUPPORTED
        if(tile(x0,y0-1)!=Tile.AIR || tile(x0,y0-2)!=Tile.AIR ||
            tile(riseX,y0-2)!=Tile.AIR || tile(riseX,y0-3)!=Tile.AIR)
            return SwitchbackStatus.HEADROOM
        fun overlaps(tx:Int,ty:Int)=tx+1>x-.28 && tx<x+.28 && ty+1>y-.72 && ty<y+.72
        if(overlaps(x0,y0) || overlaps(riseX,y0) || overlaps(riseX,y0-1))
            return SwitchbackStatus.BODY_OVERLAP
        fun changeInEdits(tx:Int,ty:Int):Int =
            (if(natural(tx,ty)==Tile.STONE) 0 else 1)-(if(edits.containsKey(key(tx,ty))) 1 else 0)
        val finalCount=edits.size+changeInEdits(x0,y0)+changeInEdits(riseX,y0)+changeInEdits(riseX,y0-1)
        return if(finalCount<=MAX_EDITS) SwitchbackStatus.READY else SwitchbackStatus.EDIT_LIMIT
    }

    /** A committed step costs three Stone and changes the terrain epoch exactly once. */
    fun buildSwitchbackStep(x0:Int,y0:Int,direction:Int):Boolean {
        nativeAuthority?.let { na ->
            val ok = na.buildSwitchback(x0, y0, direction)
            if (ok) syncEditsFromNativeBytes()
            return ok
        }
        if(switchbackCheck(x0,y0,direction)!=SwitchbackStatus.READY) return false
        val riseX=x0+direction
        val lowerKey=key(x0,y0); val highBaseKey=key(riseX,y0); val highKey=key(riseX,y0-1)
        val restoreLower=natural(x0,y0)==Tile.STONE
        val restoreHighBase=natural(riseX,y0)==Tile.STONE
        val restoreHigh=natural(riseX,y0-1)==Tile.STONE
        // Restore first so even the transient journal does not cross its admitted final bound.
        if(restoreLower) edits.remove(lowerKey)
        if(restoreHighBase) edits.remove(highBaseKey)
        if(restoreHigh) edits.remove(highKey)
        // The preflight targets only AIR, so neither direction changes the lamp count.
        if(!restoreLower) edits[lowerKey]=Tile.STONE
        if(!restoreHighBase) edits[highBaseKey]=Tile.STONE
        if(!restoreHigh) edits[highKey]=Tile.STONE
        inventory[Tile.STONE.ordinal]-=SWITCHBACK_STONE_COST
        terrainEpoch++
        return true
    }

    fun canRestAtCamp(tx:Int,ty:Int):Boolean {
        if(!isCamp(tx,ty) || !blocked(x,y+.04)) return false
        val dx=x-(tx+1.0); val dy=y-(ty+.28)
        if(dx*dx+dy*dy>9.0) return false
        // Recovery must occur on the accessible side of terrain, not through a wall or floor.
        for(col in tx..tx+1) {
            val hit=ToolRay.trace(x,y,col+.5-x,ty+.5-y,1.0,::tile).mine ?: continue
            if(hit.y==ty && hit.x in tx..tx+1) return true
        }
        return false
    }
    private fun blocked(px: Double, py: Double): Boolean {
        for (ty in floor(py-.72).toInt()..floor(py+.719999).toInt())
            for (tx in floor(px-.28).toInt()..floor(px+BODY_RIGHT_EDGE).toInt())
                if (tile(tx, ty) != Tile.AIR) return true
        return false
    }
    /** One unambiguous ground cell under the settled player, never a midair estimate. */
    internal fun groundedCell():Long {
        if(vy!=0.0) return Long.MIN_VALUE
        val column=floor(x-.28).toInt()
        if(column!=floor(x+BODY_RIGHT_EDGE).toInt()) return Long.MIN_VALUE
        val row=floor(y+.72+.04).toInt()
        if(tile(column,row)==Tile.AIR) return Long.MIN_VALUE
        val probe=y+.04
        // A known solid in the exact single-column collision interval already proves the hit.
        // Keep the original full probe outside that interval, including rounding-edge poses.
        if(row !in floor(probe-.72).toInt()..floor(probe+.719999).toInt() &&
            !blocked(x,probe)) return Long.MIN_VALUE
        return key(column,row)
    }

    /** Bounded non-mutating preview uses the same physics order as tick. */
    internal fun assistedStep(rawAxis:Double):HopStep? {
        if(!rawAxis.isFinite() || kotlin.math.abs(rawAxis)<.22 || jumpHeld || vy<0.0 || !blocked(x,y+.04)) return null
        val axis=rawAxis.coerceIn(-1.0,1.0)
        if(!blocked(x+axis*.11,y)) return null
        val dir=if(axis>0) 1 else -1
        val col=floor(x).toInt(); val stepCol=col+dir; val floorY=floor(y+.76).toInt()
        if(tile(col,floorY)==Tile.AIR || tile(stepCol,floorY)==Tile.AIR ||
            tile(stepCol,floorY-1)==Tile.AIR || tile(stepCol,floorY-2)!=Tile.AIR ||
            tile(stepCol,floorY-3)!=Tile.AIR || tile(stepCol+dir,floorY-1)==Tile.AIR) return null
        var px=x; var py=y; var velocity=0.0
        repeat(38) { tick ->
            val next=px+axis*.11
            if(!blocked(next,py)) px=next
            if(tick==0) velocity=-.30
            velocity=(velocity+.018).coerceAtMost(.42)
            repeat(4) {
                val piece=velocity/4
                if(!blocked(px,py+piece)) py+=piece
                else if(piece<0.0) return null
                else if(piece>0.0) {
                    val land=floor(px).toInt(); val support=floor(py+.76).toInt()
                    val ahead=(land-stepCol)*dir
                    return if(ahead in 0..2 && support==floorY-1 && tile(land,support)!=Tile.AIR)
                        HopStep(stepCol,floorY-1,dir) else null
                }
            }
        }
        return null
    }
    /** Apply an authoritative pose produced by the single native Rust stepper (no second Kotlin integrator). */
    fun applyAuthoritativeMotion(nextX: Double, nextY: Double, nextVy: Double, nextJumpHeld: Boolean, nextGrounded: Boolean, nativeClockTicks: Long = -1L, nativeTerrainEpoch: Long = -1L) {
        x = nextX
        y = nextY
        vy = nextVy
        jumpHeld = nextJumpHeld
        groundedLastTick = nextGrounded
        footingEpoch = -1L
        if (nativeClockTicks >= 0L) {
            clockTicks = nativeClockTicks
            if (nativeTerrainEpoch >= 0L && nativeTerrainEpoch != terrainEpoch) {
                syncEditsFromNativeBytes()
            }
            if (x == nextX && y == nextY && vy == nextVy && clockTicks == nativeClockTicks)
                footingEpoch = terrainEpoch
        } else {
            if (clockTicks < Long.MAX_VALUE) clockTicks++
            if (clockTicks % HZ == 0L) regrowMossInRain()
        }
    }
    /** Read-only 5x5 local solid bitmask centered at (floor(x), floor(y)) for native KINETIC collision. */
    fun localSolidMask5x5(): Int {
        val bx = floor(x).toInt()
        val by = floor(y).toInt()
        var mask = 0
        for (dy in -2..2) {
            for (dx in -2..2) {
                if (tile(bx + dx, by + dy) != Tile.AIR) {
                    mask = mask or (1 shl ((dy + 2) * 5 + (dx + 2)))
                }
            }
        }
        return mask
    }
    fun tick(input: Input = Input()) {
        footingEpoch = -1L
        val axis=if(input.moveAxis.isFinite()) input.moveAxis.coerceIn(-1.0,1.0) else 0.0
        val next = x + axis * .11
        if (!blocked(next, y)) x = next
        if (input.jump && !jumpHeld && blocked(x, y+.04)) vy = -.30
        jumpHeld = input.jump
        vy = (vy + .018).coerceAtMost(.42)
        groundedLastTick=false
        repeat(4) {
            val step = vy / 4
            if (!blocked(x, y + step)) y += step else {
                if(step>0.0) groundedLastTick=true
                vy = 0.0
            }
        }
        if (clockTicks < Long.MAX_VALUE) clockTicks++
        if (clockTicks % HZ == 0L) regrowMossInRain()
    }
    private fun reachable(tx: Int, ty: Int): Boolean {
        val dx = tx + .5 - x; val dy = ty + .5 - y
        return editable(tx, ty) && dx*dx + dy*dy <= 25.0
    }
    private fun change(x: Int, y: Int, t: Tile): Boolean {
        val k = key(x, y)
        val base = natural(x, y)
        val previous = edits[k]
        if ((previous ?: base) == t) return true
        if (t == base) edits.remove(k)
        else {
            if (previous == null && edits.size >= MAX_EDITS) return false
            if (!continentalMirror && previous == null && base == Tile.STONE && classicVein(x, y)) {
                val cell = packClassic(x, y)
                if (depleted.size == MAX_DEPLETED_VEINS && cell !in depleted) return false
                depleted.add(cell)
            }
            edits[k] = t
        }
        if(previous==Tile.LUMEN) lampCount--
        if(t==Tile.LUMEN && t!=base) lampCount++
        terrainEpoch++
        return true
    }
    var ownsMossboundPick=false; private set
    private var miningX=0
    private var miningY=0
    private var miningTile=Tile.AIR
    var miningProgress=0; private set
    private var lastMiningTick=-1L
    fun cancelMining() { miningProgress=0; miningTile=Tile.AIR }
    fun requiredMiningTicks(t:Tile):Int=when(t) {
        Tile.AIR,Tile.BEDROCK -> 0
        Tile.MOSS -> 1
        Tile.EARTH -> if(ownsMossboundPick) 3 else 5
        Tile.STONE -> if(ownsMossboundPick) 7 else 15
        Tile.LUMEN -> if(ownsMossboundPick) 10 else 22
    }
    /** Draw only the work belonging to the current reachable tile, not the previous reticle. */
    fun miningFractionAt(tx:Int,ty:Int):Float {
        if(miningProgress<=0 || tx!=miningX || ty!=miningY ||
            lastMiningTick<clockTicks-1L || !reachable(tx,ty)) return 0f
        val now=tile(tx,ty)
        if(now!=miningTile) return 0f
        val needed=requiredMiningTicks(now)
        return if(needed>0) (miningProgress.toFloat()/needed).coerceIn(0f,1f) else 0f
    }
    fun workMine(x:Int,y:Int):MineResult {
        nativeAuthority?.let { na ->
            val ord = na.workMine(x, y)
            val res = MineResult.entries.getOrElse(ord) { MineResult.REJECTED }
            if (res == MineResult.MINED) {
                cancelMining()
                val k = key(x, y)
                if (natural(x, y) == Tile.AIR) edits.remove(k) else edits[k] = Tile.AIR
                syncFromNativeSnapshot()
                onEditCommitted?.invoke(x, y, Tile.AIR)
            } else if (res == MineResult.REJECTED || res == MineResult.STOCK_LIMIT ||
                res == MineResult.EDIT_LIMIT || res == MineResult.INSUFFICIENT_TOOL ||
                res == MineResult.VEIN_LIMIT) {
                cancelMining()
            } else if (res == MineResult.WORKING) {
                val t = tile(x, y)
                if (miningX != x || miningY != y || miningTile != t || lastMiningTick != clockTicks - 1L) cancelMining()
                lastMiningTick = clockTicks; miningX = x; miningY = y; miningTile = t
                val work=if(t==Tile.STONE)na.stoneProgress(x,y) else 0
                miningProgress=if(work in 1 until requiredMiningTicks(t))work else miningProgress+1
            }
            return res
        }
        if(!reachable(x,y)) { cancelMining(); return MineResult.REJECTED }
        val t=tile(x,y)
        val need=requiredMiningTicks(t)
        if(need==0) { cancelMining(); return MineResult.REJECTED }
        if (!continentalMirror && depleted.size >= MAX_DEPLETED_VEINS && t == Tile.STONE &&
            packClassic(x, y) !in depleted && classicVein(x, y)) {
            cancelMining()
            return MineResult.VEIN_LIMIT
        }
        if(count(t)>=MAX_EDITS) { cancelMining(); return MineResult.STOCK_LIMIT }
        if(edits.size>=MAX_EDITS && !edits.containsKey(key(x,y))) { cancelMining(); return MineResult.EDIT_LIMIT }
        if(lastMiningTick==clockTicks) return MineResult.ALREADY_WORKED
        if(miningX!=x || miningY!=y || miningTile!=t || lastMiningTick!=clockTicks-1L) cancelMining()
        lastMiningTick=clockTicks; miningX=x; miningY=y; miningTile=t
        miningProgress++
        if(miningProgress<need) return MineResult.WORKING
        cancelMining()
        return if(mine(x,y)) MineResult.MINED else MineResult.REJECTED
    }
    fun craftMossboundPick():Boolean {
        nativeAuthority?.let { na ->
            val ok = na.craftPick()
            if (ok) {
                cancelMining()
                syncFromNativeSnapshot()
            }
            return ok
        }
        if(ownsMossboundPick || count(Tile.STONE)<2 || count(Tile.MOSS)<1) return false
        inventory[Tile.STONE.ordinal]-=2; inventory[Tile.MOSS.ordinal]--
        ownsMossboundPick=true
        cancelMining()
        return true
    }
    /** A supported two-tile bore. Preflight all costs and terrain before either block changes. */
    fun pilotCut(tx:Int,ty:Int,direction:Int):Boolean {
        nativeAuthority?.let { na ->
            val ok = na.pilotCut(tx, ty, direction)
            if (ok) {
                cancelMining()
                syncEditsFromNativeBytes()
            }
            return ok
        }
        if(direction!=1 && direction!=-1) return false
        if(!ownsMossboundPick || count(Tile.MOSS)<1 || count(Tile.STONE)>MAX_EDITS-2 || !reachable(tx,ty)) return false
        val farther=tx+direction; val approach=tx-direction
        if(!reachable(farther,ty) || !editable(approach,ty) ||
            tile(approach,ty)!=Tile.AIR || tile(approach,ty-1)!=Tile.AIR) return false
        var finalEdits=edits.size
        val cuts = mutableListOf<Int>()
        for(col in minOf(tx,farther)..maxOf(tx,farther)) {
            if(tile(col,ty)!=Tile.STONE || tile(col,ty-1)!=Tile.AIR) return false
            val foot=tile(col,ty+1)
            if(foot==Tile.AIR || foot==Tile.BEDROCK) return false
            if(edits.containsKey(key(col,ty))) finalEdits--
            if(natural(col,ty)!=Tile.AIR) finalEdits++
            if (!continentalMirror && classicVein(col, ty) && packClassic(col, ty) !in depleted)
                cuts.add(packClassic(col, ty))
        }
        if(finalEdits>MAX_EDITS || depleted.size + cuts.size > MAX_DEPLETED_VEINS) return false
        depleted.addAll(cuts)
        for(col in minOf(tx,farther)..maxOf(tx,farther)) {
            val k=key(col,ty)
            if(natural(col,ty)==Tile.AIR) edits.remove(k) else edits[k]=Tile.AIR
        }
        inventory[Tile.MOSS.ordinal]--
        inventory[Tile.STONE.ordinal]+=2
        cancelMining()
        terrainEpoch++
        return true
    }

    internal fun mine(x: Int, y: Int): Boolean {
        if (!reachable(x, y)) return false
        val t = tile(x, y)
        if (t == Tile.AIR || t == Tile.BEDROCK || count(t) >= MAX_EDITS) return false
        if (editAuthorizer?.invoke(x, y, Tile.AIR, this.x, this.y) == false) return false
        if (!change(x, y, Tile.AIR)) return false
        inventory[t.ordinal]++
        onEditCommitted?.invoke(x, y, Tile.AIR)
        return true
    }
    /** Read-only estimate for the current simulation state; place rechecks before mutation. */
    fun placementCheck(x:Int,y:Int,t:Tile):PlacementStatus {
        if(t==Tile.AIR || t==Tile.BEDROCK) return PlacementStatus.INVALID_MATERIAL
        if(!reachable(x,y)) return PlacementStatus.OUT_OF_REACH
        if(count(t)==0) return PlacementStatus.NO_STOCK
        if(tile(x,y)!=Tile.AIR) return PlacementStatus.OCCUPIED
        if(x+1>this.x-.28 && x<this.x+.28 && y+1>this.y-.72 && y<this.y+.72)
            return PlacementStatus.BODY_OVERLAP
        // Existing AIR edits can be restored canonically or replaced at the cap.
        if(edits.size>=MAX_EDITS && !edits.containsKey(key(x,y))) return PlacementStatus.EDIT_LIMIT
        return PlacementStatus.READY
    }
    fun placeWithResult(x:Int,y:Int,t:Tile):PlacementResult {
        nativeAuthority?.let { na ->
            val ord = na.place(x, y, t.ordinal)
            val status = PlacementStatus.entries.getOrElse(ord) { PlacementStatus.OUT_OF_REACH }
            if (status != PlacementStatus.READY) return PlacementResult.Rejected(status)
            val k = key(x, y)
            val priorLamps = lampCount
            syncFromNativeSnapshot()
            // Rust canonicalizes replacement on a natural ore cell. Only an increase
            // in its lamp count proves a new installation before the next raster.
            val restored = if (nativeContinental && t == Tile.LUMEN) lampCount <= priorLamps
                else t == natural(x,y)
            if (restored) edits.remove(k) else edits[k] = t
            onEditCommitted?.invoke(x, y, t)
            return PlacementResult.Placed
        }
        val admission=placementCheck(x,y,t)
        if(admission!=PlacementStatus.READY) return PlacementResult.Rejected(admission)
        if(editAuthorizer?.invoke(x, y, t, this.x, this.y) == false)
            return PlacementResult.Rejected(PlacementStatus.OUT_OF_REACH)
        if(!change(x,y,t)) return PlacementResult.Rejected(PlacementStatus.EDIT_LIMIT)
        inventory[t.ordinal]--
        onEditCommitted?.invoke(x, y, t)
        return PlacementResult.Placed
    }
    fun place(x:Int,y:Int,t:Tile):Boolean = placeWithResult(x,y,t)==PlacementResult.Placed
    /** Fail-closed serialization: returns null if native authority is attached and fails to encode. */
    fun encodeOrNull(): ByteArray? {
        nativeAuthority?.let { na -> return na.encode() }
        return if (continentalMirror) null else encodeKotlinSnapshot()
    }
    fun encode(): ByteArray {
        nativeAuthority?.let { na ->
            return na.encode() ?: throw IllegalStateException("Native world serialization failed")
        }
        check(!continentalMirror) { "Native Continental world has no standalone Kotlin save" }
        return encodeKotlinSnapshot()
    }
    private var roadJournal: ByteArray? = null
    private var livingPlanetTail: ByteArray? = null
    private fun encodeKotlinSnapshot(): ByteArray {
        val version = when {
            depleted.any { unpackCell(it, -1) !in edits } -> 6
            livingPlanetTail != null -> 5
            roadJournal != null -> 4
            else -> 3
        }
        val bytes = ByteArray(when (version) {
            6 -> VeinPositions.size(edits.size, depleted.size, continental = false)
            5 -> 104 + 9 * edits.size
            4 -> 90 + 9 * edits.size
            else -> 74 + 9 * edits.size
        })
        val b = ByteBuffer.wrap(bytes)
        b.putInt(MAGIC).putInt(version).putLong(seed).putDouble(x).putDouble(y).putDouble(vy).put((if (jumpHeld) 1 else 0).toByte())
        for (i in Tile.MOSS.ordinal..Tile.LUMEN.ordinal) b.putInt(inventory[i])
        if (version == 6) {
            b.putInt((depleted.size shl 16) or edits.size)
            b.putLong(seed)
            val positions = VeinPositions(b, edits.size, writing = true)
            for ((k, v) in edits.entries.sortedBy { packClassic(it.key) }) {
                positions.write(packClassic(k))
                b.put(v.ordinal.toByte())
            }
            val markers = VeinPositions(b, depleted.size, writing = true)
            for (word in depleted) markers.write(word)
        } else {
            b.putInt(edits.size)
            for ((k, v) in edits.toSortedMap()) b.putInt((k shr 32).toInt()).putInt(k.toInt()).put(v.ordinal.toByte())
        }
        b.putLong(clockTicks).put((if(ownsMossboundPick) 1 else 0).toByte())
        if (version >= 4) {
            val rj = roadJournal
            if (rj != null) b.put(rj) else b.putInt(0).putInt(0).putLong(-1L)
        }
        if (version >= 5) {
            val tail = livingPlanetTail
            if (tail != null) b.put(tail)
            else b.put(2.toByte()).put(0.toByte()).putInt(0).putInt(0).putInt(0)
        }
        b.putInt(crc(bytes, b.position()))
        return bytes
    }
}
