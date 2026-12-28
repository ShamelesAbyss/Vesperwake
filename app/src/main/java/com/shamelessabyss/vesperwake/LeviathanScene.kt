// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.hypot

/** WorldLane owns the JNI scratch. Only the written prefix crosses to the render thread. */
internal class LeviathanReader {
    private val scratch = IntArray(640)

    fun read(rt: EidolithNativeRuntime?, sid: Long, road: WaterRoad?): LeviathanScene? {
        if (rt == null || sid <= 0 || road == null || sid != road.session || !road.expedition) return null
        val wild = road.wild ?: return null
        return LeviathanScene.decode(scratch, rt.readLeviathanFrame(scratch), wild)
    }
}

/** One LEV1 sample. Everything moves, collides, attacks and expires on Rust ticks only. */
internal class LeviathanScene private constructor(private val words: IntArray, private val boss: Int) {
    companion object {
        private const val HEADER = 8
        private const val SHOT = 6
        private const val LINK = 3
        private const val ACTOR = 4
        private const val STUCK = 1 shl 24
        private const val HUNT = 1 shl 25
        private const val PEARL = 0xfffff4d7.toInt()
        private const val GOLD = 0xffffcd77.toInt()
        private const val GREEN = 0xff93f9dd.toInt()
        private const val FIRE = 0xffff8143.toInt()
        private const val ICE = 0xff79e5ff.toInt()
        private const val VIOLET = 0xffd993ff.toInt()
        private const val HOSTILE = 0xffff664e.toInt()
        // Rust changes faction on a parry, retaining the original kind. A
        // returned enemy bolt or boss orb is jade once it is player-owned.
        private val fieldColors = intArrayOf(GOLD, PEARL, GREEN, VIOLET, FIRE, ICE, GOLD, GREEN,
            GREEN, GREEN, FIRE, GOLD, HOSTILE)
        private val huntColors = intArrayOf(0, GREEN, GREEN, FIRE, ICE, GOLD, VIOLET, GREEN, PEARL,
            GOLD, 0xff75bcff.toInt(), 0xffff815d.toInt())

        // The high byte is the Rust dodge clock and a two-bit direction.
        // Invalid telemetry never lights an evade or hides valid actors.
        private fun dodgeTicks(flags:Int):Int {
            val rest=flags ushr 24 and 63
            val side=flags ushr 30
            return if(rest>48 || side==3 || side!=0 && rest<38) -1 else rest
        }

        fun decode(src: IntArray, used: Int, wild: IntArray): LeviathanScene? {
            if (wild.size != 28 || wild[0] != 0x574c4431 ||
                used < HEADER || used > src.size || src[0] != 0x4c455631 ||
                src[1] !in 0..64 || src[2] !in 0..16 || src[3] !in 0..32 ||
                used != HEADER + src[1]*SHOT + src[2]*LINK + src[3]*ACTOR) return null
            val boss = when {
                wild[14] == 0 -> 0
                wild[14] in 1..3 && wild[11] in 1..10 -> wild[11]
                else -> return null
            }
            // A final blow may clear the last actor while a weapon is
            // recovering. Keep only a valid, live field clock in that case.
            if(used==HEADER && (boss!=0 || ((src[5] ushr 16 and 255) !in 1..20 &&
                    (src[5] ushr 8 and 255) !in 1..90 && dodgeTicks(src[5]) !in 1..48)))return null
            return LeviathanScene(src.copyOf(used), boss)
        }
    }

    // Preserve the low byte (LUMEN quality). All timers are emitted by Rust.
    val evadeRest=if(boss==0)dodgeTicks(words[5]) else 0
    val evadeDirection=if(evadeRest<38)0 else when(words[5] ushr 30){1->-1;2->1;else->0}
    val evading get()=evadeDirection!=0 && evadeRest>=42
    val riposte=if(boss==0) (words[5] ushr 8 and 255).takeIf { it<=90 } ?: 0 else 0
    val contacts get()=words[6]
    val blocks get()=words[7]
    // Sample only the freshly accepted staff volley. An ordinary fan, a
    // hostile orb and a reflected shaft can all coexist in the same pool.
    fun needleRelease(x:Double,y:Double):Boolean {
        if(!x.isFinite() || !y.isFinite() || boss!=0 || recovery!=14 || riposte!=0)return false
        var count=0
        for(j in HEADER until links step SHOT) {
            val info=words[j]
            if(info and 255!=3 || info ushr 16!=0)continue
            // Older fast bolts can still be flying at the next recovery.
            // Only an unstepped formation shares the release origin.
            if(kotlin.math.abs(words[j+1]-x.toFloat()*64f)>.5f ||
                kotlin.math.abs(words[j+2]-y.toFloat()*64f)>.5f)continue
            val dx=words[j+3]
            val dy=words[j+4]
            // Quantized 20.4 tiles/s in units of 1/64, rounded per axis.
            if(dx !in -1307..1307 || dy !in -1307..1307 ||
                dx*dx+dy*dy !in 1304*1304..1307*1307)continue
            if(++count==3)return true
        }
        return false
    }
    val recovery=if(boss==0) (words[5] ushr 16 and 255).takeIf { it<=20 } ?: 0 else 0

