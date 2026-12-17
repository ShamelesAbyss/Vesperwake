package com.shamelessabyss.vesperwake.core

private fun animatedSpecies(species:Species)=species==Species.MOSSKIPPER || species==Species.GLASSBACK

/** Draw-only interpolation of confirmed adjacent Mosskipper and Glassback samples. No simulation changes. */
class MosskipperMotion(private val normalSamplePeriod:Int=1) {
    init { require(normalSamplePeriod in 1..60) }

    internal data class Slide(val id:Long,val species:Species,val from:Int,val to:Int,val ground:Int,val start:Long)

    class Frame internal constructor(internal val slides:List<Slide>) {
        fun visualX(sighting:Sighting,tick:Long,fraction:Double=0.0):Double {
            if(!animatedSpecies(sighting.species)) return sighting.x.toDouble()
            for(i in slides.indices) {
                val slide=slides[i]
                if(slide.id!=sighting.id || slide.species!=sighting.species || slide.to!=sighting.x ||
                    slide.ground!=sighting.ground || tick<slide.start || tick-slide.start>=DURATION) continue
                val sub=if(fraction.isFinite()) fraction.coerceIn(0.0,1.0) else 0.0
                val u=((tick-slide.start+sub)/DURATION).coerceIn(0.0,1.0)
                return slide.from+(slide.to-slide.from)*(u*u*(3-2*u))
            }
            return sighting.x.toDouble()
        }

        /** Alternating foot phase for that same live slide; idle, stale, and reduced-motion frames are still. */
        fun gait(sighting:Sighting,tick:Long,fraction:Double=0.0):Double {
            if(!animatedSpecies(sighting.species)) return 0.0
            for(i in slides.indices) {
                val slide=slides[i]
                if(slide.id!=sighting.id || slide.species!=sighting.species || slide.to!=sighting.x ||
                    slide.ground!=sighting.ground || tick<slide.start || tick-slide.start>=DURATION) continue
                val sub=if(fraction.isFinite()) fraction.coerceIn(0.0,1.0) else 0.0
                val u=((tick-slide.start+sub)/DURATION).coerceIn(0.0,1.0)
                return StrictMath.sin(2.0*StrictMath.PI*u)
            }
            return 0.0
        }
    }

    private var worldOwner:Sandbox?=null
    private var priorTick=-1L
    private var priorEpoch=-1L
    private var priorVerified=false
    private var previous:List<Sighting> = emptyList()
    private var frame=STILL

    /** Call only for fresh producer observations and authoritative invalidations, never cached repeats.
     * A gap different from the declared cadence is an unknown transition and snaps.
     */
    fun observe(world:Sandbox,sightings:List<Sighting>,reducedMotion:Boolean):Frame =
        accept(world,sightings,reducedMotion,false)

    /** Use the exact list from the production cache, with no duplicate physical sampling. */
    fun observeCached(world:Sandbox,sightings:List<Sighting>,cache:WildlifeSnapshotCache,
                      reducedMotion:Boolean):Frame =
        if(cache.verifiedSurface(world,sightings)) accept(world,sightings,reducedMotion,true) else clear()

    private fun accept(world:Sandbox,sightings:List<Sighting>,reducedMotion:Boolean,verified:Boolean):Frame {
        val tick=world.clockTicks
        val epoch=world.terrainEpoch
        val same=tick==priorTick && worldOwner===world && epoch==priorEpoch && priorVerified==verified && sameSightings(sightings,previous)
        if(!reducedMotion && same) return frame
        val consecutive=worldOwner===world && epoch==priorEpoch && priorTick>=0L && tick>priorTick && tick-priorTick==normalSamplePeriod.toLong()
        if(!consecutive || reducedMotion) {
            frame=STILL
        } else if(sameSightings(sightings,previous)) {
            if(frame!==STILL && frame.slides.none { tick-it.start<DURATION }) frame=STILL
        } else {
            var next:MutableList<Slide>?=null
            for(i in sightings.indices) {
                val now=sightings[i]
                if(!animatedSpecies(now.species)) continue
                var was:Sighting?=null
                for(j in previous.indices) {
                    val item=previous[j]
                    if(item.id==now.id && item.species==now.species) { was=item; break }
                }
                if(was==null || was.ground!=now.ground) continue
                val delta=now.x.toLong()-was.x
                if(delta==0L) {
                    for(j in frame.slides.indices) {
                        val slide=frame.slides[j]
                        if(slide.id==now.id && slide.species==now.species && slide.to==now.x &&
                            slide.ground==now.ground && tick-slide.start<DURATION) {
                            (next ?: ArrayList<Slide>(Wildlife.MAX).also { next=it }).add(slide); break
                        }
                    }
                } else if((delta==1L || delta== -1L) &&
                    ((priorVerified && verified) || flat(world,was.x,now.x,now.ground,now.species))) {
                    // A newer move never continues an older uncompleted tween across cells.
                    var unfinished=false
                    for(j in frame.slides.indices) {
                        val active=frame.slides[j]
                        if(active.id==now.id && active.species==now.species && tick-active.start<DURATION) { unfinished=true; break }
                    }
                    if(!unfinished) (next ?: ArrayList<Slide>(Wildlife.MAX).also { next=it })
                        .add(Slide(now.id,now.species,was.x,now.x,now.ground,tick))
                }
            }
            frame=next?.let(::Frame) ?: STILL
        }
        worldOwner=world
        priorTick=tick
        priorEpoch=epoch
        priorVerified=verified
        previous=if(reducedMotion) emptyList() else sightings
        return frame
    }

    /** Clear at world-lane lifecycle boundaries; the next observation starts without a motion history. */
    fun clear():Frame {
        worldOwner=null
        priorTick=-1L
        priorEpoch=-1L
        priorVerified=false
        previous=emptyList()
        frame=STILL
        return frame
    }

    private fun sameSightings(left:List<Sighting>,right:List<Sighting>):Boolean {
        if(left===right) return true
        if(left.size!=right.size) return false
        for(i in left.indices) if(left[i]!=right[i]) return false
        return true
    }

    private fun flat(world:Sandbox,x:Int,nx:Int,ground:Int,species:Species):Boolean {
        val first=world.tile(x,ground)
        val next=world.tile(nx,ground)
        val firstSupported=first==Tile.MOSS || (species==Species.GLASSBACK && (first==Tile.EARTH || first==Tile.STONE))
        val nextSupported=next==Tile.MOSS || (species==Species.GLASSBACK && (next==Tile.EARTH || next==Tile.STONE))
        return firstSupported && nextSupported && world.tile(x,ground-1)==Tile.AIR && world.tile(nx,ground-1)==Tile.AIR
    }

    companion object {
        const val DURATION=7L
        private val STILL=Frame(emptyList())
    }
}
