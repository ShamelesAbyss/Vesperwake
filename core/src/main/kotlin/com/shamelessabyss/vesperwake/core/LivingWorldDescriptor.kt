package com.shamelessabyss.vesperwake.core

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest

/** Developer-only bounded world description. This owns no terrain or cache. */
data class LivingWorldDescriptor(val size:Size,val seed:Long,val version:Int=VERSION,
                                 val blueprintVersion:Int=RegionBlueprint.VERSION) {
    companion object {
        const val VERSION=1
        const val PREVIEW_CACHE_CHUNKS=32
    }
    enum class Size(val key:String,val columns:Int,val top:Int,val rows:Int) {
        TINY("tiny",16,-1,6), SMALL("small",32,-1,8), MEDIUM("medium",64,-2,10),
        LARGE("large",128,-2,13), HUGE("huge",256,-3,17), TITANIC("titanic",512,-4,20);
        val left=-columns/2
        val right=left+columns-1
        val bottom=top+rows-1
        val chunkCount get()=columns.toLong()*rows
        val cellCount get()=chunkCount*RegionBlueprint.CHUNK_COLUMNS*RegionBlueprint.CHUNK_COLUMNS
        init {
            require(columns>0 && columns%2==0 && rows>0)
            require(left>=RegionBlueprint.MIN_CHUNK && right<=RegionBlueprint.MAX_CHUNK &&
                top>=RegionBlueprint.MIN_DEPTH_CHUNK && bottom<=RegionBlueprint.MAX_DEPTH_CHUNK)
        }
        fun containsChunk(x:Int,y:Int)=x in left..right && y in top..bottom
        fun containsCell(x:Int,y:Int)=containsChunk(Math.floorDiv(x,RegionBlueprint.CHUNK_COLUMNS),
            Math.floorDiv(y,RegionBlueprint.CHUNK_COLUMNS))
    }
    init {
        require(version==VERSION) { "Unsupported world descriptor version: $version" }
        require(blueprintVersion==RegionBlueprint.VERSION) { "Unsupported blueprint version: $blueprintVersion" }
    }
}

object LivingSeed {
    const val MAX_UTF8=256
    enum class Kind { NUMBER, TEXT }
    enum class Error { EMPTY, TOO_LONG, MALFORMED_NUMBER, OUT_OF_RANGE, INVALID_UNICODE }
    sealed interface Parsed {
        data class Value(val seed:Long):Parsed
        data class Invalid(val error:Error):Parsed
    }
    private val domain="vesperwake:living-world:seed:v1\u0000".encodeToByteArray()
    fun parse(input:String,kind:Kind):Parsed {
        if(input.isEmpty()) return Parsed.Invalid(Error.EMPTY)
        if(input.length>MAX_UTF8) return Parsed.Invalid(Error.TOO_LONG)
        if(kind==Kind.NUMBER) {
            val first=if(input[0]=='-' || input[0]=='+') 1 else 0
            if(first==input.length) return Parsed.Invalid(Error.MALFORMED_NUMBER)
            for(i in first until input.length) if(input[i] !in '0'..'9') return Parsed.Invalid(Error.MALFORMED_NUMBER)
            return input.toLongOrNull()?.let{Parsed.Value(it)}?:Parsed.Invalid(Error.OUT_OF_RANGE)
        }
        val bytes=try {
            Charsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(input))
        } catch(_:CharacterCodingException) { return Parsed.Invalid(Error.INVALID_UNICODE) }
        if(bytes.remaining()>MAX_UTF8) return Parsed.Invalid(Error.TOO_LONG)
        val sha=MessageDigest.getInstance("SHA-256")
        sha.update(domain); sha.update(bytes)
        return Parsed.Value(ByteBuffer.wrap(sha.digest()).long)
    }
}
