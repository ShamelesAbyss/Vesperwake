// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** Internal candidate observation seam. Stock builds have no observer instance. */
internal interface EidolithOwnerEditObserver {
    data class Edit(val x:Int,val y:Int,val tick:Long,val stockBefore:Int,val stockAfter:Int)
    data class Partial(val sessionOrdinal:Long,val baselineTick:Long,val edit:Edit,val visibleTick:Long)
    fun partial():Partial?
    fun wantsNativeFrame():Boolean
    fun targetForNextDraw():Edit?
    fun acceptNativeFrame(tick:Long,moss:Int,left:Int,top:Int,cols:Int,rows:Int,cells:IntArray,
                          exactNativeTarget:Edit?)
    fun wantsMossEdit():Boolean
    fun acceptMossEdit(x:Int,y:Int,tick:Long,before:Int,after:Int,isAir:Boolean)
    fun revoke()
}