    /** A small split diamond over the hand. At most 12 quads, no idle work
     * or independent animation clock. Both wings shorten with the opening. */
    fun counterMark(b:LumenQuadBatch,x:Float,y:Float,u:Float) {
        if(riposte<=0 || u<=0f || !b.canFitScene(12))return
        val cy=y-1.33f*u
        val q=maxOf(1f,u*.056f)
        val reach=u*(.20f+.45f*riposte/90f)
        b.rect(x-2*q,cy-3*q,x+2*q,cy+3*q,0xd5231832.toInt())
        b.rect(x-q,cy-2*q,x+q,cy+2*q,GOLD)
        b.rect(x-2*q,cy-q,x+2*q,cy+q,PEARL)
        for(sign in -1..1 step 2) {
            val tip=x+sign*reach
            b.rect(minOf(x,tip),cy-q*.45f,maxOf(x,tip),cy+q*.45f,GREEN)
            for(j in -1..1) {
                val edge=tip+sign*(1-kotlin.math.abs(j))*q
                b.rect(edge-q,cy+(j-1)*q,edge+q,cy+(j+1)*q,GREEN)
            }
        }
    }

    private val links = HEADER + words[1]*SHOT
    private val actors = links + words[2]*LINK

    /** Read only the live field pair. Never expose mutable JNI words or
     * interpret a hunt segment, shot or unrelated ecology batch as a foe. */
    fun patrol(slot:Int):PatrolMember? {
        if(boss!=0 || words[3] !in 1..2 || slot !in 0 until words[3])return null
        val j=actors+slot*ACTOR
        return PatrolMember(slot,words[3],words[j] and 65535,words[j] ushr 16,
            words[j+1]/64.0,words[j+2]/64.0,words[j+3])
    }

    fun background(b: LumenQuadBatch, mx: Float, my: Float, cx: Double, cy: Double, u: Float,
                   heroX: Double, tick: Long, animate: Boolean) {
        if (u !in 1f..2048f) return
        if (boss != 0) {
            chain(b, mx, my, cx, cy, u, animate)
            return
        }
        // WLD1 has priority. Keep at least eleven of the sixteen native visitor
        // slots for the other WLF1 residents, even on a crowded field page.
        var shown = 0
        for (j in actors until words.size step ACTOR) {
            val id = words[j] and 65535
            val state = words[j] ushr 16
            val hp = words[j+3]
            if (id !in 4..43 || state > 11 || hp <= 0) continue
            val x = mx + ((words[j+1]/64.0 - cx)*u).toFloat()
            val y = my + ((words[j+2]/64.0 - cy)*u).toFloat()
            if (x !in -2*u..2*mx+2*u || y !in -2*u..2*my+2*u) continue
            if (shown == 4 || !b.canFitScene(1)) return
            shown++
            // Native bestiary command 8, atlas revision 3. LEV1 carries no
            // home cell. Keep mark zero instead of synthesizing a WLF1 ID.
            val dir = if (words[j+1]/64.0 <= heroX) 1 else -1
            val i = b.count*16
            b.rect(x, y, u, if (animate) Math.floorMod(tick, 240L).toFloat() else 0f, 0, 8)
            b.floats[i+4] = id.toFloat()
            b.floats[i+5] = dir.toFloat()
            b.floats[i+6] = when (state) {
                1 -> 11f
                4,5,6 -> 5f
                7 -> 8f
                8 -> 9f
                11 -> 7f
                else -> 0f
            }
            b.floats[i+7] = if (state == 0 || state == 9 || state == 11) 1f else 0f
            b.floats[i+8] = if (animate) 1f else 0f
            b.floats[i+9] = Math.floorMod((words[j+1] shr 2)*dir, 16).toFloat()
            b.floats[i+15] = 3f
            if (state == 7 && b.canFitScene(12)) {
                // The amber ring persists for exactly the native wind-up.
                for (s in -1..1 step 2) {
                    val dx = x+s*u
                    val dy = y+s*u
                    b.rect(dx-.06f*u, y-.45f*u, dx+.06f*u, y+.45f*u, GOLD)
                    b.rect(x-.45f*u, dy-.06f*u, x+.45f*u, dy+.06f*u, GOLD)
                    for (t in -1..1 step 2) {
                        dot(b, x+s*.85f*u, y+t*.56f*u, .095f*u, FIRE)
                        dot(b, x+s*.56f*u, y+t*.85f*u, .095f*u, FIRE)
                    }
                }
            } else if (state == 8 && b.canFitScene(3)) {
                val muzzle = x+dir*.72f*u
                dot(b, muzzle, y, .28f*u, 0x99ff633a.toInt())
                b.rect(muzzle-.46f*u,y-.06f*u,muzzle+.46f*u,y+.06f*u,PEARL)
                b.rect(muzzle-.06f*u,y-.36f*u,muzzle+.06f*u,y+.36f*u,PEARL)
            }
            // Field pair max HP is 40. Leave full-health actors unobstructed.
            if (hp in 1..39 && b.canFitScene(2)) {
                b.rect(x-.69f*u,y-1.45f*u,x+.69f*u,y-1.25f*u,0xff271936.toInt())
                b.rect(x-.64f*u,y-1.4f*u,x+(.032f*hp-.64f)*u,y-1.3f*u,HOSTILE)
            }
        }
    }

