package com.shamelessabyss.vesperwake

import android.content.ClipData
import android.content.Intent
import android.net.Uri

/** Intent and isolated IO lease; never open a real document provider or file picker. */
internal fun verifyPortableDocumentContractForSmoke() {
    val name="Vesperwake-two-6.vwse"
    val create=PortableExpeditionDocument.createIntent(name)
    check(create.action==Intent.ACTION_CREATE_DOCUMENT)
    check(create.categories==setOf(Intent.CATEGORY_OPENABLE))
    check(create.type=="application/octet-stream" && create.getStringExtra(Intent.EXTRA_TITLE)==name)
    check(create.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY,false) && create.flags==0)
    val archive=PortableExpeditionDocument.createIntent("expedition-archive.zip",archive=true)
    check(archive.action==Intent.ACTION_CREATE_DOCUMENT && archive.type=="application/zip")
    check(archive.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY,false) && archive.flags==0)
    if(BuildConfig.EIDOLITH_NATIVE) {
        // Detached factories and validation must leave the actual player and its saves alone.
        val detached=EidolithNativeRuntime()
        val id=java.util.UUID(1,2)
        val ordinary=checkNotNull(detached.createWatershed(142,id,0,1,null,unified=true))
        check(EidolithNativeRuntime.archiveAllowed(ordinary,id))
        check(!EidolithNativeRuntime.archiveAllowed(ordinary,java.util.UUID(1,3)))
        check(!EidolithNativeRuntime.archiveAllowed(ordinary.copyOf(50),id))
        val sworn=checkNotNull(detached.createWatershed(142,id,0,1,java.util.UUID(3,4),unified=true))
        check(!EidolithNativeRuntime.archiveAllowed(sworn,id) && !detached.isActive)
    }
    val open=PortableExpeditionDocument.openIntent()
    check(open.action==Intent.ACTION_OPEN_DOCUMENT && open.categories==setOf(Intent.CATEGORY_OPENABLE))
    check(open.type=="*/*" && open.getBooleanExtra(Intent.EXTRA_LOCAL_ONLY,false))
    check(!open.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE,true) && open.flags==0)
    val fixture=Uri.parse("content://com.example.test/fixture")
    val another=Uri.parse("content://com.example.test/other")
    check(PortableExpeditionDocument.accepts(fixture))
    check(!PortableExpeditionDocument.accepts(Uri.parse("content://com.example.test")))
    check(PortableExpeditionDocument.selectedUri(Intent().setData(fixture))==fixture)
    check(PortableExpeditionDocument.selectedUri(Intent().setData(fixture).apply {
        clipData=ClipData.newRawUri("copy",fixture)
    })==fixture)
    check(PortableExpeditionDocument.selectedUri(Intent().setData(fixture).apply {
        clipData=ClipData.newRawUri("wrong",another)
    })==null)
    check(PortableExpeditionDocument.selectedUri(Intent().apply {
        clipData=ClipData.newRawUri("only",fixture)
    })==null)
    for(item in listOf(ClipData.Item(null,null,Intent().setData(another),fixture),
        ClipData.Item("unrelated",null,null,fixture))) {
        check(PortableExpeditionDocument.selectedUri(Intent().setData(fixture).apply {
            clipData=ClipData("ambiguous",arrayOf("text/uri-list"),item)
        })==null)
    }
    check(PortableExpeditionDocument.selectedUri(Intent().setData(fixture).apply {
        clipData=ClipData.newRawUri("mixed",fixture).apply { addItem(ClipData.Item(another)) }
    })==null)
    check(!PortableExpeditionDocument.accepts(null))
    check(!PortableExpeditionDocument.accepts(Uri.parse("content:///no-provider")))
    check(!PortableExpeditionDocument.accepts(Uri.parse("file:///world-file")))
    check(!PortableExpeditionDocument.accepts(Uri.parse("https://example.com/world-file")))
    val entered=java.util.concurrent.CountDownLatch(1)
    val leave=java.util.concurrent.CountDownLatch(1)
    val seconds=java.util.concurrent.TimeUnit.SECONDS
    check(PortableExpeditionDocument.begin { entered.countDown(); leave.await(5,seconds) })
    try {
        check(entered.await(2,seconds) && PortableExpeditionDocument.busy())
        check(!PortableExpeditionDocument.begin {})
        val stop=PortableExpeditionDocument.Stop()
        check(!stop.stopped())
        stop.cancel(); stop.cancel()
        check(stop.stopped() && PortableExpeditionDocument.busy())
        check(runCatching { stop.checkpoint() }.exceptionOrNull() is java.util.concurrent.CancellationException)
    } finally {
        leave.countDown()
    }
    val limit=android.os.SystemClock.uptimeMillis()+2500
    while(PortableExpeditionDocument.busy() && android.os.SystemClock.uptimeMillis()<limit) {
        android.os.SystemClock.sleep(20)
    }
    check(!PortableExpeditionDocument.busy())
    val fresh=java.util.concurrent.CountDownLatch(1)
    check(PortableExpeditionDocument.begin { fresh.countDown() } && fresh.await(2,seconds))
}
