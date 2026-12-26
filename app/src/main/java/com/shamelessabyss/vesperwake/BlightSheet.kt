// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.PrismaAtlas

/** Binding 1 uses NEAREST. The final three padded slots follow the
 * twenty-four Surveyor poses. Only the in-memory upload uses this tail.
 * Each of the eight frames has at least one clear texel on every side. */
internal object BlightSheet {
    const val X=216
    const val Y=104
    const val WIDTH=108
    const val HEIGHT=52
    const val W=24
    const val H=22
    fun left(ripe:Boolean,beat:Int)=X+1+27*((if(ripe)2 else 0)+beat)
    fun top(kind:Int)=Y+2+26*(kind-1)

    // Closed orchid | Black Prism | twining shoot | Living Geode
    private val art=arrayOf(
        "........................ ........................ ........................ ..........iy............",
        "........................ ...........l............ ........................ .........iyob...........",
        "........................ ..........lmb........... ........................ ........ioryob....b.....",
        "........................ .........lmplb.......... ...........i............ .......iyob.bob..ryb....",
        "...........lb........... .........blmpmb......... ..........iyo........... ......oyb..broyybyyb....",
        "..........lmpb.......... .lpb....bmplkmb....bpl.. .........oyrob.......... .....oyb..bbyyiyyorb....",
        ".........lmpkb.......... .blmpb..bmpkkpmb..bpmlb. ........yob.bo...ry..... .....b...byoborrobyb....",
        ".........bmplpb......... .bpmlmbbpakkakpbbmlmpb.. .......yo...bo..byw..... .........royiywoyob.....",
        "........blpkmpb......... ..bpmlmppakksakppmlmpb.. .......b....yoooorb..... .........boywwiiyyb.....",
        "........bapmkmpb........ ..bbpmmmpakkkkapmmmpbb.. ........r....brobb...... .........byowiyoyrb.....",
        "........btpmmptb........ ....bbptapkkkapattbb.... .......ryorb.oyb........ ..........bryooyrb......",
        ".......bbtaattbb........ ....bpmmpbpapbpmmpb..... ........byorbywb........ ........hrbbrrrbb.......",
        ".........bpttbb......... ....blmpb.bab.bplmb..... .........bryoyb......... ....byhrb..orb...bo.....",
        "...........tb........... .....lmb..batb..bml..... ..........booob......... ...byorb..boob..byhb....",
        "...........atb.......... ......b...batb...b...... ..........hrb........... ....brb..byrb..byorb....",
        ".....aa...bt....ba...... .....aa...bt....ba...... ....h.....orb...bo...... ....h.....orb...bo......",
        ".....bht..atb..baa...... .....bht..atb..baa...... ....yhrb..royb..byh..... ....yhrb..soyob..byh....",
        "......bhtbatb.bthb...... ......bhtbatb.bthb...... ....brooh..rrobbyorb.... ....brooh..rrobbyorb....",
        "......bthtatbathb....... ......bthtatbathb....... .....brothrooryortb..... .....brothrooryortb.....",
        "......bbtthhattbb....... ......bbtthhattbb....... .....btrhrooyhhtbb...... .....btrhrooyhhtbb......",
        "......bbtphaphtbb....... ......bbtphaphtbb....... ......bboyrrohyrbb...... ......bboyrrohyrbb......",
        ".......bbtbppbtbb....... .......bbtbppbtbb....... .......bbrobyobb........ .......bbrobyobb........"
    )
    private fun ink(c:Char)=when(c) {
        'k' -> 0xff0b081d.toInt()
        'b' -> 0xff291934.toInt()
        't' -> 0xff25607a.toInt()
        'h' -> 0xff548857.toInt()
        'a' -> 0xff5cebe3.toInt()
        'p' -> 0xff7249cb.toInt()
        'm' -> 0xffde69e4.toInt()
        'l' -> 0xffffbde7.toInt()
        's' -> 0xffedffff.toInt()
        'r' -> 0xff893937.toInt()
        'o' -> 0xffd46329.toInt()
        'y' -> 0xffffb123.toInt()
        'i' -> 0xffffdf74.toInt()
        'w' -> 0xfffff3ce.toInt()
        else -> 0
    }

    // Only allocate at texture preparation. Anchor the roots and sway
    // the upper leaves. The open orchid raises its wings on the inhale.
    val pixels=IntArray(WIDTH*HEIGHT).also { out ->
        for(type in 0..3) for(beat in 0..1) {
            val sx=left(type%2==1,beat)-X
            val sy=top(type/2+1)-Y
            for(y in 0 until H) for(x in 0 until W) {
                val petal=type==1 && (x<8 || x>15) && y in 4..13
                val up=if(petal)beat else 0
                val sway=if(type!=1 && y<13)beat else 0
                val color=ink(art[y][type*(W+1)+x])
                if(color!=0) out[(sy+y-up)*WIDTH+sx+x+sway]=color
            }
        }
    }
    const val U=1f/PrismaAtlas.SURVEYOR_WIDTH
    const val V=1f/PrismaAtlas.SURVEYOR_HEIGHT
}
