// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.core

/** UI worker owns ticket state; only the immutable observed receipt crosses to WorldLane. */
class EidolithQaEditWitness {
    enum class Mode { MINE, PLACE }
    data class Target(val mode:Mode,val x:Int,val y:Int,val sourceTile:Int,val buildMaterial:Tile?=null)
    data class Scope(val surface:Long,val world:Long,val viewport:Long,val art:Long)
    private data class Frame(val scope:Scope,val serial:Long,val target:Target?)
    private var scope:Scope?=null
    private var highest=0L
    private var pending:Frame?=null
    @Volatile private var received:Frame?=null

    fun bind(next:Scope?) {
        received=null;pending=null;highest=0L;scope=next
    }
    fun offered(scope:Scope,serial:Long,target:Target?) {
        if(scope!=this.scope || serial<=highest || pending!=null)return
        if(received?.target!=target)received=null
        pending=Frame(scope,serial,target)
        highest=serial
    }
    fun acknowledge(scope:Scope,serial:Long):Boolean {
        val p=pending?.takeIf { it.scope==scope && it.serial==serial } ?: return false
        pending=null;received=p
        return true
    }
    fun discardUnobserved(scope:Scope,serial:Long):Boolean {
        if(pending?.let { it.scope==scope && it.serial==serial }!=true)return false
        pending=null // Never restore a revoked target or promote an unobserved target.
        return true
    }
    fun permits(viewport:Long,target:Target):Boolean =
        received?.let { it.scope.viewport==viewport && it.target==target }==true
}
