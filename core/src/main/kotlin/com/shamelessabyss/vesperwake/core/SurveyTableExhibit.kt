package com.shamelessabyss.vesperwake.core

/** Bounded offline exhibit; owns neither a gameplay WorldSlot nor a persistent seed. */
class SurveyTableExhibit private constructor(
    val heading:String,val scope:String,val contour:SurveyContour,val seedLabel:String,val seal:String,
    private val resolution:SurveyTransect.Resolution,private val samples:List<SurveyTransect.Column>,
) {
    fun cursor()=SurveyColumnCursor.fromTransect(resolution,samples)
    companion object {
        const val TITLE="The Survey Table"
        const val NOTICE="Blueprint preview, not an active world"
        const val SEED_TEXT="Lantern at the Threshold"
        fun read():SurveyTableExhibit {
            val seed=(LivingSeed.parse(SEED_TEXT,LivingSeed.Kind.TEXT) as LivingSeed.Parsed.Value).seed
            val descriptor=LivingWorldDescriptor(LivingWorldDescriptor.Size.TINY,seed)
            return preview(LivingWorldPlan(descriptor,anomalyMode=RegionAnomalies.Mode.GLASSBLIGHT),SEED_TEXT)
        }

        /** A seal changes this read-only sample, never the current expedition. */
        fun fromSeal(code:String):SurveyTableExhibit? =
            CartographersSeal.decode(code)?.let { preview(it,it.descriptor.seed.toString()) }

        private fun preview(plan:LivingWorldPlan,seedLabel:String):SurveyTableExhibit {
            val descriptor=plan.descriptor
            val resolution=SurveyTransect.Resolution.FIELD_48
            val rows=SurveyTransect(plan,resolution).slice(0,resolution.columns)
            // Current RegionBlueprint surface range: 9 ±20 ±8 (not the entire world height).
            val contour=SurveyContour.fromColumns(resolution,rows,-19,37)
            val edge=RegionBlueprint.CHUNK_COLUMNS
            val size=descriptor.size.key.replaceFirstChar { it.uppercaseChar() }
            val signal=when(plan.anomalyMode) {
                RegionAnomalies.Mode.NONE -> "Signals off"
                RegionAnomalies.Mode.GLASSBLIGHT -> "Glassblight"
                RegionAnomalies.Mode.HUSHWELL -> "Hushwell"
            }
            val gallery=plan.galleryVersion?.let { " · Gallery v$it retained for this recipe" }.orEmpty()
            val scope="$size · ${descriptor.size.columns*edge} × ${descriptor.size.rows*edge} tiles\n"+
                "48 sampled columns · $signal · Blueprint v${descriptor.blueprintVersion}$gallery"
            return SurveyTableExhibit(TITLE,scope,contour,seedLabel,CartographersSeal.encode(plan),resolution,rows)
        }
    }
}
