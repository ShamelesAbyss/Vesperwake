// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.Context
import android.content.Intent
import android.os.Looper
import android.os.SystemClock

/** Internal launch bridge; does not provide or expose a UI/intent-filter. */
internal object EidolithOwnerFieldRoute {
    private val gate=EidolithOwnerFieldStorage(SystemClock::elapsedRealtime)

    fun prepareOnWorldLane(context:Context,ownerConfirmed:Boolean):EidolithOwnerFieldStorage.Prepared? {
        check(Looper.myLooper()!==Looper.getMainLooper())
        return gate.prepare(context.filesDir.toPath(),BuildConfig.DEBUG,
            BuildConfig.EIDOLITH_FIELD_TERRAIN,context.packageName,ownerConfirmed)
    }

    fun launchIntent(owner:AwakeningActivity,prepared:EidolithOwnerFieldStorage.Prepared):Intent? {
        check(Looper.myLooper()===Looper.getMainLooper())
        if(owner.isFinishing || owner.isDestroyed) return null
        val token=gate.issue(prepared,owner.filesDir.toPath(),BuildConfig.DEBUG,
            BuildConfig.EIDOLITH_FIELD_TERRAIN,owner.packageName) ?: return null
        // Never deliver the token via singleTop into an already running, ordinary Field.
        return Intent(owner,MainActivity::class.java).apply {
            action=EidolithOwnerFieldStorage.ACTION
            addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            putExtra(EidolithOwnerFieldStorage.TOKEN,token)
        }
    }

    /** Null means fail closed. No world or ordinary slot preference may be touched. */
    fun resolve(context:Context,intent:Intent):FieldSaveNamespace? {
        check(Looper.myLooper()===Looper.getMainLooper())
        val key=EidolithOwnerFieldStorage.TOKEN
        val marked=try { intent.action==EidolithOwnerFieldStorage.ACTION || intent.hasExtra(key) }
            catch (_:RuntimeException) { return null }
        val token=if(marked) try {
            if(intent.action!=EidolithOwnerFieldStorage.ACTION) return null
            intent.getStringExtra(key)
        } catch(_:RuntimeException) { return null } else null
        return gate.resolve(context.filesDir.toPath(),BuildConfig.DEBUG,
            BuildConfig.EIDOLITH_FIELD_TERRAIN,context.packageName,marked,token)
    }
}
