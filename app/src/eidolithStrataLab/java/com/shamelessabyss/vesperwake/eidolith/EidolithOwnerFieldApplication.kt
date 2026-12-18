// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake.eidolith
import android.app.Application
import com.shamelessabyss.vesperwake.EidolithFieldChunkFixture
import com.shamelessabyss.vesperwake.EidolithFieldChunkWorkerEndpoint
import com.shamelessabyss.vesperwake.EidolithOwnerNativeFactory

/** Strata debug source set only. No global fixture installation and no normal-launch endpoint. */
internal class EidolithOwnerFieldApplication : Application(), EidolithOwnerNativeFactory {
    override fun ownerFieldEndpoint(): EidolithFieldChunkWorkerEndpoint? =
        if (EidolithFieldChunkFixture.nativeFixture(packageName)) EidolithFieldNativeEndpoint(this, 1L)
        else null
}
