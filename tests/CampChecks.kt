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
    val grove=RootsPanel(1,words,IntArray(0),IntArray(0))
    words[3]=131
    words[9]=1
    words[17]=2
    check(grove.label(6)=="Prune +2 moss" && grove.status.contains("shoot"))
    words[17]=1
    check(grove.status.contains("Stand clear"))
    val market=RootsPanel(3,words,IntArray(0),IntArray(0))
    words[8]=4
    words[11]=100
    words[3]=166
    check(market.label(6).endsWith("= 500"))
    words[3]=165
    check(market.label(6).endsWith("= 90"))
    words[3]=173
    check(market.label(6)=="Cook +125C = 225" && market.status.contains("fish"))
    for(verb in 169..172) {
        words[3]=verb
        check(market.label(6).isNotBlank())
    }
    val batch=LumenQuadBatch(22)
    for(dx in listOf(-2,-1,1,2))for(dy in -1..1)for(biting in listOf(0,1024)){
        words[27]=256 or 512 or biting or ((dx+2) shl 12) or ((dy+1) shl 15)
        batch.clear()
        market.drawCast(batch,320f,250f,-340.2,-2.5,16f,-340.5,-2.72,120)
        check(batch.count==21 && batch.dropped==0)
        val floatX=(batch.floats[16*16]+batch.floats[16*16+2])/2
        check(kotlin.math.abs(floatX-(320f+(dx-.3f)*16f))<.01f)
    }
    words[19]=0
    words[20]=0
    words[3]=172
    val booth=LumenQuadBatch(384,320)
    for(flags in listOf(0,1,128,129)) {
        words[27]=flags
        val poses=mutableSetOf<Int>()
        repeat(180) {
            booth.clear()
            market.hands(booth,160f,120f,.5,0.0,16f,0.0,-.72,it.toLong())
            check(booth.dropped==0 && booth.count in 47..55)
            poses+=booth.floats.copyOf(16*booth.count).contentHashCode()
        }
        check(poses.size>=if(flags and 1!=0)6 else 3)
    }
    val short=LumenQuadBatch(360,320)
    check(!short.canFitScene(-1) && short.canFitScene(40) && !short.canFitScene(41))
    market.hands(short,160f,120f,.5,0.0,16f,0.0,-.72,0)
    check(short.count==11 && short.dropped==0)
    short.clear()
    words[27]=8
    market.hands(short,160f,120f,.5,0.0,16f,0.0,-.72,0)
    check(short.count==0)
    words[27]=1
    market.hands(short,160f,120f,-100.0,0.0,16f,0.0,-.72,0)
    check(short.count==0)
    val tight=LumenQuadBatch(352,320)
    words[27]=1 or 512 or (3 shl 12) or (1 shl 15)
    market.hands(tight,160f,120f,.5,0.0,16f,0.0,-.72,15)
    market.drawCast(tight,160f,120f,.5,0.0,16f,0.0,-.72,15)
    check(tight.count==32 && tight.dropped==0)
    val reserved=LumenQuadBatch(2,1)
    reserved.rect(0f,0f,1f,1f,-1,LumenQuadBatch.FLAG_CRITICAL)
    check(reserved.canFitScene(1) && !reserved.canFitScene(2))
    println("Camp navigation, market quotes, 720 keeper poses and HUD pressure passed")
}
