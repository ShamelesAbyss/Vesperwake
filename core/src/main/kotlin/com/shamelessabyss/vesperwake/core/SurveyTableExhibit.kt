package com.shamelessabyss.vesperwake.core

/** Fixed offline exhibit; owns neither a gameplay WorldSlot nor a persistent seed. */
class SurveyTableExhibit private constructor(
    val heading:String,val scope:String,val contour:SurveyContour,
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
            val plan=LivingWorldPlan(descriptor,anomalyMode=RegionAnomalies.Mode.GLASSBLIGHT)
            val resolution=SurveyTransect.Resolution.FIELD_48
            val rows=SurveyTransect(plan,resolution).slice(0,resolution.columns)
            // Current RegionBlueprint surface range: 9 ±20 ±8 (not the entire world height).
            val contour=SurveyContour.fromColumns(resolution,rows,-19,37)
            val edge=RegionBlueprint.CHUNK_COLUMNS
            val scope="Tiny · ${descriptor.size.columns*edge} × ${descriptor.size.rows*edge} tiles\n"+
                "48 sampled columns · Glassblight · Blueprint v${descriptor.blueprintVersion}"
            return SurveyTableExhibit(TITLE,scope,contour,resolution,rows)
        }
    }
}
