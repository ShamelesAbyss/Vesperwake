// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

/** A local reading of the paused map. The region belongs to the hero's
 * tile, so never attach it to a distant bearing or cache it with a pin. */
internal class WatchNote(val title:String,val history:String,val advice:String) {
    companion object {
        fun read(page:WayfirePage?,x:Int,y:Int,region:String):WatchNote? {
            if(page==null || page.total==0)return null
            val room=page.rooms.firstOrNull { r ->
                r.stage==2 && y==r.floor-1 &&
                    (x in r.watch-1..r.watch+1 || x in r.center-1..r.center+1)
            } ?: return null
            val memory=when(region) {
                trailRegionName(1) -> when(room.kind) {
                    0 -> "The masons cut a notch here for every flood that reached the ferry road."
                    1 -> "The ferryman’s daughters kept a reed light burning for the last skiff."
                    else -> "Fog hid the ferry. The watch sent whistling arrows over the reeds to guide it home."
                }
                trailRegionName(2) -> when(room.kind) {
                    0 -> "The millers paid for this crossing in flour. The mason took her share in bread."
                    1 -> "Shepherds tied grass knots here to mark the last ford still open."
                    else -> "The first bowyer flew ribbons from this ledge to read the crosswind."
                }
                trailRegionName(3) -> when(room.kind) {
                    0 -> "Pine cutters left their axes at this arch before crossing the rope bridge."
                    1 -> "The raft crews sealed their hulls with pitch from this hearth."
                    else -> "Climbers carried the first bridge line across the gorge on an arrow."
                }
                trailRegionName(4) -> when(room.kind) {
                    0 -> "When the pass filled with snow, only the three teeth of the gate showed the road."
                    1 -> "The ice crews shared the first pot of thaw water with the night watch."
                    else -> "In a whiteout the archers rang a shield here until the last walker came in."
                }
                trailRegionName(5) -> when(room.kind) {
                    0 -> "The salt road began at this arch. Its shade was the first toll the masons gave back."
                    1 -> "Caravan hands left one sealed jar here for the next crossing."
                    else -> "The first lookout marked the wells on the inside of her bow."
                }
                trailRegionName(6) -> when(room.kind) {
                    0 -> "The glass road broke under the wagons. The masons laid its first stone here."
                    1 -> "Glassworkers cooled their mirrors here and traded the silver scraps for passage."
                    else -> "The watch covered its arrowheads in ash to hide the glint from the glass plains."
                }
                trailRegionName(7) -> when(room.kind) {
                    0 -> "Wreckers set a bell in the arch. Its rope reached all the way down to the boats."
                    1 -> "The divers kept two lists here. One for those who went down, one for those who surfaced."
                    else -> "The cliff watch shot rescue lines out to the wrecks before the tide turned."
                }
                trailRegionName(8) -> when(room.kind) {
                    0 -> "Pearl boats steered by the gap between the stones when the sky lit up."
                    1 -> "The net menders stitched a strand of sea light into every homeward sail."
                    else -> "The high watch flashed a mirror here to call the pearl fleet home."
                }
                else -> return null
            }
            return WatchNote(room.title+"  ·  "+region,memory,room.nextStep(page.total))
        }

        private fun Gatehouse.nextStep(lit:Int):String=when {
            faults and 8!=0 -> "Restore the three floor tiles at the arch. Leave five clear rows above them."
            faults and 1!=0 -> "Give the $side room three dry footings of earth, moss or stone. Sand shifts."
            faults and 2!=0 -> "Clear both rows above the $side floor and drain any water. Leave the back panels."
            faults and 4!=0 -> "Check the $side roof three rows up. Clear blockages and water around the fitted stone."
            service==1 -> {
                // GAT1 rows always run west to east, even on a western terrace.
                val gaps=511 xor fitted
                val first=gaps.countTrailingZeroBits()
                val part=when(first/3){0->"a lower panel";1->"an upper panel";else->"a roof stone"}
                val wood=(gaps and 63).countOneBits()
                val stone=(gaps shr 6).countOneBits()
                val bill=when {
                    wood==0 -> "$stone stone"
                    stone==0 -> "$wood timber"
                    else -> "$wood timber and $stone stone"
                }
                val start="Fit $part at ${center-1+first%3}, ${floor-1-first/3}. Finish with $bill in Build → Plans."
                if(stone>0)"$start Fire earth into stone at the arch in Pack → Kiln." else start
            }
            hearthward && service==2 -> "Your banner flies here. Return to the room at $center, ${floor-1} to rest."
            service==2 -> "Stand under the roof $side of the arch at $center, ${floor-1}. Check Pack → Kiln for the keeper’s rates."
            service==4 -> "Wait for danger to pass. Dismount, release your hook and stand on the floor under the roof."
            hearthward -> "Stay on the floor in safety to recover one life every two seconds, up to 80. The keeper still trades in Pack → Kiln."
            lit==1 -> "At $center, ${floor-1}, choose Camp → Set home to raise your banner. Light a second Wayfire to unlock Lightglass."
            else -> "Choose Camp → Set home at $center, ${floor-1} to raise your banner. The keeper halves kiln fees for lamp glass."
        }
    }
}
