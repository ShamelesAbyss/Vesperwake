// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import android.view.View
import com.shamelessabyss.vesperwake.core.*
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import android.graphics.Bitmap
import android.graphics.Canvas
import android.content.res.Configuration
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34],qualifiers="w800dp-h360dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PresentationViewsHost {
    private fun render(v:View,w:Int,h:Int,name:String) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY))
        v.layout(0,0,w,h)
        val image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(image)
        canvas.drawColor(0xff171122.toInt())
        v.draw(canvas)
        System.getProperty("presentation.output")?.let {
            File(it,"$name.png").outputStream().use { stream ->
                check(image.compress(Bitmap.CompressFormat.PNG,100,stream))
            }
        }
        image.recycle()
    }

    private fun labels(view:View):List<TextView> = when(view) {
        is TextView -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { labels(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test fun pauseTransactions() {
        val ctx=RuntimeEnvironment.getApplication()
        var live=true
        val calls=mutableListOf<Pair<Boolean,(Boolean)->Unit>>()
        val runtime=object:MenuSaveOwner {
            override fun requestMenuSave(returnToMenu:Boolean,done:(Boolean)->Unit) { calls.add(returnToMenu to done) }
            override fun canReturnToMenu()=true
        }
        var resumed=false
        val sheet=ExpeditionSheet(ctx,{live},runtime)
        sheet.primary { resumed=true }
        sheet.section("Settings")
        sheet.row("Audio",{},"Field diagnostics",{})
        sheet.row("Controls",{},"Display",{})
        sheet.section("Expedition")
        sheet.row("Journal",{},"Tool management",{})
        render(sheet,470,418,"pause-bound-host")
        val views=labels(sheet)
        val save=views.single { it.text=="Save" }
        val exit=views.single { it.text.startsWith("Save &") }
        save.performClick()
        save.performClick()
        exit.performClick()
        check(calls.size==1 && !calls.first().first && !exit.isEnabled && !save.isEnabled)
        calls.first().second(false)
        check(views.any { it.text.startsWith("Save could not") } && !resumed && save.isEnabled)
        save.performClick()
        calls.first().second(true)
        check(!save.isEnabled)
        calls[1].second(true)
        check(views.any { it.text=="Saved and verified." })
        exit.performClick()
        check(calls.last().first && calls.size==3)
        live=false
        calls.last().second(true)
        check(views.any { it.text=="Saving…" } && !resumed)
        val preview=ExpeditionSheet(ctx,{ true },null)
        preview.primary { resumed=true }
        check(labels(preview).none { it.text.startsWith("Save &") })
        check(!labels(preview).single { it.text=="Save unavailable" }.isEnabled)
        labels(preview).single { it.text=="Resume" }.performClick()
        check(resumed)
    }

    @Test fun menuResize() {
        val ctx=RuntimeEnvironment.getApplication()
        ctx.getSharedPreferences("vesper-awakening",0).edit().putBoolean("opening-autoplay",false).commit()
        val activity=Robolectric.buildActivity(AwakeningActivity::class.java).create().get()
        val menu=activity.findViewById<View>(R.id.awakening_menu)
        for ((w,h) in listOf(800 to 360,740 to 800,360 to 780,1100 to 500)) {
            render(menu,w,h,"menu-$w")
            val buttons=labels(menu).filterIsInstance<Button>()
            check(buttons.map { it.text.toString() }==listOf("Continue","Worlds","Settings"))
            check(buttons.all { it.height>=48 && it.width<=w && it.isFocusable })
        }
        val large=ctx.createConfigurationContext(Configuration(ctx.resources.configuration).apply { fontScale=2f })
        val panel=ExpeditionSheet(large,{ true },null)
        panel.primary {}
        panel.row("Audio",{},"Field diagnostics",{})
        render(panel,280,200,"large-pause")
        check(panel.canScrollVertically(1))
        for (label in labels(panel).filterIsInstance<Button>()) {
            check(label.height>=48 && label.width<=280)
            check(label.layout.getEllipsisCount(label.lineCount-1)==0)
        }
    }

    @Test fun independentDisplayChoices() {
        val ctx=RuntimeEnvironment.getApplication()
        val prefs=ctx.getSharedPreferences("vesper-display",0)
        prefs.edit().clear().commit()
        val initial=DisplayChoice.read(ctx)
        check(initial==DisplayChoice(FrameShape.AUTO,100,100))
        val panel=DisplayPanel(ctx,initial)
        render(panel,320,380,"display")
        val controls=labels(panel)
        controls.single { it.text=="16:9" }.performClick()
        check(panel.choice==initial.copy(shape=FrameShape.WIDE))
        controls.single { it.text=="115%" }.performClick()
        check(panel.choice==initial.copy(shape=FrameShape.WIDE,hud=115))
        controls.single { it.text=="150%" }.performClick()
        check(DisplayChoice.read(ctx)==initial)
        panel.choice.store(ctx)
        check(DisplayChoice.read(ctx)==DisplayChoice(FrameShape.WIDE,115,150))
        val zoom=mutableListOf<Float>()
        val hud=MobileHud({ zoom.add(it) },{ _,_-> })
        hud.startingZoom(1.5f)
        hud.size(800,360,1f)
        hud.size(360,800,1f)
        check(zoom==listOf(1.5f) && !hud.intent.aimActive && hud.intent.moveAxis==0.0)
    }

    @Test fun recipeAndPack() {
        val ctx=RuntimeEnvironment.getApplication()
        val catalog=BackpackCatalog.fromStock(5,2,1,0,false)
        val pack=FieldPack.read(catalog,HotbarGlyph.MOSS)
        val contents=FieldPackContents(ctx,pack)
        render(contents,360,560,"pack")
        check(labels(contents).any { it.text.contains("Moss  ·  2") })
        check(labels(contents).any { it.text.startsWith("Selected for building") })
        val parent=android.widget.LinearLayout(ctx).apply { orientation=android.widget.LinearLayout.VERTICAL }
        val rows=FieldworkRows(ctx,arrayOf("Press stone: 2 earth → 1 stone",
            "Kindle lumen: 1 moss + 1 stone + 1 lumen → 2 lumen","Mossbound Pick: 1 moss + 2 stone",
            "Rest at trail camp"),catalog)
        val list=android.widget.ListView(ctx)
        repeat(rows.count) { parent.addView(rows.getView(it,null,list)) }
        render(parent,420,320,"craft")
        val text=labels(parent)
        check(text[0].text.contains("Ready") && text[0].text.contains("Earth 5/2"))
        check(text[1].text.contains("Lumen 0/1") && text[2].text.contains("Stone 1/2"))
        check(text.take(3).all { it.compoundDrawables[0]!=null && it.height>=48 })
        val reused=rows.getView(3,text.first(),parent) as TextView
        check(reused.compoundDrawables[0]==null && reused.text=="Rest at trail camp")
    }
}
