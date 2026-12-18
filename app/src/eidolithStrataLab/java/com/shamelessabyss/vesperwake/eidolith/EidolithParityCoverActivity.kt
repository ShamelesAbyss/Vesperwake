// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith

import android.app.Activity
import android.os.Bundle
import android.widget.TextView
import com.shamelessabyss.vesperwake.BuildConfig
import com.shamelessabyss.vesperwake.EidolithFieldChunkFixture

/** Opaque debug-only transition target. Deliberately does not start game or Vulkan. */
class EidolithParityCoverActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if(!BuildConfig.DEBUG || !BuildConfig.EIDOLITH_FIELD_TERRAIN ||
            !EidolithFieldChunkFixture.nativeFixture(packageName)) { finish(); return }
        setContentView(TextView(this).apply { text="EIDOLITH hosted lifecycle witness" })
    }
}
