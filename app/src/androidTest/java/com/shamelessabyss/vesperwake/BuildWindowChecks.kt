// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

internal object BuildWindowChecks {
    fun verify(){
        fun site(page:Int):IntArray=IntArray(28).apply{
            this[0]=BuildWindow.TAG;this[1]=918
            if(page==112){
                this[3]=278;this[5]=2;this[9]=1;this[10]=-14;this[11]=-25
            }else{
                this[2]=page-192
                this[3]=256 or 512 or 2
                this[4]=3
                this[5]=2 shl 13
                this[6]=5 shl 13
            }
        }
        check(BuildWindow.read{if(it==198)null else site(it)}==null)
        check(BuildWindow.read{site(it).apply{if(it==212)this[1]++}}==null)
        val a=checkNotNull(BuildWindow.read(::site))
        check(a.index(-14,-25)==0 && a.index(-15,-25)==-1 && a.index(10,-5)==524)
        check(a.capture(-14,-25)==258 && a.capture(-13,-25)==0)
        check(BuildWindow.outline(0,52,2).size==8 && BuildWindow.outline(52,0,3).size==9)
        check(BuildWindow.outline(26,30,1)==listOf(26,27,28,29,30))
        val marks=a.preview((0..6).map{(2 shl 10) or it})
        check(marks.matched==1 && marks.words.size==2 && marks.short==2 && marks.distant==1 && marks.blocked==1)
        val p=BuildPattern.capture("Light",1,1){_,_->258}!!
        val both=a.plan(p,-9,-25)
        check(both==listOf((6 shl 10)+5,(2 shl 10)+5))
        check(a.preview(both+both).words.size==2 && a.plan(p,-15,-25).isEmpty())
        check(a.preview(a.plan(p,-14,-25)).matched==2)
    }
}
