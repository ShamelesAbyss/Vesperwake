package com.shamelessabyss.vesperwake.core

import java.security.MessageDigest

private const val STEPS=65_536
private const val CHAPTER=8_192
private fun indexed(seed:Long,t:Int):Long {
    var v=seed xor (t.toLong()*-7046029254386353131L)
    v=(v xor (v ushr 30))*-4658895280553007687L
    v=(v xor (v ushr 27))*-7723592293110705685L
    return v xor (v ushr 31)
}
private fun play(w:Sandbox,t:Int):Int {
    val block=t/192; val local=t%192; val style=indexed(w.seed,block)
    val axis=if(local<128) 0.0 else if((style and 1L)==0L) .6 else -.6
    val jump=local==144 && ((style ushr 2) and 1L)!=0L
    w.tick(Input(jump=jump,moveAxis=axis))
    if(local<96) {
        val aim=if(block==0 || block%3==0) 0.0 else if((style and 1L)==0L) .65 else -.65
        val target=ToolRay.trace(w.x,w.y,aim,1.0,1.0,w::tile).mine
        if(target==null) {w.cancelMining();return 0}
        return if(w.workMine(target.x,target.y)==MineResult.MINED) 1 else 0
    }
    w.cancelMining()
    if(local==110 && w.count(Tile.EARTH)>0) {
        val target=ToolRay.trace(w.x,w.y,if((style and 1L)==0L) 1.0 else -1.0,-.3,.5,w::tile).build
        if(target!=null && w.place(target.x,target.y,Tile.EARTH))return 2
    }
    if(local==111 && w.craft(Recipe.PRESS_STONE)) return 3
    if(local==112 && !w.ownsMossboundPick && w.craftMossboundPick())return 4
    return 0
}
private fun digestHex(bytes:ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it.toInt() and 255)}

fun checkLongReplay() {
    for(seed in listOf(8L,9L,237019L)) {
        val a=Sandbox.begin(seed); var b=Sandbox.begin(seed)
        var mined=0; var placed=0; var crafted=0; var picks=0; var largest=0; var digest=1L
        for(t in 0 until STEPS) {
            val left=play(a,t); val right=play(b,t)
            check(left==right && a.x==b.x && a.y==b.y && a.clockTicks==b.clockTicks)
            when(left) {1->mined++;2->placed++;3->crafted++;4->picks++}
            digest=digest*31+left
            digest=digest*31+a.x.toBits(); digest=digest*31+a.y.toBits()
            if((t+1)%CHAPTER==0) {
                // Input queue and partial work are session-only. No checkpoint falls on the jump edge.
                check(t%192!=144)
                a.cancelMining(); b.cancelMining()
                val x=a.encode(); val y=b.encode()
                check(x.contentEquals(y) && x.size in 74..Sandbox.MAX_SAVE_LENGTH && (x.size-74)%9==0)
                largest=maxOf(largest,x.size)
                b=Sandbox.decode(y)
                check(y.contentEquals(b.encode()))
                for(tile in Tile.entries) check(b.count(tile)==a.count(tile) && b.count(tile) in 0..Sandbox.MAX_EDITS)
            }
        }
        check(mined>0 && largest>74 && a.clockTicks==STEPS.toLong())
        val end=a.encode()
        println("seed=$seed fixedTicks=$STEPS checkpoints=${STEPS/CHAPTER} mined=$mined placed=$placed crafted=$crafted picks=$picks maxSaveBytes=$largest maxTerrainDeltas=${(largest-74)/9} finalSaveSha256=${digestHex(end)} gameplayChecksum=$digest")
    }
}
