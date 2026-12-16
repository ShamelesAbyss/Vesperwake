package com.shamelessabyss.vesperwake.core

import java.util.zip.CRC32

fun checkCartographersSeal() {
    var plans=0
    var cells=0
    for(size in LivingWorldDescriptor.Size.entries) for(seed in listOf(Long.MIN_VALUE,-117L,0L,Long.MAX_VALUE))
        for(mode in RegionAnomalies.Mode.entries) for(gallery in listOf(null,RegionCaves.VERSION)) {
            val plan=LivingWorldPlan(LivingWorldDescriptor(size,seed),gallery,mode)
            val code=CartographersSeal.encode(plan)
            val decoded=checkNotNull(CartographersSeal.decode(code))
            check(decoded.descriptor==plan.descriptor && decoded.version==plan.version &&
                decoded.galleryVersion==gallery && decoded.anomalyMode==mode && decoded.anomalyVersion==plan.anomalyVersion)
            check(CartographersSeal.encode(decoded)==code && code.length<=CartographersSeal.MAX_LENGTH)
            val dim=RegionBlueprint.CHUNK_COLUMNS
            for((cx,cy) in listOf(0 to 0,size.left to size.top,size.right to size.bottom)) {
                val a=plan.chunk(cx,cy); val b=decoded.chunk(cx,cy)
                for((lx,ly) in listOf(0 to 0,dim/2 to dim/2,dim-1 to dim-1)) {
                    val at=decoded.tile(cx*dim+lx,cy*dim+ly)
                    check(a[lx,ly]==b[lx,ly] && at==plan.tile(cx*dim+lx,cy*dim+ly) && at==a[lx,ly])
                    cells++
                }
            }
            check(runCatching { decoded.tile((size.right+1)*dim,0) }.exceptionOrNull() is IllegalArgumentException)
            check(runCatching { decoded.chunk(size.left-1,0) }.exceptionOrNull() is IllegalArgumentException)
            plans++
        }
    val sample=CartographersSeal.encode(LivingWorldPlan(LivingWorldDescriptor(LivingWorldDescriptor.Size.TINY,-8)))
    val fields=sample.split('|')
    check(fields[2]=="-8" && fields[5]=="none")
    fun reSign(tokens:List<String>):String {
        val body=tokens.joinToString("|")
        return "$body|${CRC32().apply{update(body.encodeToByteArray())}.value.toString(16).padStart(8,'0')}"
    }
    for((i,mutations) in mapOf(0 to listOf("vw2","VW1"), 1 to listOf("Tiny","unknown",""),
        2 to listOf("+8","-0","08","--8","9223372036854775808","-9223372036854775809","1e3","８"),
        3 to listOf("2","01"),4 to listOf("2","-1"),5 to listOf("2","0","null"),
        6 to listOf("NONE","glass","unknown"),7 to listOf("2","01"),8 to listOf("2","01"))) {
        for(value in mutations) {
            val changed=fields.dropLast(1).toMutableList()
            changed[i]=value
            check(CartographersSeal.decode(reSign(changed))==null)
        }
    }
    for(bad in listOf("", "x".repeat(97), " "+sample, sample+"\n", sample+"|",
        sample.replace("-8","-9"),sample.dropLast(1), sample.dropLast(1)+(if(sample.last()=='0') '1' else '0'),
        reSign(fields.dropLast(1).dropLast(1)),reSign(fields.dropLast(1)+"extra"))) {
        check(CartographersSeal.decode(bad)==null)
    }
    check(plans==144 && cells==1296)
    println("CARTOGRAPHERS_SEAL_PASS: $plans exact bounded plans, $cells live cell/chunk matches, malformed and stale versions denied")
}
fun main()=checkCartographersSeal()
