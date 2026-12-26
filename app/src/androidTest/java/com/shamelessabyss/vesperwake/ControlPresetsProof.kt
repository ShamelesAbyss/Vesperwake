// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.app.Activity
import android.content.ContextWrapper
import android.content.SharedPreferences
import com.shamelessabyss.vesperwake.core.ControlProfile

/** Real preference files under fixture-only names. No live save, targeting,
 * preset or layout file is opened by this test. */
internal fun verifyControlPresets(owner:Activity) {
    val files=mutableSetOf<SharedPreferences>()
    val scope=object:ContextWrapper(owner) {
        override fun getSharedPreferences(name:String?,mode:Int):SharedPreferences {
            check(name=="night_hud" || name?.startsWith("vesper_controls_")==true)
            val file=super.getSharedPreferences("fixture_preset_15_$name",mode)
            if(files.add(file))check(file.edit().clear().commit())
            return file
        }
    }
    try {
        val hud=scope.getSharedPreferences("night_hud",0)
        val original=ControlProfile(sizeDp=55,opacity=81,activationStart=58,activationWidth=32,
            mirrored=true,wideStart=69,wideWidth=39,autoSwing=false,reduceWeatherMotion=true)
        val draft=ControlSnapshot(original,136,118,true)
        ControlStore(scope).write(original)
        val layout="layout3_1_cover_true_false_false"
        check(hud.edit().putInt("current_cover",3).putInt("current_wide",4)
            .putString(layout,"fixture-layout").putInt(layout+"_opacity",67)
            .putInt("aim_cover_1gain",143).putInt("aim_wide_4gain",118).commit())
        val baseline=hud.all
        val cursor=AureliaCursor(scope)
        cursor.pane("cover")
        check(cursor.profile==3)
        val abandoned=ControlPresets(scope,"cover")
        check(abandoned.stage(ControlRole.BUILD,draft,false))
        check(abandoned.recall(ControlRole.BUILD,draft)==draft)
        check(hud.all==baseline && !ControlPresets(scope,"cover").exists(ControlRole.BUILD))
        for(role in ControlRole.entries) {
            val book=ControlPresets(scope,"cover")
            val proposed=checkNotNull(book.recall(role,draft))
            check(proposed.profile==role.starter(original))
            check(proposed.profile.mirrored && proposed.profile.reduceWeatherMotion)
            check(book.stage(role,proposed,false))
            check(!book.stage(role,draft,false))
            book.apply(hud.edit())
            cursor.pane("cover")
            check(cursor.profile==role.slot)
            if(role==ControlRole.FIGHT)check(cursor.sensitivity==143)
            cursor.pane("wide")
            check(cursor.profile==4 && cursor.sensitivity==118)
            cursor.pane("cover")
            val reopened=ControlPresets(scope,"cover")
            check(reopened.saved(role)==proposed && !reopened.stage(role,draft,false))
            check(!ControlPresets(scope,"wide").exists(role))
            val other=draft.copy(profile=original.copy(wideStart=55,wideWidth=26))
            check(reopened.recall(role,other)?.profile==proposed.profile.copy(wideStart=55,wideWidth=26))
            check(reopened.stage(role,draft,true))
            check(ControlPresets(scope,"cover").saved(role)==proposed)
        }
        check(hud.getString(layout,null)=="fixture-layout" && hud.getInt(layout+"_opacity",0)==67)
        check(ControlStore(scope).read()==original)
        val wide=ControlPresets(scope,"wide")
        check(wide.stage(ControlRole.FIGHT,draft,false))
        wide.apply(hud.edit())
        val edited=draft.copy(profile=original.copy(activationStart=47,activationWidth=30))
        check(ControlPresets(scope,"wide").recall(ControlRole.FIGHT,edited)==edited)
        val bad=scope.getSharedPreferences("vesper_controls_cover_1_v1",0)
        check(bad.edit().remove("auto_mine").commit())
        val broken=ControlPresets(scope,"cover")
        check(broken.recall(ControlRole.FIGHT,draft)==null && broken.activated==null)
        check(!broken.stage(ControlRole.FIGHT,draft,false))
        check(bad.edit().putString("auto_mine","wrong type").commit())
        check(broken.saved(ControlRole.FIGHT)==null)
        check(broken.stage(ControlRole.FIGHT,draft,true))
        broken.apply(hud.edit())
        check(ControlPresets(scope,"cover").saved(ControlRole.FIGHT)==draft)
    } finally {
        for(file in files)check(file.edit().clear().commit())
    }
}
