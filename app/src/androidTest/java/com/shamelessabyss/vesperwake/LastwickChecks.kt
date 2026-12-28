// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object LastwickChecks {
    fun verify() {
        for(start in longArrayOf(0L,Long.MAX_VALUE-126_000_000L)) {
            val falling=checkNotNull(Lastwick.next(null,true,false,true,false,false,start))
            val rising=checkNotNull(Lastwick.next(falling,true,true,false,true,true,start))
            val fall=mutableSetOf<Int>()
            val rise=mutableSetOf<Int>()
            for(ms in 0..700) {
                val now=start+ms*1_000_000L
                check(Lastwick.next(falling,true,true,true,false,true,now)===falling)
                fall.add(Lastwick.frame(falling,true,true,false,now))
                rise.add(Lastwick.frame(rising,false,true,true,now))
                check(Lastwick.frame(falling,true,false,false,now)==5)
                check(Lastwick.frame(rising,false,false,true,now)==-1)
                check(Lastwick.frame(rising,false,true,false,now)==-1)
                check(Lastwick.frame(null,true,true,true,now)==5)
                // A refused respawn or an accepted New scout never raises a Hero.
                check(Lastwick.next(falling,true,true,false,false,true,now)==null)
                check(Lastwick.next(falling,false,true,false,true,true,now)==null)
                check(Lastwick.next(rising,true,false,false,false,false,now)==null)
                check(Lastwick.next(null,true,null,true,false,true,now)==null)
                check(Lastwick.next(falling,false,true,true,false,true,now)==null)
                if(ms>=335)check(Lastwick.next(rising,true,false,false,false,true,now)==null)
            }
            check(fall.toList()==(0..5).toList())
            check(rise.toList()==(6..11).toList()+listOf(-1))
        }
    }
}
