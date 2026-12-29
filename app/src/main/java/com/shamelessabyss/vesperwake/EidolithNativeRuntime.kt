// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.os.SystemClock
import android.view.Surface

/**
 * Host lifecycle owner for the unified EIDOLITH native runtime:
 * LUMEN Direct Vulkan + STRATA/KINETIC/AEGIS/VELOCITY/SENTINEL + RESONANCE AAudio.
 * Activity and surface work runs on the main looper. Simulation and save
 * callbacks run on WorldLane. No other thread may borrow the native handle.
 */
internal class EidolithNativeRuntime : AutoCloseable {
    @Volatile private var handle: Long = 0L
    private var closing = false // main looper only
    private var hadSurface = false
    val isActive: Boolean get() = handle != 0L
    val isAudioActive: Boolean
        get() {
            val h = handle
            return h != 0L && runCatching { nativeIsAudioActive(h) }.getOrDefault(false)
        }
    @Volatile var isVulkanActive: Boolean = false
        private set

    fun uploadTerrainAtlas(width: Int, height: Int, rgba: ByteArray): Boolean {
        val h = handle
        if (h == 0L || width <= 0 || height <= 0) return false
        return runCatching { nativeUploadTerrainAtlas(h, width, height, rgba) }.getOrDefault(false)
    }

    fun uploadSurveyorAtlas(width: Int, height: Int, rgba: ByteArray): Boolean {
        val h = handle
        if (h == 0L || width <= 0 || height <= 0) return false
        return runCatching { nativeUploadSurveyorAtlas(h, width, height, rgba) }.getOrDefault(false)
    }

    fun uploadSceneAtlas(rgba: ByteArray): Boolean {
        val h = handle
        return h != 0L && rgba.size == 512*512*4 && nativeUploadSceneAtlas(h, rgba)
    }

    fun uploadUiAtlas(width: Int, height: Int, rgba: ByteArray): Boolean {
        val h = handle
        if (h == 0L || width <= 0 || height <= 0) return false
        return runCatching { nativeUploadUiAtlas(h, width, height, rgba) }.getOrDefault(false)
    }

    fun uploadNativeFontAtlas(): Boolean {
        val h = handle
        return h != 0L && runCatching { nativeUploadNativeFontAtlas(h) }.getOrDefault(false)
    }

    fun start(
        seed: Long = 0xE1D0_1174L,
        worldPreset: Int = 2,
        displayHz: Int = 120,
        sampleRateHz: Int = 48_000,
    ): Boolean {
        if (closing) return false
        if (handle != 0L || !nativeLoaded) return handle != 0L
        handle = runCatching { nativeCreate(seed, worldPreset, displayHz, sampleRateHz) }.getOrDefault(0L)
        return handle != 0L
    }

    fun attachSurface(surface: Surface, width: Int, height: Int): Boolean {
        val h = handle
        if (h == 0L || width <= 0 || height <= 0) return false
        val ok = runCatching { nativeAttachSurface(h, surface, width, height) }.getOrDefault(false)
        if (ok) hadSurface = true
        isVulkanActive = ok
        return ok
    }

    fun resizeSurface(width: Int, height: Int): Boolean {
        val h = handle
        if (h == 0L || width <= 0 || height <= 0) return false
        val ok = runCatching { nativeResizeSurface(h, width, height) }.getOrDefault(false)
        isVulkanActive = ok
        return ok
    }

    fun detachSurface() {
        isVulkanActive = false
        val h = handle
        if (h != 0L) runCatching { nativeDetachSurface(h) }
    }

