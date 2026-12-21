// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File

/** Local provider only. No external storage or picker interaction during CI. */
@android.annotation.TargetApi(29)
internal object RiverDocumentTest {
    fun verify(dest:File,receipt:String) {
        val doc=RiverReport.document()
        check(doc.action==Intent.ACTION_CREATE_DOCUMENT && doc.type=="application/json")
        check(doc.getStringExtra(Intent.EXTRA_TITLE)?.startsWith("Vesperwake-River-")==true)
        var truncate=true
        val uri=Uri.parse("content://river.test/receipt")
        val provider=object:ContentProvider() {
            override fun onCreate()=true
            override fun getType(uri:Uri)="application/json"
            override fun query(uri:Uri,p:Array<out String>?,s:String?,a:Array<out String>?,o:String?):Cursor?=null
            override fun insert(uri:Uri,v:ContentValues?):Uri?=null
            override fun update(uri:Uri,v:ContentValues?,s:String?,a:Array<out String>?)=0
            override fun delete(uri:Uri,s:String?,a:Array<out String>?)=0
            override fun openFile(uri:Uri,mode:String):ParcelFileDescriptor {
                if(mode=="r" && truncate) dest.writeText("{}")
                return ParcelFileDescriptor.open(dest,ParcelFileDescriptor.parseMode(mode))
            }
        }
        val local=ContentResolver.wrap(provider)
        check(!RiverReport.writeAndVerify(local,Uri.fromFile(dest),receipt))
        check(!RiverReport.writeAndVerify(local,uri,receipt))
        truncate=false
        check(RiverReport.writeAndVerify(local,uri,receipt))
        check(dest.readText()==receipt)
    }
}
