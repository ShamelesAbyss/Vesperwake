// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Fixed sample facts exercise the illustration independently of native world creation. */
internal object ForgeVistaChecks {
    private fun sample(open:Int,sky:Int=-1):ForgePreview {
        val ocean=ForgeColumn(180,140,5,0,-1,0,4095,1200)
        val pine=ForgeColumn(100,100,12,5,sky,open,2048,1800)
        val dry=ForgeColumn(125,125,9,0,-1,0,0,4095)
        val snow=ForgeColumn(85,85,10,1,-1,0,1830,0)
        return ForgePreview(19L,1024,512,140,
            List(40){ocean}+List(40){pine}+List(40){dry}+List(40){snow})
    }
    fun verify() {
        val closed=sample(0)
        val open=sample(0xffff)
        val base=ForgeSurvey.from("Continental",closed)
        val changed=ForgeSurvey.from("Deep",sample(0xffff,36))
        check(base.seed==19L && base.values==listOf(4,40,240,0,0,95))
        check(changed.values==listOf(4,40,240,640,40,95))
        check(base.values[3]==0 && base.title=="Continental")
        pinRoundTrip(base)
        val habitats=ForgePreview(142L,4096,1024,320,
            List(160){ ForgeColumn(305,305,it/8,0,-1,0,0,0) })
        val atlas=ForgeVistaArt(habitats,VistaLayer.BIOMES,480,176)
        check(habitats.columns.indices.map(atlas::region).distinct().size==20)
        for(layer in VistaLayer.values()) {
            val img=ForgeVistaArt(closed,layer,320,136)
            val pixels=img.draw()
            check(pixels.size==320*136 && pixels.all { it ushr 24==255 })
            check(img.surface(159)<img.surface(70) && img.surface(70)<img.surface(90))
            check(img.water(0)<img.surface(0) && img.water(80)==img.surface(80))
            check(img.region(60)=="Cloudpine" && img.region(120)=="Rimepeak")
            check(pixels.contentEquals(ForgeVistaArt(closed,layer,320,136).draw()))
            val other=ForgeVistaArt(open,layer,320,136).draw()
            // Hidden cave structure must not leak into any other layer.
            check(pixels.contentEquals(other)==(layer!=VistaLayer.DEPTHS))
            for(y in 0 until 136)for(x in 0 until 320) {
                if(x !in 80 until 160 || y<img.surface(50))
                    check(other[y*320+x]==pixels[y*320+x])
            }
            val floating=ForgeVistaArt(sample(0,36),layer,320,136).draw()
            check(!floating.contentEquals(pixels))
            val flat=ForgePreview(Long.MIN_VALUE,131072,4096,170,
                List(160){ ForgeColumn(170,170,7,0,-1,0,0,0) })
            val edge=ForgeVistaArt(flat,layer,480,96)
            check(edge.draw().size==480*96 && edge.x(159)<480 && edge.surface(0)==edge.surface(159))
        }
    }

    private fun pinRoundTrip(sample:ForgeSurvey) {
        val hero=HeroIdentity.newHero().copy(name="Wren")
        val draft=ForgeChoice(19L,hero)
        val custom=IntArray(ForgeSpec.COUNT){ it%7-3 }
        for(id in 0..3)for(settings in ForgeSpec.presets.map { it.values }+listOf(custom)) {
            draft.affliction=id
            settings.copyInto(draft.values)
            draft.size=0
            draft.difficulty=2
            val code=checkNotNull(draft.share(""))
            for(layer in VistaLayer.values())for(index in listOf(-1,0,97,159)) {
                val point=VistaPoint(layer,index)
                val raw=checkNotNull(ForgePin.capture(code,point,sample)).encode()
                val pin=checkNotNull(ForgePin.decode(raw))
                check(pin.point==point && pin.code==code && pin.values==sample.values)
                check(pin.encode()==raw && hero.name !in raw && hero.id.toString() !in raw)
                check(ForgeChoice.afflictions[id] in pin.label)
                draft.affliction=(id+1)%4
                draft.values.fill(1)
                draft.difficulty=0
                draft.size=4
                draft.oath=true
                check(draft.recall(pin.code)=="19" && draft.share("")==code)
                check(!draft.oath && draft.hero==hero && draft.affliction==id && draft.values.contentEquals(settings))
            }
        }
        draft.affliction=0
        val code=checkNotNull(draft.share(""))
        val point=VistaPoint(VistaLayer.DEPTHS,0)
        check(ForgePin.capture(checkNotNull(draft.share("20")),point,sample)==null)
        check(ForgePin.capture(code,point.copy(index=160),sample)==null)
        val raw=checkNotNull(ForgePin.capture(code,point,sample)).encode()
        for(bad in listOf(null,"",code,raw.repeat(4),"$raw|",raw.dropLast(4),
                raw.replace("VWF1","VWF2"),raw.replace("DEPTHS","OTHER"),
                raw.replace("|0|","|-2|"),raw.replace("|0|","|160|"),
                raw.replace(",240,",",801,"),raw.replace(",240,",",bad,"))) {
            check(ForgePin.decode(bad)==null)
        }
    }
}
