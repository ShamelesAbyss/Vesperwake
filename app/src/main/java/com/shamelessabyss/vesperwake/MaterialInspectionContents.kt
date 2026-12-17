package com.shamelessabyss.vesperwake

import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.shamelessabyss.vesperwake.core.BackpackCatalog
import com.shamelessabyss.vesperwake.core.MaterialInspection
import com.shamelessabyss.vesperwake.core.Tile

internal fun inspectionMaterialName(t:Tile):String=t.name.lowercase().replaceFirstChar{it.uppercase()}

/** Read-only rows with one link per recipe, even when a material appears on both sides. */
internal fun materialInspectionContents(context:Context,card:MaterialInspection.Card,
                                        back:Button?=null,track:Button?=null):ScrollView {
    fun dp(n:Int)=(context.resources.displayMetrics.density*n+.5f).toInt()
    val inner=LinearLayout(context).apply {
        orientation=LinearLayout.VERTICAL
        setPadding(dp(18),0,dp(18),dp(14))
    }
    fun line(text:String,heading:Boolean=false) {
        inner.addView(TextView(context).apply {
            this.text=text
            textSize=if(heading) 17f else 15f
            if(heading) {
                FieldworkSkin.recipeHeading(this)
                ViewCompat.setAccessibilityHeading(this,true)
            } else FieldworkSkin.recipeBody(this)
            setPadding(0,dp(if(heading) 12 else 4),0,dp(4))
        })
    }
    val material=inspectionMaterialName(card.tile)
    if(back!=null) inner.addView(back,LinearLayout.LayoutParams(-1,-2))
    line(material,heading=true)
    val selection=if(card.selected) " · Selected for building" else ""
    line("${card.count} carried$selection\nRead-only. Inspecting does not select, reserve, or spend stock.")
    val numbers=java.text.NumberFormat.getIntegerInstance(context.resources.configuration.locales[0])
    val room=if(card.stackRoom==0) "Stack full. Use some before gathering more."
        else "Room for ${numbers.format(card.stackRoom)} more."
    line("Per-material limit: ${numbers.format(card.stackCapacity)}. $room")
    if(card.links.isEmpty()) line("No Workshop recipes reference this material.")
    for(link in card.links) {
        line(trackedRecipeLabel(link.formula.plan),heading=true)
        val status=when(link.formula.status) {
            BackpackCatalog.Status.READY->"Ingredients on hand."
            BackpackCatalog.Status.NEEDS_INGREDIENTS->"Missing ingredients."
            BackpackCatalog.Status.ALREADY_OWNED->"Already owned."
            BackpackCatalog.Status.OUTPUT_STACK_FULL->"Output stack full."
        }
        val detail=buildList {
            add(status)
            addAll(RecipeRequirementText.lines(link,card.tile))
            val amount=listOfNotNull(
                if(link.required>0) "Uses ${link.required} $material per craft." else null,
                if(link.produced>0) "Produces ${link.produced} $material per craft." else null)
            if(amount.isNotEmpty()) add(amount.joinToString(" "))
            if(link.role==MaterialInspection.Role.IN_AND_OUT) {
                val net=link.netPerCraft
                add("Net ${if(net>0) "+" else ""}$net $material.")
                if(card.tile==Tile.LUMEN)
                    add("One carried Lumen is required to start; the output includes it.")
            }
        }
        line(detail.joinToString("\n"))
    }
    if(track!=null) {
        line("Tracking does not reserve or spend materials.")
        inner.addView(track,LinearLayout.LayoutParams(-1,-2))
    }
    return ScrollView(context).apply { addView(inner) }
}