    fun renderVulkanFrame(
        cols: Int,
        rows: Int,
        terrainIds: ShortArray,
        lightLevels: ByteArray,
        originX: Float,
        originY: Float,
        tilePitchPx: Float,
        viewW: Int,
        viewH: Int,
        skyTopArgb: Int,
        skyHorizonArgb: Int,
        daylight: Float,
        bgFloats: FloatArray? = null,
        bgFlags: IntArray? = null,
        bgCount: Int = 0,
        fgFloats: FloatArray? = null,
        fgFlags: IntArray? = null,
        fgCount: Int = 0,
        terrainDirty: Boolean = true,
        lightsDirty: Boolean = true,
    ): Boolean {
        val h = handle
        if (h == 0L || !isVulkanActive) return false
        return runCatching {
            nativeRenderVulkanFrame(
                h, cols, rows, terrainIds, lightLevels,
                originX, originY, tilePitchPx, viewW, viewH,
                skyTopArgb, skyHorizonArgb, daylight,
                bgFloats, bgFlags, bgCount,
                fgFloats, fgFlags, fgCount,
                terrainDirty, lightsDirty,
            )
        }.getOrDefault(false)
    }

    fun step(
        displayHz: Int,
        thermalSeverity: Int = 0,
        audioFocus: Int = 0,
        moveX: Float = 0f,
        moveY: Float = 0f,
        jumpPressed: Boolean = false,
        jumpHeld: Boolean = false,
        foldTransition: Boolean = false,
        displayOnly: Boolean = false,
    ): Boolean {
        val h = handle
        if (h == 0L) return false
        val tsUs = SystemClock.elapsedRealtimeNanos() / 1_000L
        return nativeStep(h, tsUs, displayHz, thermalSeverity, audioFocus, moveX, moveY, jumpPressed, jumpHeld, foldTransition, displayOnly)
    }

    fun syncWorld(seed: Long, playerX: Long, playerY: Long, hp: Long, invCount: Long) {
        val h = handle
        if (h != 0L) nativeSyncWorld(h, seed, playerX, playerY, hp, invCount)
    }

    fun beginWorldSession(seed: Long): Long {
        val h = handle
        return if (h != 0L) runCatching { nativeBeginWorldSession(h, seed) }.getOrDefault(0L) else 0L
    }

    fun setQaRejectEdits(reject: Boolean) {
        val h = handle
        if (h != 0L) runCatching { nativeSetQaRejectEdits(h, reject) }
    }

    fun authorizeTileEdit(
        sessionId: Long,
        eventId: Long,
        tileX: Long,
        tileY: Long,
        newMaterial: Int,
        playerX: Float,
        playerY: Float,
    ): Long {
        val h = handle
        return if (h != 0L) runCatching {
            nativeAuthorizeTileEdit(h, sessionId, eventId, tileX, tileY, newMaterial, playerX, playerY)
        }.getOrDefault(-1L) else -1L
    }

    /** Returns packed flags (bit 0 = grounded, bit 1 = jumpHeld), or negative on failure. */
    fun stepAuthoritativeBody(
        x: Double,
        y: Double,
        vy: Double,
        jumpHeld: Boolean,
        moveAxis: Double,
        jumpPressed: Boolean,
        solidMask5x5: Int,
        outState: DoubleArray,
    ): Int {
        val h = handle
        return if (h != 0L) runCatching {
            nativeStepAuthoritativeBody(h, x, y, vy, jumpHeld, moveAxis, jumpPressed, solidMask5x5, outState)
        }.getOrDefault(-1) else -1
    }

    fun applyTileEdit(tileX: Long, tileY: Long, newMaterial: Int, playerX: Float, playerY: Float): Long {
        val h = handle
        return if (h != 0L) nativeApplyTileEdit(h, tileX, tileY, newMaterial, playerX, playerY) else -1L
    }

    fun playSound(soundId: Int, priority: Int = 5, gain: Float = 0.75f, dx: Float = 0f, dy: Float = 0f) {
        val h = handle
        if (h != 0L) nativePlaySound(h, soundId, priority, gain, dx, dy)
    }

    fun setAudioVolumes(master: Int, music: Int, ambience: Int, sfx: Int, muted: Boolean, creatures: Int=sfx) {
        val h = handle
        if (h != 0L) runCatching { nativeSetAudioVolumes(h, master, music, ambience, sfx, creatures, muted) }
    }

    fun setMusicState(trackId: Int, targetGainPct: Int) {
        val h = handle
        if (h != 0L) runCatching { nativeSetMusicState(h, trackId, targetGainPct) }
    }