    private fun chain(b: LumenQuadBatch, mx: Float, my: Float, cx: Double, cy: Double, u: Float,
                      animate: Boolean) {
        val rim = when (boss) {
            2 -> GOLD
            3 -> 0xfff7c5ec.toInt()
            6 -> ICE
            else -> return
        }
        // Segment zero belongs to the existing boss head. Draw the plated
        // tail behind it and behind terrain. Never create extra hit markers.
        for (n in words[2]-1 downTo 1) {
            val j = links+n*LINK
            if (words[j+2] != n || words[j-1] != n-1) continue
            val x = mx + ((words[j]/64.0 - cx)*u).toFloat()
            val y = my + ((words[j+1]/64.0 - cy)*u).toFloat()
            if (x !in -2*u..2*mx+2*u || y !in -2*u..2*my+2*u) continue
            val dx = (words[j-3].toLong()-words[j])/64f
            val dy = (words[j-2].toLong()-words[j+1])/64f
            if (dx*dx + dy*dy > 4f) continue
            if (!b.canFitScene(6)) return
            val r = u*(.84f - .41f*n/words[2])
            dot(b, x+dx*u*.5f, y+dy*u*.5f, r*.74f, 0xff392841.toInt())
            b.gradient(x-r,y-.63f*r,x+r,y+.63f*r,0xff554066.toInt(),0xff231831.toInt())
            b.gradient(x-.68f*r,y-r,x+.68f*r,y+r,rim,0xff33213f.toInt())
            dot(b, x, y, .64f*r, 0xff442f56.toInt())
            dot(b, x, y, .33f*r, rim, if (animate) LumenQuadBatch.FX_EMISSIVE_GLOW else 0)
            dot(b, x-.12f*r, y-.12f*r, .12f*r, PEARL)
        }
    }

    fun shots(b: LumenQuadBatch, mx: Float, my: Float, cx: Double, cy: Double, u: Float,
              latest: RootsPanel?, animate: Boolean) {
        if (u !in 1f..2048f) return
        // Aurelia retains the newest spell and its full burst. Coincident
        // projectiles must not suppress one another or a separate field shot.
        var skip = if (latest != null && (latest.castWord ushr 12 and 15) == 0) latest.castWord and 15 else 0
        // Spend scarce space on hostile silhouettes before friendly tracers.
        for (pass in 0..1) for (j in HEADER until links step SHOT) {
            val info = words[j]
            val hunt = info and HUNT != 0
            val kind = info and 255
            val enemy = !hunt && (info ushr 16 and 255) != 0
            if (enemy != (pass == 0)) continue
            if (hunt) {
                if (boss == 0 || kind !in 1..11) continue
                if (kind == skip && latest != null && words[j+1] == latest.castX && words[j+2] == latest.castY) {
                    skip = 0
                    continue
                }
            } else if (kind !in fieldColors.indices) continue
            val x = mx + ((words[j+1]/64.0 - cx)*u).toFloat()
            val y = my + ((words[j+2]/64.0 - cy)*u).toFloat()
            if (x !in -2*u..2*mx+2*u || y !in -2*u..2*my+2*u) continue
            if (!b.canFitScene(2)) return
            val tint = if (enemy) HOSTILE else if (hunt) huntColors[kind] else fieldColors[kind]
            val r = (words[j+5]/64f).coerceIn(if (enemy) .21f else .13f, .38f)*u
            val vx = words[j+3].toFloat()
            val vy = words[j+4].toFloat()
            val speed = hypot(vx, vy)
            if (speed > 0 && info and STUCK == 0 && b.canFitScene(6)) {
                val dx = vx/speed*u*.18f
                val dy = vy/speed*u*.18f
                val trail = if (animate) LumenQuadBatch.FX_WEAPON_TRAIL else 0
                for (s in 4 downTo 1)
                    dot(b, x-dx*s, y-dy*s, r*(.88f-s*.12f), if (enemy && s == 4) GOLD else tint, trail)
            }
            dot(b, x, y, r, tint, if (animate) LumenQuadBatch.FX_EMISSIVE_GLOW else 0)
            dot(b, x, y, r*.52f, PEARL)
        }
    }

    private fun dot(b: LumenQuadBatch, x: Float, y: Float, r: Float, color: Int, flags: Int = 0) =
        b.rect(x-r, y-r, x+r, y+r, color, flags)
}
