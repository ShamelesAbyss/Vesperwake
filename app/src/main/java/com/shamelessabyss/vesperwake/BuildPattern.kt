// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import java.text.Normalizer
import java.util.Base64
import java.util.Collections
import java.util.zip.CRC32

/** Portable geometry only. Coordinates are relative to the top left of the
 * selection. Empty space is padding and never requests demolition. */
internal class BuildPattern(name:String,val width:Int,val height:Int,cells:List<Cell>) {
    data class Cell(val x:Int,val y:Int,val tile:Int)

    val name=requireNotNull(clean(name))
    val cells:List<Cell>
    private val grid:String
    val hasPlatforms:Boolean get()=grid.contains('p')

    init {
        require(validSize(width,height) && cells.size in 1..(2*width*height))
        // Preserve all VBP1 digits. A VBP2 walkable board occupies a
        // position by itself, never encoded as a block, backing or removal.
        val packed=CharArray(width*height){'0'}
        for(cell in cells) {
            require(cell.x in 0 until width && cell.y in 0 until height)
            val i=cell.y*width+cell.x
            if(cell.tile==PLATFORM) {
                require(packed[i]=='0')
                packed[i]='p'
            } else if(cell.tile==6) {
                require(packed[i]<'5')
                packed[i]=packed[i]+5
            } else {
                require(cell.tile in 1..4 && packed[i] in "05")
                packed[i]=packed[i]+cell.tile
            }
        }
        grid=packed.concatToString()
        // A stable order makes partial construction and mirrored retries
        // predictable, even for a pattern supplied in arbitrary cell order.
        val ordered=ArrayList<Cell>(cells.size)
        for(y in height-1 downTo 0)for(x in 0 until width) {
            val mark=packed[y*width+x]
            if(mark=='p'){
                ordered.add(Cell(x,y,PLATFORM))
                continue
            }
            val pair=mark-'0'
            if(pair>=5)ordered.add(Cell(x,y,6))
            if(pair%5!=0)ordered.add(Cell(x,y,pair%5))
        }
        this.cells=Collections.unmodifiableList(ordered)
    }

    fun mirrored()=BuildPattern(name,width,height,cells.map { it.copy(x=width-1-it.x) })
    fun renamed(name:String):BuildPattern?=clean(name)?.let { BuildPattern(it,width,height,cells) }
    fun cost()=IntArray(7).apply { for(cell in cells)this[stockId(cell.tile)]++ }

    class Comparison(val matched:Int,val blocked:Int,val remaining:IntArray) {
        fun missing(stock:IntArray)=IntArray(7) { id ->
            val have=stock.getOrNull(id)?.coerceAtLeast(0) ?: 0
            (remaining[id]-have).coerceAtLeast(0)
        }
    }

    /** Read the requested layer at each position. A conflict still counts in
     * the bill of materials, but is never permission to replace that block.
     * Reach, collision, survival costs and final placement belong to Rust. */
    fun compare(existing:(Cell)->Int):Comparison {
        var matched=0
        var blocked=0
        val remaining=IntArray(7)
        for(cell in cells) {
            val found=existing(cell)
            if(found==cell.tile)matched++
            else {
                if(found!=0)blocked++
                remaining[stockId(cell.tile)]++
            }
        }
        return Comparison(matched,blocked,remaining)
    }

    fun share():String {
        val version=if(hasPlatforms)"VBP2" else "VBP1"
        val body="$version/$width/$height/"+encode(name)+"/"+grid
        return body+"/"+checkDigits(body)
    }

    companion object {
        const val PLATFORM=9
        fun stockId(tile:Int)=if(tile==PLATFORM)6 else tile
        // The portable selection fits one native inspection window. This is
        // independent of the size of a freeform structure in the world.
        const val MAX_WIDTH=25
        const val MAX_HEIGHT=21
        const val MAX_NAME=32
        const val MAX_CODE=768
        val builtIns:List<BuildPattern> by lazy { buildPatternGallery() }
        private fun validSize(w:Int,h:Int)=w in 1..MAX_WIDTH && h in 1..MAX_HEIGHT

        private fun clean(raw:String):String? {
            if(raw.length !in 1..4*MAX_NAME)return null
            val name=Normalizer.normalize(raw.trim(),Normalizer.Form.NFC)
            if(name.codePointCount(0,name.length) !in 1..MAX_NAME)return null
            var visible=false
            var i=0
            while(i<name.length) {
                val c=name.codePointAt(i)
                when(Character.getType(c).toByte()) {
                    Character.CONTROL,Character.SURROGATE,Character.LINE_SEPARATOR,
                    Character.PARAGRAPH_SEPARATOR -> return null
                    Character.FORMAT -> if(c!=0x200d)return null // emoji joiner
                    Character.SPACE_SEPARATOR,Character.NON_SPACING_MARK,
                    Character.ENCLOSING_MARK,Character.COMBINING_SPACING_MARK -> Unit
                    else -> visible=true
                }
                i+=Character.charCount(c)
            }
            return name.takeIf { visible }
        }

        /** Snapshot words carry a tile and optionally a backing flag. A single
         * timber panel may also be supplied as 6. Never copy bedrock or infer
         * a material from unknown bits, clipped cells or entity data. */
        fun capture(name:String,width:Int,height:Int,read:(x:Int,y:Int)->Int):BuildPattern? {
            if(!validSize(width,height))return null
            val label=clean(name) ?: return null
            val cells=ArrayList<Cell>()
            for(y in 0 until height)for(x in 0 until width) {
                val word=read(x,y)
                if(word==PLATFORM){cells.add(Cell(x,y,PLATFORM));continue}
                if(word !in 0..6 && word !in 256..261)return null
                if(word==6 || word>=256)cells.add(Cell(x,y,6))
                val tile=word and 255
                if(tile in 1..4)cells.add(Cell(x,y,tile))
            }
            return if(cells.isEmpty())null else BuildPattern(label,width,height,cells)
        }

        private fun encode(name:String)=Base64.getUrlEncoder().withoutPadding().encodeToString(name.toByteArray())
        private fun checkDigits(body:String)=CRC32().apply { update(body.toByteArray()) }
            .value.toString(16).padStart(8,'0')

        /** A short transcription check catches clipboard damage. Independently
         * enforce the closed schema and canonical UTF-8, even for a valid CRC. */
        fun parse(text:String):BuildPattern? {
            if(text.length !in 1..MAX_CODE)return null
            val fields=text.split('/',limit=7)
            if(fields.size!=6)return null
            val width=fields[1].toIntOrNull() ?: return null
            val height=fields[2].toIntOrNull() ?: return null
            val grid=fields[4]
            if(!validSize(width,height) || width.toString()!=fields[1] || height.toString()!=fields[2] ||
                grid.length!=width*height || grid.any { it !in '0'..'9' && it!='p' } ||
                fields[0]!=(if('p' in grid)"VBP2" else "VBP1") ||
                checkDigits(text.substringBeforeLast('/'))!=fields[5])return null
            val raw=try { Base64.getUrlDecoder().decode(fields[3]).toString(Charsets.UTF_8) }
                catch(_:IllegalArgumentException) { return null }
            val label=clean(raw) ?: return null
            if(encode(label)!=fields[3])return null
            return capture(label,width,height) { x,y ->
                val mark=grid[y*width+x]
                if(mark=='p')return@capture PLATFORM
                val digit=mark-'0'
                if(digit<5)digit else 256+digit-5
            }
        }
    }
}