    fun setAmbienceState(biomeId: Int, rainPct: Int, underground: Boolean, targetGainPct: Int) {
        val h = handle
        if (h != 0L) runCatching { nativeSetAmbienceState(h, biomeId, rainPct, underground, targetGainPct) }
    }

    fun setPaused(paused: Boolean) {
        val h = handle
        if (h != 0L) nativeSetPaused(h, paused)
    }

    fun setLifecycleState(state: Int) {
        val h = handle
        if (h != 0L) runCatching { nativeSetLifecycleState(h, state) }
    }

    fun exportSentinelJson(): String {
        val h = handle
        return if (h != 0L) nativeExportSentinelJson(h) else "{}"
    }

    fun getBackendInfoJson(): String {
        val h = handle
        return if (h != 0L) nativeGetBackendInfoJson(h) else "{\"active_backend\":\"UNINITIALIZED\"}"
    }

    /** Four proof words. A twelve-word destination also requests the last
     * published GPU, queue, fence, build, acquire, record, submit and present costs in µs. */
    fun vulkanProofSnapshot(out4: LongArray) {
        val h = handle
        if (h == 0L || out4.size < 4) {
            if (out4.size >= 4) { out4[0] = 0L; out4[1] = 0L; out4[2] = 0L; out4[3] = 0L }
            return
        }
        runCatching { nativeVulkanProofSnapshot(h, out4) }.onFailure {
            out4[0] = 0L; out4[1] = 0L; out4[2] = 0L; out4[3] = 0L
        }
    }

    fun createContinentalSave(seed: Long, idHigh: Long, idLow: Long, size: Int, difficulty:Int=1): ByteArray? =
        if (nativeLoaded) runCatching { nativeCreateContinentalSave(seed,idHigh,idLow,size,difficulty) }.getOrNull() else null

    fun forgePreview(seed:Long,size:Int,config:IntArray):IntArray? =
        if(nativeLoaded) runCatching { nativeForgePreview(seed,size,config) }.getOrNull() else null

    fun forgeCreate(seed:Long,world:java.util.UUID,size:Int,difficulty:Int,hero:java.util.UUID?,config:IntArray):ByteArray? =
        if(nativeLoaded) runCatching {
            nativeForgeCreate(seed,world.mostSignificantBits,world.leastSignificantBits,size,difficulty,
                hero!=null,hero?.mostSignificantBits?:0L,hero?.leastSignificantBits?:0L,config)
        }.getOrNull() else null

    fun forgeBirth(seed:Long,world:java.util.UUID,size:Int,difficulty:Int,hero:java.util.UUID?,config:IntArray,choice:Int):ByteArray? =
        if(nativeLoaded) runCatching {
            nativeForgeCreateV2(seed,world.mostSignificantBits,world.leastSignificantBits,size,difficulty,
                hero!=null,hero?.mostSignificantBits?:0L,hero?.leastSignificantBits?:0L,config,choice)
        }.getOrNull() else null

    fun createWatershed(seed:Long,world:java.util.UUID,size:Int,difficulty:Int,hero:java.util.UUID?,overdrive:Boolean=false,unified:Boolean=false):ByteArray? =
        if(nativeLoaded) runCatching {
            nativeCreateWatershed(seed,world.mostSignificantBits,world.leastSignificantBits,size,difficulty,
                hero!=null,hero?.mostSignificantBits?:0L,hero?.leastSignificantBits?:0L,overdrive,unified)
        }.getOrNull() else null

    fun createOathSave(seed:Long, world:java.util.UUID, size:Int, difficulty:Int, hero:java.util.UUID):ByteArray? =
        if(nativeLoaded) runCatching {
            nativeCreateOathSave(seed,world.mostSignificantBits,world.leastSignificantBits,size,difficulty,
                hero.mostSignificantBits,hero.leastSignificantBits)
        }.getOrNull() else null

    fun worldIsContinental(): Boolean {
        val h = handle
        return h != 0L && runCatching { nativeWorldIsContinental(h) }.getOrDefault(false)
    }

