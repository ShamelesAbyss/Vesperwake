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
    // Preserve the original procedural keepers on the atlas fallback path.
    booth.artReady=false
    for(flags in listOf(0,1,128,129)) {
        words[27]=flags
        val poses=mutableSetOf<Int>()
        repeat(180) {
            booth.clear()
            market.hands(booth,160f,120f,.5,0.0,16f,0.0,-.72,it.toLong())
            check(booth.dropped==0 && booth.count in 46..54)
            check(booth.flags.take(booth.count).none { it==15 })
            poses+=booth.floats.copyOf(16*booth.count).contentHashCode()
        }
        check(poses.size>=if(flags and 1!=0)6 else 3)
    }
    booth.artReady=true
    for(flags in listOf(0,1,128,129))for(hp in listOf(0,80,100))for(verb in listOf(0,164,172)){
        words[27]=flags
        words[7]=hp
        words[3]=0
        words[6]=verb
        val home=flags and 128!=0
        val near=flags and 1!=0 && hp>0
        val open=near && verb==(if(home)172 else 164)
        val pose=if(open)2f else if(near && (!home || hp<100))1f else 0f
        for(tick in listOf(0L,239L,240L,529L))for(player in listOf(-2.0,2.0)){
            booth.clear()
            market.hands(booth,160f,120f,.5,0.0,16f,player,-.72,tick)
            val keeper=(0 until booth.count).single{booth.flags[it]==15}*16
            check(booth.dropped==0 && booth.count==if(open)14 else 12)
            check(booth.floats[keeper+3]==(tick%240).toFloat())
            check(booth.floats[keeper+4]==if(home)1f else 0f)
            check(booth.floats[keeper+5]==if(player<0)-1f else 1f)
            check(booth.floats[keeper+6]==pose && booth.floats[keeper+7]==if(tick==0L)0f else 1f)
        }
    }
    words[7]=80
    words[6]=0
    words[3]=172
    val short=LumenQuadBatch(360,320)
    check(!short.canFitScene(-1) && short.canFitScene(40) && !short.canFitScene(41))
    market.hands(short,160f,120f,.5,0.0,16f,0.0,-.72,0)
    check(short.count==14 && short.dropped==0)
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
    words[3]=164
    words[13]=1
    for(space in 34..37){
        val reduced=LumenQuadBatch(320+space,320)
        market.hands(reduced,160f,120f,.5,0.0,16f,0.0,-.72,15)
        market.drawCast(reduced,160f,120f,.5,0.0,16f,0.0,-.72,15)
        check(reduced.dropped==0 && reduced.count==if(space==36)35 else space)
        check((0 until reduced.count).any{reduced.flags[it]==15}==(space>=35))
    }
    words[13]=0
    val reserved=LumenQuadBatch(2,1)
    reserved.rect(0f,0f,1f,1f,-1,LumenQuadBatch.FLAG_CRITICAL)
    check(reserved.canFitScene(1) && !reserved.canFitScene(2))
    for(count in listOf(4,6)){
        val h=IntArray(28)
        h[7]=100
        h[27]=1
        val river=IntArray(28)
        if(count==6)river[9]=1
        val stall=RootsPanel(3,h,IntArray(0),IntArray(0),river)
        val bay=(3.5f/count)
        check(stall.extraSide(bay,2)==13 && !stall.enabled(18))
        h[27]=129
        check(stall.extraSide(bay,2)==18 && stall.enabled(18) && stall.label(13)=="Loft")
        h[7]=0
        check(!stall.enabled(18) && stall.extraSide(bay,2)==13)
        h[7]=100
        val loft=RootsPanel(8,h,IntArray(0),IntArray(0),river)
        h[13]=1
        h[17]=2
        h[18]=3
        check(loft.extraSide(bay,2)==13 && loft.label(13)=="Market" && loft.enabled(13))
        for((side,name) in listOf("Stow 1W","Take 1W","Stow 2W","Take 3W").withIndex()){
            h[3+side]=132+side
            val hit=loft.extraSide((side+.5f)/4,1)
            check(hit==6+side && loft.enabled(hit) && loft.label(hit)==name)
        }
        val rack=LumenQuadBatch(368,320)
        repeat(64) { mask->
            h[10]=mask
            h[9]=Integer.bitCount(mask)
            rack.clear()
            loft.hands(rack,160f,120f,.5,0.0,16f,.5,-.72,0)
            check(rack.count==24+4*h[9] && rack.dropped==0)
            check(rack.floats[0] in 136f..137f && rack.floats[1] in 76f..77f)
        }
        val tiny=LumenQuadBatch(367,320)
        loft.hands(tiny,160f,120f,.5,0.0,16f,.5,-.72,0)
        check(tiny.count==0 && tiny.dropped==0)
        h[13]=3
        rack.clear()
        loft.hands(rack,160f,120f,.5,0.0,16f,.5,-.72,0)
        check(rack.count==0 && "Repair" in loft.status)
    }
    val ritual=IntArray(28).apply { this[0]=0x574c4431 }
    val strip=WaterRoad(IntArray(28).apply { this[27]=0x54524c31 },1L,ritual)
    val petals=LumenQuadBatch(47)
    for(kind in 1..2)for(habitat in 0..19)for(victory in 0..1)for(offset in listOf(0,1,3,4,5)){
        val ward=offset!=5
        ritual[24]=kind
        ritual[19]=0x42570000 or offset or (habitat shl 3) or (31 shl 8) or (victory shl 13)
        ritual[26]=if(ward) 96+kind else 85
        ritual[11]=if(ward)0 else 6+kind
        check(SeamGarden.present(ritual) && SeamGarden.sheltered(ritual)==ward)
        check(strip.fieldNotice && strip.prompt()!="Unmarked ground")
        check(strip.prompt()==when {
            ward && kind==1 -> "Quiet Choir"
            ward -> "Wax garden"
            kind==1 -> "Nullbloom seam"
            else -> "Gilded seam"
        })
        if(ward){
            check(strip.command(5)==if(kind==1)"Echo -1 stone" else "Wax -1 moss")
            check(strip.status()?.contains(if(victory==1)"45s" else "30s")==true)
            ritual[26]=0
            ritual[19]=ritual[19] or 16384
            check(strip.status()?.contains(if(kind==1)"Keep 2 for Choir" else "Keep 1 for Saint")==true)
        }
        petals.clear()
        SeamGarden.draw(ritual,petals,128f,96f,-188.0,-30.0,16f,-187.8,-30.72,12)
        check(petals.count==(if(ward)47 else 40) && petals.dropped==0)
        val initial=petals.floats.copyOf()
        petals.clear()
        SeamGarden.draw(ritual,petals,128f,96f,-188.0,-30.0,16f,-187.4,-30.72,12)
        check(initial.contentEquals(petals.floats))
    }
    ritual[26]=90
    check(!SeamGarden.present(ritual))
    ritual[26]=0
    ritual[14]=1
    check(!SeamGarden.present(ritual))
    ritual[14]=0
    ritual[19]=0
    check(!SeamGarden.present(ritual))
    ritual[19]=0x42570403
    val low=LumenQuadBatch(366,320)
    SeamGarden.draw(ritual,low,128f,96f,-188.0,-30.0,16f,-187.8,-30.72,12)
    check(low.count==0 && low.dropped==0)
    val sea=IntArray(28).apply{this[7]=100}
    val shore=RootsPanel(3,sea,IntArray(0),IntArray(0))
    val shoal=LumenQuadBatch(36)
    for(kind in 1..2)for(d in listOf(-2,-1,1,2))for(v in -1..1)for(phase in 0..2){
        val early=phase==1
        val late=phase==2
        val f=(kind shl 17) or 256 or 512 or 2048 or ((d+2) shl 12) or ((v+1) shl 15) or
            (if(phase>0)1024 else 0) or (if(late)1 shl 19 else 0)
        sea[27]=f
        sea[3]=if(phase>0)170 else 0
        sea[4]=when {
            kind==1 && early->174
            kind==2 && late->175
            else->0
        }
        check(shore.title.startsWith(if(kind==1)"Auroral Sea" else "Dreadtide"))
        check(shore.detail==shore.status)
        if(sea[4]!=0){
            check(shore.label(7)==if(kind==1)"Net +2 Lumen" else "Haul +1 Cu ore")
            check("1 moss" in shore.detail)
        }
        for(t in 0L..179L step 9L){
            shoal.clear()
            shore.drawCast(shoal,128f,96f,-380.0,7.0,16f,-380.5,7.28,t)
            check(shoal.count==if(kind==1)36 else 33)
            check(shoal.dropped==0)
        }
        val crowded=LumenQuadBatch(355,320)
        shore.drawCast(crowded,128f,96f,-380.0,7.0,16f,-380.5,7.28,12)
        check(crowded.count==21 && crowded.dropped==0)
    }
    sea[4]=0
    sea[27]=256 or 2048 or (2 shl 17) or (1 shl 20)
    check("Reel once" in shore.detail)
    sea[27]=256 or 2048 or (2 shl 17) or (1 shl 21)
    check("No room" in shore.detail)
    sea[27]=256 or 512 or 2048 or (3 shl 12) or (1 shl 15)
    check(!OceanLine.present(sea[27]))
    shoal.clear()
    shore.drawCast(shoal,128f,96f,-380.0,7.0,16f,-380.5,7.28,0)
    check(shoal.count==21 && shoal.dropped==0)
    println("Camp navigation, 128 storage masks, 720 fallback poses, 288 market projections, 400 seam projections, 1440 ocean frames and HUD pressure passed")
}
