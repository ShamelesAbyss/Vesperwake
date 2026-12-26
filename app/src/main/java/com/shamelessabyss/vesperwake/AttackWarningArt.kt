// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** WLD1 attack symbols. Neither the player nor the moving weak point
 * supplies coordinates here. The floor, flank and defense colors stay in
 * WaterRoad. The central silhouette is legible even with motion disabled. */
internal object AttackWarningArt {
    const val BUDGET=54 // Original maximum of three 18-point silence rings.
    private const val SIZE=15
    private const val CRIT=LumenQuadBatch.FLAG_CRITICAL

    /** Paint from dark to light. A rectangle may extend under a lighter
     * layer, but never into a hole. Compile once and reuse the packed runs. */
    private class Mark(ink:Int,body:Int,edge:Int,vararg rows:String) {
        val color=intArrayOf(ink,body,edge,0xfffbe6)
        val runs:IntArray
        init {
            require(rows.size==SIZE && rows.all { it.length==SIZE })
            val grid=IntArray(SIZE*SIZE) { ".#+*o".indexOf(rows[it/SIZE][it%SIZE]) }
            require(grid.all { it>=0 })
            val seen=BooleanArray(grid.size)
            val packed=IntArray(grid.size)
            var count=0
            for(tone in 1..4) {
                seen.fill(false)
                for(y in 0 until SIZE) for(x in 0 until SIZE) {
                    if(seen[y*SIZE+x] || grid[y*SIZE+x]!=tone) continue
                    var l=x
                    var r=x+1
                    while(l>0 && grid[y*SIZE+l-1]>=tone) l--
                    while(r<SIZE && grid[y*SIZE+r]>=tone) r++
                    var bottom=y+1
                    grow@ while(bottom<SIZE) {
                        for(i in l until r) if(grid[bottom*SIZE+i]<tone) break@grow
                        bottom++
                    }
                    for(j in y until bottom) for(i in l until r) seen[j*SIZE+i]=true
                    packed[count++]=l or (y shl 4) or (r shl 8) or (bottom shl 12) or ((tone-1) shl 16)
                }
            }
            require(count+6<=BUDGET)
            runs=packed.copyOf(count)
        }
    }

