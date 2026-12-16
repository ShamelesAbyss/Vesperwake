package com.shamelessabyss.vesperwake.core

/** A direct fault sample, never a general ore scanner. [x,y] is the buried live tile. */
data class SeamProspect(val x:Int,val y:Int)

/**
 * Sample one struck stone face with the crafted pick. Direction points from open space into
 * the face, so a signal exposes at most the very next tile; no mutation or item grant.
 */
fun Sandbox.prospectSeam(tx:Int,ty:Int,dx:Int,dy:Int):SeamProspect? {
    if(!ownsMossboundPick || tx !in -999998..999998 || ty !in 20..126) return null
    if(dx !in -1..1 || dy !in -1..1 || (dx==0)==(dy==0)) return null
    if(ty-groundDatum(tx)<16 || tile(tx,ty)!=Tile.STONE || tile(tx-dx,ty-dy)!=Tile.AIR) return null
    val frontX=tx-dx+.5; val frontY=ty-dy+.5
    // The probe must be made from the open cell at the face, not from across a wall.
    if(kotlin.math.abs(x-frontX)>.47 || kotlin.math.abs(y-frontY)>.74) return null
    val nx=tx+dx; val ny=ty+dy
    if(tile(nx,ny)!=Tile.LUMEN || isPlacedLumen(nx,ny)) return null
    return SeamProspect(nx,ny)
}
