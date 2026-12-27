// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object KeeperLetterChecks {
    fun verify() {
        val speakers=mutableSetOf<String>()
        val tales=mutableSetOf<String>()
        for(guild in 0..2) {
            val q=KilnChecks.frame().apply { this[2]=guild;this[27]=1 }
            val code=IntArray(28).apply { this[0]=0x42494c4c;this[1]=q[1];this[2]=guild }
            val plain=checkNotNull(WayfireKiln.read(q))
            check(plain.letter==null)
            check(WayfireKiln.read(q,code)?.letter?.bearing=="All nine trails")
            for(site in 1..9) for(range in 0..3) for(side in -1..1) {
                code[3]=site;code[4]=side;code[5]=range
                val view=checkNotNull(WayfireKiln.read(q,code))
                check(view.offers.map { it.verb to it.price }==plain.offers.map { it.verb to it.price })
                if((side==0)!=(range==0)) { check(view.letter==null);continue }
                val letter=checkNotNull(view.letter)
                check(letter.bearing.contains(when(side){-1->"west";1->"east";else->"gate"}))
                speakers.add(letter.speaker)
                tales.add(letter.tale)
            }
            code[6]=1
            check(WayfireKiln.read(q,code)?.letter?.guidance?.contains("east exit is blocked")==true)
            for(i in code.indices) {
                val dirty=code.copyOf().also { it[i]=Int.MIN_VALUE }
                check(WayfireKiln.read(q,dirty)?.letter==null)
            }
            check(WayfireKiln.read(q.copyOf().apply { this[27]=0 },code)?.letter==null)
            check(WayfireKiln.read(q,code.copyOf(27))?.letter==null)
        }
        check(speakers.size==3 && tales.size==9)
    }
}