    // One-based effect IDs in Rust's published order.
    private val marks=arrayOf(
        // Snare • braided root noose
        Mark(0x512349,0xCC516E,0xFFAE67,
            "......###......",
            "....##***##....",
            "...#*o+++++#...",
            "..#*+#####++#..",
            "..#+#.....#+#..",
            "..#+#.....#+#..",
            "..#++#...#++#..",
            "...#++###++#...",
            ".#..##***##..#.",
            ".#+###+++###+#.",
            "..#+++***+++#..",
            "...##+#*#+##...",
            "..#++##+##++#..",
            ".#+##.###.##+#.",
            ".#...........#.",
        ),
        // Thorn Lash • hooked briar
        Mark(0x462144,0xD83F61,0xFF9B58,
            ".......#.......",
            "......#+#......",
            "......#*#......",
            ".....#*o+#.....",
            "..#..#*o+#..#..",
            ".#+#.#***#.#+#.",
            ".#*+##+*+##+*#.",
            ".#**+#+*+#+**#.",
            "..#*++#*#++*#..",
            "..#+*+#*#+*+#..",
            "...#+++++++#...",
            "....##+++##....",
            "......#+#......",
            "......#*#......",
            ".......#.......",
        ),
        // Quake • parted strata
        Mark(0x47263E,0xCE6541,0xFFD678,
            ".......#.......",
            "..##..#*#..##..",
            ".#o*#.#*#.#*o#.",
            "..##..#*#..##..",
            "......#*#......",
            ".####..#..####.",
            "#o***#...#***o#",
            "#****+#.#+****#",
            "#+++#...##+++#.",
            ".##++#.#*++##..",
            "..###+##+###...",
            ".....#+##......",
            ".....##........",
            "...............",
            "...............",
        ),
        // Silence • barred bell
        Mark(0x35204E,0x716BC7,0x94ECFF,
            "......###......",
            ".....#*o*#..##.",
            "....##+++###*#.",
            "...#**++++#*#..",
            "..#*o*+++#*+#..",
            "..#**+++#*#+#..",
            "..#*+++#*#++#..",
            "..#+++#*#+++#..",
            "..#++#*#++++#..",
            ".#++#*#++++++#.",
            "#**#*#********#",
            "###*###########",
            ".#*#..#*#......",
            "#*#....#.......",
            "##.............",
        ),
        // Undertow • curling whitecap
        Mark(0x152953,0x2585B3,0x53FBE1,
            ".......#####...",
            ".....##oooo*#..",
            "....#o*****+##.",
            "...#o*++####...",
            "..#**++#.......",
            "..#*++#..###...",
            ".#**++#.#**#...",
            ".#*+++##oo+#...",
            ".#*++++***+#...",
            "#**+++++++#..#.",
            "#*+++++++#.##*#",
            "#*+++++++##**+#",
            "#***********+#.",
            ".############..",
            "...............",
        ),
        // Lightning • split storm
        Mark(0x36235F,0x7163C9,0xFFF17C,
            "........####...",
            ".......#*oo#...",
            "......#*oo#....",
            ".....#*oo#.....",
            "....#*oo*#.....",
            "...#*oo*#......",
            "..#*ooo######..",
            ".#*oooooooo#...",
            ".#####*oo*#....",
            ".....#*o*#.....",
            ".....#**#......",
            "....#**#.......",
            "....#*#........",
            "...#+#.........",
            "...##..........",
        ),
        // Gust • three wind curls
        Mark(0x134263,0x459EBA,0x9FFBFD,
            ".......####....",
            "......#****#...",
            "......#*##o#...",
            ".......#.#*#...",
            "..#######**#...",
            ".#********+#...",
            "..#########.##.",
            ".###########*#.",
            "#*oooo******+#.",
            ".############..",
            "...#******+#...",
            "....#####*+#...",
            "......#.#*+#...",
            "......#***#....",
            ".......###.....",
        ),
        // Ember • forked flame
        Mark(0x61203E,0xEB4834,0xFFB835,
            "......#........",
            "......#+#......",
            ".....#+*#......",
            "....#++*+#..#..",
            "..#.#++**#.#+#.",
            ".#+#++***##*+#.",
            ".#++++*o*++*+#.",
            ".#++***oo***+#.",
            "#++**ooooo**++#",
            "#++*ooooooo*++#",
            "#++***oooo**++#",
            ".#++*******++#.",
            "..#+++++++++#..",
            "...#########...",
            "...............",
        ),
        // Fracture • broken crystal
        Mark(0x332455,0x9555CF,0xF1AEFC,
            "......###......",
            ".....#*o*#.....",
            "....#*oo*+#....",
            "...#**o*++#....",
            "..#****+###....",
            ".#++++###..#...",
            ".#+++#...##+#..",
            ".#+##..##**+#..",
            ".##..##****+#..",
            "...##*oo**+#...",
            "...#****++#....",
            "....#**++#.....",
            ".....#++#......",
            "......##.......",
            "...............",
        ),
        // Spores • luminous cap
        Mark(0x292043,0x986AC7,0xADFF89,
            ".#.....#.......",
            "#*#...#*#...##.",
            ".#.....#...#o*#",
            ".....#####..##.",
            "...##*****##...",
            "..#+**oo***+#..",
            ".#+++*****+++#.",
            "#**+++++++++**#",
            "#*************#",
            ".#####+++#####.",
            ".....#*o+#.....",
            ".....#*o+#.....",
            "....#**o++#....",
            "...#**+++#+#...",
            "....######.....",
        ),
        // Meteor • molten core
        Mark(0x4B193D,0xE85443,0xFFC455,
            ".............##",
            "..........###*#",
            "........##***#.",
            "......##**o*#..",
            "....##***o*+#..",
            "...#*oo***+#...",
            "..#**+++**+#...",
            ".#*+++++++#....",
            ".#*++#++++#....",
            "#*++#*#+++#....",
            "#*+++#+++#.....",
            "#**+++++#......",
            ".#****##.......",
            "..####.........",
            "...............",
        ),
    )

