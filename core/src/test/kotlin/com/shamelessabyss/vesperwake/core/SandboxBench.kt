package com.shamelessabyss.vesperwake.core

private const val WIDTH=48
private const val HEIGHT=28
private const val VISITS=256
private const val SAMPLES=21
private val starts=IntArray(VISITS){i->(i*7919%32749)-16374}
private fun visit(world:Sandbox, repeatView:Boolean):Long {
    var digest=0L
    for(v in 0 until VISITS) {
        val left=if(repeatView) -16 else starts[v]
        val top=if(repeatView) -4 else -4+v%17
        for(y in top until top+HEIGHT) for(x in left until left+WIDTH)
            digest=digest*31+world.tile(x,y).ordinal
    }
    return digest
}
private fun lightView(world:Sandbox):Long {
    var digest=0L
    repeat(32) { i ->
        val x=i-32
        val light=CaveLight.sample(world,x,1,WIDTH,HEIGHT)
        for(y in 1 until 1+HEIGHT) for(col in x until x+WIDTH) digest=digest*31+light.at(col,y)
    }
    return digest
}
private fun measure(label:String, subject:()->Long) {
    val expected=subject()
    repeat(8){check(subject()==expected)}
    val times=LongArray(SAMPLES)
    for(i in times.indices) {
        val start=System.nanoTime()
        val digest=subject()
        times[i]=System.nanoTime()-start
        check(digest==expected)
    }
    times.sort()
    println("$label p50_ns=${times[10]} p95_ns=${times[19]} checksum=$expected")
}
fun main() {
    val w=Sandbox(0x564553504552)
    val edited=Sandbox(w.seed)
    var count=0
    for(x in -4..4) for(y in 1..13) if(edited.mine(x,y)) count++
    check(count>0 && visit(w,true)!=visit(edited,true))
    println("java=${System.getProperty("java.version")} arch=${System.getProperty("os.arch")} edits=$count view=${WIDTH}x$HEIGHT visits=$VISITS warmup=8 samples=$SAMPLES")
    measure("distinct-viewport") {visit(w,false)}
    measure("repeated-viewport") {visit(w,true)}
    measure("edited-viewport") {visit(edited,true)}
    measure("light-field-32x") {lightView(edited)}
}
