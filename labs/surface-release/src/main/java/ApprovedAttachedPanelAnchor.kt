// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

/** Positions the attached subwindow in the Activity window frame, not display coordinates. */
internal object ApprovedAttachedPanelAnchor {
    data class Offset(val x:Int,val y:Int)
    fun fromRootFrame(decorX:Int,decorY:Int,decorW:Int,decorH:Int,sceneX:Int,sceneY:Int,
                      sceneW:Int,sceneH:Int):Offset? {
        if(decorX!=0 || decorY!=0 || decorW<=0 || decorH<=0 ||
            sceneX<0 || sceneY<0 || sceneW<=0 || sceneH<=0) return null
        if(sceneX.toLong()+sceneW>decorW || sceneY.toLong()+sceneH>decorH) return null
        return Offset(sceneX,sceneY)
    }
}
