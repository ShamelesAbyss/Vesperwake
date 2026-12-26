// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import com.shamelessabyss.vesperwake.core.*

/** Source selection reads only Continental identity prefixes. Only the chosen
 * save is checked by Rust on WorldLane, before preview and again at approval. */
internal class ExpeditionExport private constructor(
    val item:WorldListing, val seed:Long, private val classic:PortableExportPreview?,
    val archive:ContinentalArchive?=null
) {
    val source get()=item.slot
    val archiveOnly get()=classic==null
    val label get()=if(archiveOnly)"${item.caption} · seed $seed · Archive only"
        else "${source.displayName} · seed $seed"
    val filename get()=if(archiveOnly)"Vesperwake-${source.name.lowercase()}-$seed-archive.zip"
        else "Vesperwake-${source.name.lowercase()}-$seed.vwse"

    companion object {
        fun candidate(dir:SlotDirectory,row:WorldListing):ExpeditionExport? {
            if(row.deleted)return null
            if(row.binding?.startsWith("continental/")==true) {
                if(row.slot==WorldSlot.LEGACY)return null
                return ExpeditionExport(row,row.seed?.toLongOrNull() ?: return null,null)
            }
            val copy=dir.previewPortableExport(row.slot) ?: return null
            if(copy.origin!=RecoveryCopyOrigin.COMMITTED_PRIMARY)return null
            return ExpeditionExport(row,copy.seed,copy)
        }
    }

    fun review(dir:SlotDirectory,wardrobe:HeroWardrobe):ExpeditionExport? {
        if(classic!=null)return this
        val id=wardrobe.archiveId(item) ?: return null
        val approved=ContinentalArchive.review(dir,source,id,seed,EidolithNativeRuntime.Companion::archiveAllowed) ?: return null
        return ExpeditionExport(item,seed,null,approved)
    }

    fun document(dir:SlotDirectory,wardrobe:HeroWardrobe):ByteArray? {
        if(classic!=null) {
            if(wardrobe.listing(source).deleted)return null
            return (dir.exportPortable(source,classic) as? PortableExportResult.Exported)?.envelopeBytes()
        }
        if(archive==null || wardrobe.archiveId(item)!=archive.id)return null
        return archive.document(dir,EidolithNativeRuntime.Companion::archiveAllowed)
    }
}