    fun draw(b:LumenQuadBatch,effect:Int,impact:Float,line:Float,span:Float,u:Float,
             progress:Float,motion:Boolean) {
        if(effect !in 1..marks.size || span<=0f || u<=0f) return
        val mark=marks[effect-1]
        // Admit an entire symbol or leave the already committed lane intact.
        // Never spend the player's critical reserve on optional flourishes.
        if(!b.canFitScene(mark.runs.size)) return
        val pixel=minOf(u*.087f,span*.119f)
        val l=impact-pixel*7.5f
        val t=line-u*2.28f-pixel*7.5f
        for(run in mark.runs) {
            b.rect(l+pixel*(run and 15),t+pixel*(run ushr 4 and 15),
                l+pixel*(run ushr 8 and 15),t+pixel*(run ushr 12 and 15),
                mark.color[run ushr 16] or 0xff000000.toInt(),CRIT)
        }
        if(span<u || !b.canFitScene(6)) return
        // Move paired, tile-bounded details only along the captured lane.
        // Zero animation permission keeps even the secondary shapes still.
        val p=if(motion) progress.coerceIn(0f,1f) else .65f
        for(side in -1..1 step 2) for(i in 0..2) {
            val d=i*.5f
            val crest=if(i==1) 1f else 0f
            val x:Float
            val h:Float
            val w:Float
            val height:Float
            when(effect) {
                1 -> { // roots curl back into the lane
                    x=.82f-.19f*crest; h=.39f+.83f*d+.18f*p; w=.16f; height=.39f
                }
                2 -> { // three staggered barbs erupt from each lip
                    x=.48f+.37f*d; h=.19f; w=.105f; height=.3f+p*(.34f+.51f*d)
                }
                3 -> { // moving stone shoulders
                    x=.41f+.45f*d; h=.27f+(.16f+.48f*p)*crest; w=.25f; height=.24f
                }
                4 -> { // closing sound wave
                    x=.76f+.12f*crest-.34f*p; h=.83f+.66f*d; w=.13f; height=.29f
                }
                5 -> { // water pulls inward
                    x=.72f+.12f*d-.34f*p; h=.43f+.23f*d; w=.31f; height=.10f
                }
                6 -> { // jagged descending forks
                    x=.82f-.13f*crest; h=1.28f+.82f*d-.86f*p; w=.16f; height=.44f
                }
                7 -> { // lateral gust
                    x=.42f+.34f*p+.1f*crest; h=.87f+.5f*d; w=.31f; height=.10f
                }
                8 -> { // rising cinders
                    x=.85f-.25f*d; h=.4f+.56f*d+.63f*p; w=.16f-.06f*d; height=.26f-.12f*d
                }
                9 -> { // shattering facets
                    x=.36f+.43f*d; h=.33f+.34f*d+.44f*p*d; w=.2f; height=.29f-.15f*d
                }
                10 -> { // spore clouds
                    x=.81f-.27f*crest; h=.45f+.89f*d+.38f*p; w=.14f+.08f*crest; height=w
                }
                else -> { // angled meteor trails
                    x=.61f+.24f*d; h=1.4f+.68f*d-1.1f*p; w=.21f-.08f*d; height=.38f
                }
            }
            val center=impact+side*minOf(x*span,span-w*u*.5f)
            val bottom=line-h*u
            b.rect(center-w*u*.5f,bottom-u*height,center+w*u*.5f,bottom,
                mark.color[if(i==1) 3 else 2] or 0xff000000.toInt(),CRIT)
        }
    }
}
