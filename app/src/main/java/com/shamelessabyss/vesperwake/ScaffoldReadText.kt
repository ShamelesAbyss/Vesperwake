package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.FirstLightScaffold

internal const val SCAFFOLD_TITLE="Scaffold check"
internal const val SCAFFOLD_JOURNAL_ROW="Read the next step · Scaffold check"
private const val SCAFFOLD_FOOTER="Read-only. No blocks spent. Not a route or a safe-landing promise."

/** Pure copy for the one measured worker observation, not an instruction to modify terrain. */
internal fun scaffoldReadText(sample:FirstLightScaffold.Hint?):String {
    if(sample==null) return "The field is not ready to measure.\n\n$SCAFFOLD_FOOTER"
    val hint=when(sample.observation) {
        FirstLightScaffold.Observation.OTHER_SEED->"This check is only available in First Light Below."
        FirstLightScaffold.Observation.SELECT_SUPPORT->"Select Earth or Stone in the hotbar, then return for a reading."
        FirstLightScaffold.Observation.NO_STOCK->"No selected support material is carried."
        FirstLightScaffold.Observation.NOT_ON_FOOTING->"No steady footing was measured at this position."
        FirstLightScaffold.Observation.JUMP_NOT_OBSERVED->"A jump was not observed in the copied simulation."
        FirstLightScaffold.Observation.NO_LOCAL_WITNESS->"No single support placement was observed in this short check."
        FirstLightScaffold.Observation.ONE_STEP_WITNESS->"One support placement was possible during a dry jump in the copied simulation. When playing, aim down and place only if the build mark shows ready."
    }
    return "$hint\nMeasured at world tick ${sample.observedTick}.\n\n$SCAFFOLD_FOOTER"
}
