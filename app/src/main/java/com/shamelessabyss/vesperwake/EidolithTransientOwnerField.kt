// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.Sandbox

/** Typed memory-only source; no SlotDirectory or exporter references. */
internal sealed interface EidolithTransientOwnerField {
    fun claimWorld():Sandbox?
    fun isLive():Boolean
    fun revoke()
}
