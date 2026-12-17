package com.shamelessabyss.vesperwake.core

fun main() {
    val sizes=LivingWorldDescriptor.Size.entries
    check(sizes.map{it.key}==listOf("tiny","small","medium","large","huge","titanic"))
    check(sizes.map{it.chunkCount}==listOf(96L,256L,640L,1664L,4352L,10240L))
    for((i,s) in sizes.withIndex()) {
        check(s.containsCell(s.left*32,s.top*32))
        check(s.containsCell((s.right+1)*32-1,(s.bottom+1)*32-1))
        check(!s.containsCell(s.left*32-1,0) && !s.containsCell((s.right+1)*32,0))
        check(!s.containsCell(0,s.top*32-1) && !s.containsCell(0,(s.bottom+1)*32))
        check(!s.containsCell(Int.MIN_VALUE,Int.MAX_VALUE))
        if(i>0) check(s.columns>sizes[i-1].columns && s.rows>sizes[i-1].rows)
    }
    check(sizes.last().cellCount==10_485_760L)
    check(runCatching{LivingWorldDescriptor(sizes.first(),0L,2)}.exceptionOrNull() is IllegalArgumentException)
    check(runCatching{LivingWorldDescriptor(sizes.first(),0L,blueprintVersion=2)}.exceptionOrNull() is IllegalArgumentException)
    fun num(s:String)=LivingSeed.parse(s,LivingSeed.Kind.NUMBER)
    fun text(s:String)=LivingSeed.parse(s,LivingSeed.Kind.TEXT)
    check(num("-9223372036854775808")==LivingSeed.Parsed.Value(Long.MIN_VALUE))
    check(num("+9223372036854775807")==LivingSeed.Parsed.Value(Long.MAX_VALUE))
    check(num("9223372036854775808")==LivingSeed.Parsed.Invalid(LivingSeed.Error.OUT_OF_RANGE))
    check(num("-9223372036854775809")==LivingSeed.Parsed.Invalid(LivingSeed.Error.OUT_OF_RANGE))
    check(num("001")==LivingSeed.Parsed.Value(1) && text("001")==LivingSeed.Parsed.Value(8060875133233332031L))
    check(num(" 42")==LivingSeed.Parsed.Invalid(LivingSeed.Error.MALFORMED_NUMBER))
    check(num("+")==LivingSeed.Parsed.Invalid(LivingSeed.Error.MALFORMED_NUMBER))
    check(num("１２")==LivingSeed.Parsed.Invalid(LivingSeed.Error.MALFORMED_NUMBER))
    check(text("Vesperwake")==LivingSeed.Parsed.Value(-8902150924695426278L))
    check(text("vesperwake")==LivingSeed.Parsed.Value(2201008308732154607L))
    check(text("é")==LivingSeed.Parsed.Value(-9014114848515340572L))
    check(text("e\u0301")==LivingSeed.Parsed.Value(3470128573778230509L))
    check(text("🌙")==LivingSeed.Parsed.Value(8592077694102830209L))
    check(text("\uD800")==LivingSeed.Parsed.Invalid(LivingSeed.Error.INVALID_UNICODE))
    check(text("é".repeat(128)) is LivingSeed.Parsed.Value)
    check(text("é".repeat(129))==LivingSeed.Parsed.Invalid(LivingSeed.Error.TOO_LONG))
    check(text("")==LivingSeed.Parsed.Invalid(LivingSeed.Error.EMPTY))

    val b=RegionBlueprint(42L)
    val glass=RegionAnomalies(b,RegionAnomalies.Mode.GLASSBLIGHT)
    val hush=RegionAnomalies(b,RegionAnomalies.Mode.HUSHWELL)
    val gx=-87; val hx=267
    val gy=b.column(gx).surfaceY+4; val hy=b.column(hx).surfaceY+29
    val baseline=b.depthChunk(Math.floorDiv(hx,32),Math.floorDiv(hy,32))
    check(glass.signal(gx,gy)==RegionAnomalies.Signal(100,0))
    check(hush.signal(hx,hy)==RegionAnomalies.Signal(0,100))
    check(hush.signal(gx,gy)==RegionAnomalies.NORMAL && glass.signal(hx,hy)==RegionAnomalies.NORMAL)
    check(glass.signal(227,b.column(227).surfaceY+4)==RegionAnomalies.NORMAL)
    check(baseline==b.depthChunk(Math.floorDiv(hx,32),Math.floorDiv(hy,32)))
    val ids=listOf(-3 to 0,-3 to 1,-2 to 0,0 to 0,8 to 0,8 to 1,8 to 2,
        RegionBlueprint.MIN_CHUNK to RegionBlueprint.MIN_DEPTH_CHUNK,
        RegionBlueprint.MAX_CHUNK to RegionBlueprint.MAX_DEPTH_CHUNK)
    var cells=0
    for(mode in RegionAnomalies.Mode.entries) for(seed in listOf(42L,Long.MIN_VALUE,Long.MAX_VALUE)) {
        val first=RegionAnomalies(RegionBlueprint(seed),mode)
        val by=ids.associateWith{(x,y)->first.chunk(x,y)}
        val fresh=RegionAnomalies(RegionBlueprint(seed),mode)
        for((cx,cy) in ids.asReversed()) {
            val sample=fresh.chunk(cx,cy)
            check(sample.size==1024 && sample==by[cx to cy])
            for(i in sample.indices) {
                val s=sample[i]; val x=cx*32+i%32; val y=cy*32+i/32
                check(s==fresh.signal(x,y))
                check(s.crustPotential in 0..100 && s.dampingPotential in 0..100)
                when(mode) {
                    RegionAnomalies.Mode.NONE -> check(s==RegionAnomalies.NORMAL)
                    RegionAnomalies.Mode.GLASSBLIGHT -> check(s.dampingPotential==0)
                    RegionAnomalies.Mode.HUSHWELL -> check(s.crustPotential==0)
                }
            }
            cells+=sample.size
        }
    }
    val other=RegionBlueprint(43)
    val unrelated=RegionAnomalies(other,RegionAnomalies.Mode.GLASSBLIGHT)
    check((-100..100).any{x->glass.signal(x,b.column(x).surfaceY+4)!=unrelated.signal(x,other.column(x).surfaceY+4)})
    check(runCatching{glass.chunk(Int.MAX_VALUE,0)}.exceptionOrNull() is IllegalArgumentException)
    check(runCatching{RegionAnomalies(b,RegionAnomalies.Mode.NONE,2)}.exceptionOrNull() is IllegalArgumentException)
    println("LIVING_DESCRIPTOR_PASS: six footprints, signed limits, strict text seeds, $cells mode/seed/chunk cells")
}
