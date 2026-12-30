// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs

/** Ivy’s woodcuts teach the hunter’s feint and mark the occupied vine.
 * Never present a prediction of a hunter's aim or an automatic dodge. */
internal enum class FoxgloveInk(val description:String) {
    VEIL("A grass wolf scents the gold vine. A traveller crouches among its flowers."),
    WAX("A traveller leaps above a bolt. A second figure made of pollen stays behind."),
    PIP_WEST("Pip guards the centre vine. The vine on the left glints."),
    PIP_EAST("Pip guards the centre vine. The vine on the right glints."),
    PIP_BOTH("Pip guards the centre vine. Both neighbouring vines glint.");

    val mouse get()=this==PIP_WEST || this==PIP_EAST || this==PIP_BOTH

    companion object {
        const val W=216
        const val H=64
        private const val NIGHT=0x180f29
        private const val BARK=0x352044
        private const val HAZE=0x653052
        private const val RUST=0xa44b58
        private const val ROSE=0xe87764
        private const val HONEY=0xffb451
        private const val LIGHT=0xffedac
        private const val WHITE=0xfff8df
        private const val LEAF=0x22505b
        private const val SAGE=0x418d82
        private const val SKY=0x93e3be
    }

    fun pixels():IntArray {
        val p=IntArray(W*H)
        fun bar(x:Int,y:Int,w:Int,h:Int,c:Int) {
            for(row in y until y+h)p.fill(c or -0x1000000,W*row+x,W*row+x+w)
        }
        fun dot(x:Int,y:Int,c:Int)=bar(x,y,1,1,c)
        fun line(x:Int,y:Int,dx:Int,dy:Int,c:Int,weight:Int=1) {
            val n=maxOf(abs(dx),abs(dy))
            for(i in 0..n)bar(x+dx*i/n,y+dy*i/n,weight,weight,c)
        }
        fun gleam(x:Int,y:Int) {
            bar(x-2,y,5,1,HONEY)
            bar(x,y-3,1,7,LIGHT)
            dot(x,y,WHITE)
        }
        fun stamp(x:Int,y:Int,rows:String,colors:IntArray) {
            var sx=x
            var sy=y
            for(ch in rows)when(ch) {
                '/' -> {sx=x;sy++}
                '.' -> sx++
                else -> dot(sx++,sy,colors[ch-'a'])
            }
        }
        bar(0,0,W,H,NIGHT)
        bar(3,3,W-6,55,BARK)
        bar(3,12,W-6,41,HAZE)
        bar(3,23,W-6,24,RUST)
        bar(3,32,W-6,10,ROSE)
        for(i in 0..39)dot(6+(i*59)%200,4+(i*i+3*i)%19,if(i%4==0)LIGHT else ROSE)
        // A late moon caught in horizontal clouds.
        for(d in -14..14) {
            val w=when(abs(d)){14->3;13->6;12->8;11->9;10->10;9->11;8,7->12;6,5,4->13;else->14}
            bar(100-w,19+d,2*w+1,1,if(d<1)LIGHT else HONEY)
        }
        bar(74,13,22,1,HAZE)
        bar(79,14,11,1,HAZE)
        bar(103,26,35,2,RUST)
        bar(98,29,19,1,RUST)
        for(i in 0..19) {
            val x=10+i*10
            val top=23+(i*31+i*i)%12
            for(j in -6..6) {
                val tip=top+abs(j)*2
                if(tip<48)bar(x+j,tip,1,48-tip,HAZE)
            }
        }
        for(i in 0..14) {
            val x=11+i*14
            val top=27+i*17%11
            for(j in -7..7) {
                val tip=top+abs(j)
                bar(x+j,tip,1,51-tip,BARK)
            }
        }
        for(mirror in listOf(false,true)) {
            fun at(x:Int)=if(mirror)215-x else x
            for(i in 0..40) {
                val w=if(i<20)18-i/2 else 9-(i-20)/4
                bar(if(mirror)213-w else 3,3+i,w,1,NIGHT)
            }
            for(i in 0..22) {
                val y=5+i*7%16
                val x=at(4+i*5%32)
                bar(x,y,3,3,if(i%2==0)BARK else HAZE)
                bar(x,y,2,1,RUST)
            }
            for(i in 3..40) {
                val y=3+(40-i)*(40-i)/100
                bar(at(i),y,1,4,NIGHT)
                dot(at(i),y+3,RUST)
                if(i%11==0)bar(at(i),y+4,1,i%6+3,NIGHT)
            }
            for(i in 0..4)bar(at(5+i*5),24+i*9%11,1,3,HONEY)
        }
        for(i in 3..212) {
            val y=when(i){in 3..71->44+i/16; in 72..120->49+(i-72)/8; else->51-abs(i-159)/17}
            bar(i,y,1,H-y,NIGHT)
            if(i%9!=0)dot(i,y,if(i%5<3)SAGE else LEAF)
            if(i%7==0)bar(i,y+3,4,1,BARK)
        }
        for(x in 6..198 step 8) {
            val y=if(x<72)44 else 49
            val h=3+x%7
            line(x,y,3,-h,LEAF)
            line(x,y,-2,-h/2,SAGE)
            dot(x+3,y-h,SKY)
        }
        fun frame() {
            // An ink border, clipped corners and two pressed leaves.
            for(x in 2..213) {
                val c=if(x%12==0)HONEY else HAZE
                dot(x,1,c)
                dot(x,61,c)
            }
            for(x in listOf(2,213)) {
                bar(x,2,1,59,HAZE)
                for(y in listOf(3,59))bar(x-1,y-1,3,3,HONEY)
            }
            for(i in 0..9) {
                bar(96+i,54+i/3,2,2,if(i<4)LEAF else SAGE)
                bar(118-i,54+i/3,2,2,if(i<4)LEAF else SAGE)
            }
            gleam(108,58)
        }

        if(mouse) {
            // A green thread caught under the mouse's paws. The open
            // flowers point to the actual cutting, never to the nest.
            val violet=0x7966a2
            val iris=0xb49acb
            val plum=0x4c325f
            val peach=0xffba90
            for(side in listOf(-1,1)) {
                val lit=if(side<0)this!=PIP_EAST else this!=PIP_WEST
                val x=108+side*52
                val y=if(lit)27 else 37
                for(i in 0..48) {
                    val root=108+side*i
                    val height=51-i*i/300
                    bar(root,height,1,3,LEAF)
                    dot(root,height,if(i%4<3)SAGE else SKY)
                    if(i%9==3) {
                        line(root,height,side*6,-4,LEAF,2)
                        line(root,height,side*5,-4,SAGE)
                    }
                }
                line(x-side*4,44,side*4,y-44,NIGHT,3)
                line(x-side*4,44,side*4,y-44,SAGE)
                for(i in 0..3) {
                    val l=if(i%2==0)1 else -1
                    val stem=41-i*3
                    line(x+1,stem,l*(10-i),-5,LEAF,2)
                    line(x+1,stem,l*(10-i),-6,if(lit)SKY else SAGE)
                }
                if(lit) {
                    for(i in -7..7) {
                        val d=abs(i)
                        bar(x+i,y-6+d,1,13-d*2+if(d==7)2 else 0,NIGHT)
                        if(d<5)bar(x+i,y-5+d,1,11-d*2,HONEY)
                    }
                    gleam(x,y)
                    gleam(x+side*12,y-8)
                    bar(x-1,y-12,3,3,WHITE)
                    for(i in 0..5)dot(x+3-i,y-13-i,LIGHT)
                } else {
                    bar(x-2,y-2,6,4,NIGHT)
                    bar(x-1,y-3,4,4,SAGE)
                }
            }
            // Broad curled tail with three bands. Follow the spiral inwards.
            fun curl(color:Int,width:Int) {
                val d=width/2
                val path=intArrayOf(115,43,135,40,145,31,145,23,139,17,131,17,126,22,126,27,129,30,133,30,135,27)
                for(i in 0 until path.size-2 step 2)
                    line(path[i]-d,path[i+1]-d,path[i+2]-path[i],path[i+3]-path[i+1],color,width)
            }
            curl(NIGHT,7)
            curl(violet,5)
            curl(iris,2)
            bar(133,15,4,5,peach)
            bar(143,25,5,3,LIGHT)
            line(135,37,2,3,peach,2)
            fun oval(x:Int,y:Int,w:Int,h:Int,c:Int) {
                for(i in -h..h) {
                    var d=w
                    while(d*d*h*h+i*i*w*w>w*w*h*h)d--
                    bar(x-d,y+i,2*d+1,1,c)
                }
            }
            oval(106,42,17,10,NIGHT)
            oval(106,41,15,9,plum)
            for(x in listOf(91,119)) {
                oval(x,22,10,10,NIGHT)
                oval(x,21,8,8,iris)
                oval(x,22,7,7,violet)
                oval(x,22,5,5,peach)
                oval(x,23,4,4,ROSE)
            }
            oval(105,31,17,12,NIGHT)
            oval(105,30,15,11,violet)
            oval(105,32,14,9,plum)
            for(side in listOf(-1,1)) {
                val x=105+side*7
                oval(x,30,4,5,NIGHT)
                oval(x,30,2,3,HONEY)
                bar(x-1,28,2,2,WHITE)
                line(x+side*4,35,side*12,-2,peach)
                line(x+side*5,36,side*9,3,iris)
                oval(105+side*4,36,5,3,LIGHT)
            }
            bar(103,34,5,2,RUST)
            dot(105,36,NIGHT)
            // Moss parcel tied in a bow, clasped tight to the breast.
            oval(105,46,10,6,NIGHT)
            oval(105,46,8,5,LEAF)
            oval(105,44,7,3,SAGE)
            for(x in 99..111 step 3)bar(x,42+x%2,2,2,SKY)
            bar(104,41,2,10,HONEY)
            line(101,39,4,3,LIGHT)
            line(105,42,4,-3,LIGHT)
            for(x in listOf(96,114)) {
                oval(x,45,3,2,peach)
                bar(x-1,44,2,1,WHITE)
            }
            frame()
            return p
        }
        // Grass wolf, nose in the wind.
        val wolf=intArrayOf(NIGHT,LEAF,SAGE,SKY,LIGHT,HONEY,RUST)
        stamp(16,24,
            "...............................d.....d/"+
            "...............................dc...dc/"+
            "............................c..dcc.ddc/"+
            "..........................c.cc.dbcccbbd/"+
            "..........................ccccccbbbbbbcd/"+
            "..d.....................c.ccccbbbaaaabbc/"+
            "...dcc.........dddddcccccddccbbbaaaffbaacdd/"+
            "...bcdcc....dddbbbbcccccbbbbbbbaaaaaaabbbaa/"+
            "....bccccdddcbbbbbbbbbbbbbbaabbaaaggggaaa/"+
            ".....bbcccccbbbbaaaaaaaabbaabbaaaabaaa/"+
            ".......bbbbaaaaabaaaaaaaabaabbbaaaab/"+
            ".........aabaabbbbaaaaaaaacbbbbbaa/"+
            ".............abbbaaaaaaaaacbbbaa/"+
            "............abbbaa....aaaabccba/"+
            "...........abbbaa......aaabbaa/"+
            "..........aba.aa.......aa.aaba/"+
            ".........aba..aa.......aa..abb/"+
            "........aba....aa......aa...abb/"+
            "........aa......aaa....aaa...aba/"+
            ".......aab.....aaaa....aaaa...aba/"+
            ".......aaa....................aaaa",wolf)
        bar(50,30,3,1,HONEY)
        dot(51,30,WHITE)
        dot(57,31,NIGHT)
        bar(23,44,4,1,SAGE)
        bar(32,45,4,1,LEAF)
        bar(41,44,3,1,SAGE)
        bar(47,45,3,1,SAGE)
        // One long foxglove stem at the foot of the plate.
        for(i in 0..34) {
            val x=191-i*i/36
            val y=48-i
            bar(x,y,2,1,if(i%4==0)HONEY else RUST)
            if(i%5==2) {
                val side=if(i%2==0)-1 else 1
                line(x,y,side*6,-3,LEAF,2)
                line(x+1,y-1,side*5,-3,SKY)
                bar(x+side*5-2,y,5,4,ROSE)
                bar(x+side*5-1,y,3,3,HONEY)
                bar(x+side*5-3,y+3,7,1,LIGHT)
                dot(x+side*5,y+5,LIGHT)
            }
        }
        for(i in 0..28) {
            val x=117+i*5%73
            val y=47-i*7%10
            line(x,50,(i%5)-2,y-50,if(i%3==2)LEAF else BARK)
            dot(x+(i%5)-2,y,if(i%3==0)LIGHT else HONEY)
        }
        for(i in -8..8) {
            val y=39+abs(i)/2
            bar(143+i,y,1,50-y,HAZE)
        }
        val cloak=intArrayOf(NIGHT,LEAF,SAGE,SKY,WHITE,HONEY,RUST)
        val crouch="....aaa/..aadddca/.adcccccca/acbaaaaabaa/abbeefffaba/.abbfffgbaa/..abbbbbca/.adccccbbaaa/abbbcbbabcccaaa/.abbbbaffabbbbbaa/..aaaabgga.aaaaa/.abaa.aaaaa/.aaaa..aaaaa"
        if(this==WAX) {
            // The hero keeps moving. The afterimage stays under the flowers.
            stamp(137,38,crouch,intArrayOf(RUST,ROSE,HONEY,LIGHT,WHITE,LIGHT,HONEY))
            stamp(126,14,
                "....aaaa/..aadddca/.adcccccca/acbaaaaabaa/abbeefffaba/.abbfffgbaa/..abbbbbcaaa/.adccccbbcccaa/abbbcbbabbbccca..d/affabcaaabbabbbbb/aggabbaaaab..aaa/..aaaaabbbaa/.aba..abbba/.aaa...aaa/..aa...aba/........aa/........aaa",cloak)
            for(i in 0..20)dot(132+i*7%20,31+i*3%10,if(i%3==0)WHITE else HONEY)
            for(i in 0..28)bar(83+i,37+i/5,1,2,if(i%6==0)HONEY else ROSE)
            bar(102,41,10,1,LIGHT)
            line(107,38,6,4,LIGHT)
            line(107,45,6,-3,LIGHT)
            bar(111,42,4,1,WHITE)
        } else {
            stamp(137,38,crouch,cloak)
            bar(140,49,2,1,SKY)
            bar(144,50,3,1,SAGE)
        }
        for(i in 0..29) {
            val x=64+i*13%101
            val y=if(i%2==0)32 else 37
            dot(x,y+(x/7)%5,if(i%2==0)LIGHT else HONEY)
        }
        gleam(159,32)
        gleam(74,22)
        frame()
        return p
    }
}