    fun worldTile(x: Int, y: Int): Int {
        val h = handle
        return if (h != 0L) runCatching { nativeWorldTerrainQuery(h, x, y, false) }.getOrDefault(-1) else -1
    }

    fun worldElevation(x: Int): Int? {
        val h = handle
        return if (h != 0L) runCatching { nativeWorldTerrainQuery(h, x, 0, true) }.getOrNull()?.takeUnless { it == Int.MIN_VALUE } else null
    }

    fun worldBegin(seed: Long): Long {
        val h = handle
        return if (h != 0L) runCatching { nativeWorldBegin(h, seed) }.getOrDefault(0L) else 0L
    }

    fun worldDecode(bytes: ByteArray): Long {
        val h = handle
        return if (h != 0L) runCatching { nativeWorldDecode(h, bytes) }.getOrDefault(0L) else 0L
    }

    fun worldEncode(): ByteArray? {
        val h = handle
        return if (h != 0L) runCatching { nativeWorldEncode(h) }.getOrNull() else null
    }

    fun worldStepTick(moveAxis: Double, jumpPressed: Boolean, outPose3: DoubleArray, outMeta3: LongArray): Int {
        val h = handle
        return if (h != 0L) runCatching {
            nativeWorldStepTick(h, moveAxis, jumpPressed, outPose3, outMeta3)
        }.getOrDefault(-1) else -1
    }

    fun worldWorkMine(sessionId: Long, eventId: Long, tx: Int, ty: Int): Int {
        val h = handle
        return if (h != 0L) runCatching {
            nativeWorldWorkMine(h, sessionId, eventId, tx, ty)
        }.getOrDefault(-1) else -1
    }

    fun worldPlace(sessionId: Long, eventId: Long, tx: Int, ty: Int, tile: Int): Int {
        val h = handle
        return if (h != 0L) runCatching {
            nativeWorldPlace(h, sessionId, eventId, tx, ty, tile)
        }.getOrDefault(-1) else -1
    }

    fun waterRoad(session: Long, revision: Int, verb: Int, rune: Int, out: IntArray): Int {
        val h = handle
        return if (h == 0L) -1 else nativeWaterRoad(h, session, revision, verb, rune, out)
    }

    fun worldCraft(recipeId: Int, amount: Int): Boolean {
        val h = handle
        return h != 0L && runCatching { nativeWorldCraft(h, recipeId, amount) }.getOrDefault(false)
    }

    fun worldMineralState(outState4: IntArray): Boolean {
        val h = handle
        return h != 0L && outState4.size >= 4 && runCatching { nativeWorldMineralState(h, outState4) }.getOrDefault(false)
    }

    fun worldCraftPick(): Boolean {
        val h = handle
        return h != 0L && runCatching { nativeWorldCraftPick(h) }.getOrDefault(false)
    }

    fun worldBuildCamp(x0: Int, y0: Int): Boolean {
        val h = handle
        return h != 0L && runCatching { nativeWorldBuildCamp(h, x0, y0) }.getOrDefault(false)
    }

    fun worldBuildSwitchback(x0: Int, y0: Int, dir: Int): Boolean {
        val h = handle
        return h != 0L && runCatching { nativeWorldBuildSwitchback(h, x0, y0, dir) }.getOrDefault(false)
    }

    fun worldPilotCut(tx: Int, ty: Int, dir: Int): Boolean {
        val h = handle
        return h != 0L && runCatching { nativeWorldPilotCut(h, tx, ty, dir) }.getOrDefault(false)
    }

    fun worldSpendLumen(): Boolean {
        val h = handle
        return h != 0L && runCatching { nativeWorldSpendLumen(h) }.getOrDefault(false)
    }

