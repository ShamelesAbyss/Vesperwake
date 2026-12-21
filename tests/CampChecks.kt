// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

fun main(){
    val words=IntArray(28)
    words[7]=80
    for(count in listOf(4,6)){
        val river=IntArray(28)
        if(count==6)river[9]=1
        val dig=RootsPanel(2,words,IntArray(0),IntArray(0),river)
        check(dig.tabCount==count)
        check(dig.label(12)=="Camp" && dig.enabled(16))
        check(dig.extraSide(2.5f/count,2)==16)
        val camp=RootsPanel(6,words,IntArray(0),IntArray(0),river)
        check(camp.extraSide(2.5f/count,2)==12 && camp.label(12)=="Dig")
        val batch=LumenQuadBatch(512)
        for(v in 215..224){
            words[3]=v
            check(camp.label(6).isNotBlank())
            batch.clear()
            camp.hands(batch,400f,260f,0.0,0.0,20f,0.5,0.28,1L)
            check(batch.dropped==0)
        }
    }
    val market=RootsPanel(3,words,IntArray(0),IntArray(0))
    words[8]=4
    words[11]=100
    words[3]=166
    check(market.label(6).endsWith("= 500"))
    words[3]=165
    check(market.label(6).endsWith("= 90"))
    println("Four and six tab navigation, camp commands and market quotes passed")
}