    fun worldReadSnapshot(outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int {
        val h = handle
        return if (h != 0L) runCatching {
            nativeWorldReadSnapshot(h, outPose3, outInv6, outMeta4)
        }.getOrDefault(-1) else -1
    }

    fun worldSampleViewport(left: Int, top: Int, cols: Int, rows: Int, outCells: ByteArray, geological: Boolean = false): Int {
        val h = handle
        return if (h != 0L) runCatching {
            nativeWorldSampleViewport(h, left, top, cols, rows, outCells, geological)
        }.getOrDefault(-1) else -1
    }

    fun worldBellBegin(x: Int, y: Int, lampX: Int, warningWindow: Int): Boolean {
        val h = handle
        return h != 0L && runCatching { nativeWorldBellBegin(h, x, y, lampX, warningWindow) }.getOrDefault(false)
    }

    fun worldBellTick(guardPressed: Boolean, outView6: LongArray): Int {
        val h = handle
        return if (h != 0L) runCatching {
            nativeWorldBellTick(h, guardPressed, outView6)
        }.getOrDefault(0) else 0
    }

    fun worldBellCancel() {
        val h = handle
        if (h != 0L) runCatching { nativeWorldBellCancel(h) }
    }

    fun readLeviathanFrame(outInts: IntArray): Int {
        val h = handle
        return if (h != 0L) runCatching { nativeReadLeviathanFrame(h, outInts) }.getOrDefault(-1) else -1
    }

    override fun close() {
        val main = android.os.Looper.getMainLooper()
        check(android.os.Looper.myLooper() == main)
        if (closing) return
        closing = true
        isVulkanActive = false
        // Revoke the renderer before the replacement Activity can attach.
        // The outgoing world still owns its runtime for the ordered save.
        if (hadSurface && handle != 0L) nativeRetireGraphics(handle)
        // Field.close has cancelled the periodic task. Drain its running tick
        // and onPause save before revoking access on the only world worker.
        // Main may still be using a borrowed handle, so destroy on the next
        // main turn. Both lanes see zero before the host can be freed.
        val owner = android.os.Handler(main)
        WorldLane.worker.execute {
            val retired = handle
            handle = 0L
            if (retired != 0L) owner.post { nativeDestroy(retired) }
        }
    }

    companion object {
        const val SOUND_FOOTSTEP = 0
        const val SOUND_JUMP = 1
        const val SOUND_LANDING = 2
        const val SOUND_MINING_IMPACT = 3
        const val SOUND_CAVE_AMBIENCE = 4
        const val SOUND_PLACEMENT = 5
        const val SOUND_UI_CLICK = 6
        const val SOUND_CRAFT = 7
        const val SOUND_ECHO = 8
        const val SOUND_BELL = 9
        const val SOUND_WAY_YOU_MADE = 10

        const val LIFECYCLE_ACTIVE_PLAY = 0
        const val LIFECYCLE_LOADING = 1
        const val LIFECYCLE_PAUSED_MENU = 2
        const val LIFECYCLE_BACKGROUNDED = 3
        const val LIFECYCLE_DOCUMENT_PICKER = 4
        const val LIFECYCLE_SURFACE_RECOVERY = 5

        private val nativeLoaded: Boolean = try {
            System.loadLibrary("vesper_eidolith")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }

        fun archiveAllowed(bytes:ByteArray,id:java.util.UUID):Boolean = nativeLoaded && runCatching {
            nativeArchiveAllowed(bytes,id.mostSignificantBits,id.leastSignificantBits)
        }.getOrDefault(false)
        @JvmStatic private external fun nativeArchiveAllowed(bytes:ByteArray,high:Long,low:Long):Boolean
        @JvmStatic private external fun nativeCreate(seed: Long, worldPreset: Int, displayHz: Int, sampleRateHz: Int): Long
        @JvmStatic private external fun nativeStep(
            handle: Long, timestampUs: Long, displayHz: Int, thermalSeverity: Int, audioFocus: Int,
            moveX: Float, moveY: Float, jumpPressed: Boolean, jumpHeld: Boolean, foldTransition: Boolean, displayOnly: Boolean,
        ): Boolean
        @JvmStatic private external fun nativeSetPaused(handle: Long, paused: Boolean)
        @JvmStatic private external fun nativeSetLifecycleState(handle: Long, state: Int)
        @JvmStatic private external fun nativeAttachSurface(handle: Long, surface: Surface, width: Int, height: Int): Boolean
        @JvmStatic private external fun nativeResizeSurface(handle: Long, width: Int, height: Int): Boolean
        @JvmStatic private external fun nativeRetireGraphics(handle: Long)
        @JvmStatic private external fun nativeDetachSurface(handle: Long)
        @JvmStatic private external fun nativeUploadTerrainAtlas(handle: Long, width: Int, height: Int, rgba: ByteArray): Boolean
        @JvmStatic private external fun nativeUploadSurveyorAtlas(handle: Long, width: Int, height: Int, rgba: ByteArray): Boolean
        @JvmStatic private external fun nativeUploadSceneAtlas(handle: Long, rgba: ByteArray): Boolean
        @JvmStatic private external fun nativeUploadUiAtlas(handle: Long, width: Int, height: Int, rgba: ByteArray): Boolean
        @JvmStatic private external fun nativeUploadNativeFontAtlas(handle: Long): Boolean
        @JvmStatic private external fun nativeIsAudioActive(handle: Long): Boolean
        @JvmStatic private external fun nativeRenderVulkanFrame(
            handle: Long, cols: Int, rows: Int, terrainIds: ShortArray, lightLevels: ByteArray,
            originX: Float, originY: Float, tilePitchPx: Float, viewW: Int, viewH: Int,
            skyTopArgb: Int, skyHorizonArgb: Int, daylight: Float,
            bgFloats: FloatArray?, bgFlags: IntArray?, bgCount: Int,
            fgFloats: FloatArray?, fgFlags: IntArray?, fgCount: Int,
            terrainDirty: Boolean, lightsDirty: Boolean,
        ): Boolean
        @JvmStatic private external fun nativeSyncWorld(handle: Long, seed: Long, playerX: Long, playerY: Long, hp: Long, invCount: Long)
        @JvmStatic private external fun nativeApplyTileEdit(handle: Long, tileX: Long, tileY: Long, newMaterial: Int, playerX: Float, playerY: Float): Long
        @JvmStatic private external fun nativeBeginWorldSession(handle: Long, seed: Long): Long
        @JvmStatic private external fun nativeSetQaRejectEdits(handle: Long, reject: Boolean)
        @JvmStatic private external fun nativeAuthorizeTileEdit(
            handle: Long, sessionId: Long, eventId: Long,
            tileX: Long, tileY: Long, newMaterial: Int, playerX: Float, playerY: Float,
        ): Long
        @JvmStatic private external fun nativeStepAuthoritativeBody(
            handle: Long, x: Double, y: Double, vy: Double, jumpHeld: Boolean,
            moveAxis: Double, jumpPressed: Boolean, solidMask5x5: Int, outState: DoubleArray,
        ): Int
        @JvmStatic private external fun nativePlaySound(handle: Long, soundId: Int, priority: Int, gain: Float, dx: Float, dy: Float)
        @JvmStatic private external fun nativeSetAudioVolumes(handle: Long, master: Int, music: Int, ambience: Int, sfx: Int, creatures: Int, muted: Boolean)
        @JvmStatic private external fun nativeSetMusicState(handle: Long, trackId: Int, targetGainPct: Int)
        @JvmStatic private external fun nativeSetAmbienceState(handle: Long, biomeId: Int, rainPct: Int, underground: Boolean, targetGainPct: Int)
        @JvmStatic private external fun nativeExportSentinelJson(handle: Long): String
        @JvmStatic private external fun nativeGetBackendInfoJson(handle: Long): String
        @JvmStatic private external fun nativeVulkanProofSnapshot(handle: Long, out4: LongArray)
        @JvmStatic private external fun nativeWorldBegin(handle: Long, seed: Long): Long
        @JvmStatic private external fun nativeCreateContinentalSave(seed: Long, idHigh: Long, idLow: Long, size: Int,difficulty:Int): ByteArray?
        @JvmStatic private external fun nativeForgePreview(seed:Long,size:Int,config:IntArray):IntArray?
        @JvmStatic private external fun nativeForgeCreate(seed:Long,high:Long,low:Long,size:Int,difficulty:Int,sworn:Boolean,heroHigh:Long,heroLow:Long,config:IntArray):ByteArray?
        @JvmStatic private external fun nativeForgeCreateV2(seed:Long,high:Long,low:Long,size:Int,difficulty:Int,sworn:Boolean,heroHigh:Long,heroLow:Long,config:IntArray,choice:Int):ByteArray?
        @JvmStatic private external fun nativeForgeAffliction(seed:Long,choice:Int):Int
        fun forgeAffliction(seed:Long,choice:Int):Int =
            if(nativeLoaded) runCatching { nativeForgeAffliction(seed,choice) }.getOrDefault(0) else 0
        @JvmStatic private external fun nativeCreateWatershed(seed:Long,high:Long,low:Long,size:Int,difficulty:Int,sworn:Boolean,heroHigh:Long,heroLow:Long,overdrive:Boolean,unified:Boolean):ByteArray?
        @JvmStatic private external fun nativeCreateOathSave(seed:Long,high:Long,low:Long,size:Int,difficulty:Int,heroHigh:Long,heroLow:Long):ByteArray?
        @JvmStatic private external fun nativeWorldIsContinental(handle: Long): Boolean
        @JvmStatic private external fun nativeWorldTerrainQuery(handle: Long, x: Int, y: Int, elevation: Boolean): Int
        @JvmStatic private external fun nativeWorldDecode(handle: Long, bytes: ByteArray): Long
        @JvmStatic private external fun nativeWorldEncode(handle: Long): ByteArray?
        @JvmStatic private external fun nativeWorldStepTick(handle: Long, moveAxis: Double, jumpPressed: Boolean, outPose3: DoubleArray, outMeta3: LongArray): Int
        @JvmStatic private external fun nativeWorldWorkMine(handle: Long, sessionId: Long, eventId: Long, tx: Int, ty: Int): Int
        @JvmStatic private external fun nativeWorldPlace(handle: Long, sessionId: Long, eventId: Long, tx: Int, ty: Int, tile: Int): Int
        @JvmStatic private external fun nativeWaterRoad(handle: Long, session: Long, revision: Int, verb: Int, rune: Int, out: IntArray): Int
        @JvmStatic private external fun nativeWorldCraft(handle: Long, recipeId: Int, amount: Int): Boolean
        @JvmStatic private external fun nativeWorldMineralState(handle: Long, outState4: IntArray): Boolean
        @JvmStatic private external fun nativeWorldCraftPick(handle: Long): Boolean
        @JvmStatic private external fun nativeWorldBuildCamp(handle: Long, x0: Int, y0: Int): Boolean
        @JvmStatic private external fun nativeWorldBuildSwitchback(handle: Long, x0: Int, y0: Int, dir: Int): Boolean
        @JvmStatic private external fun nativeWorldPilotCut(handle: Long, tx: Int, ty: Int, dir: Int): Boolean
        @JvmStatic private external fun nativeWorldSpendLumen(handle: Long): Boolean
        @JvmStatic private external fun nativeWorldReadSnapshot(handle: Long, outPose3: DoubleArray, outInv6: IntArray, outMeta4: LongArray): Int
        @JvmStatic private external fun nativeWorldSampleViewport(handle: Long, left: Int, top: Int, cols: Int, rows: Int, outCells: ByteArray, geological: Boolean): Int
        @JvmStatic private external fun nativeWorldBellBegin(handle: Long, x: Int, y: Int, lampX: Int, warningWindow: Int): Boolean
        @JvmStatic private external fun nativeWorldBellTick(handle: Long, guardPressed: Boolean, outView6: LongArray): Int
        @JvmStatic private external fun nativeWorldBellCancel(handle: Long)
        @JvmStatic private external fun nativeReadLeviathanFrame(handle: Long, outInts: IntArray): Int
        @JvmStatic private external fun nativeDestroy(handle: Long)
    }
}
