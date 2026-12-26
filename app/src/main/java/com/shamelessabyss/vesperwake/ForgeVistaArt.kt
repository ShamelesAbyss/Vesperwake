// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

internal enum class VistaLayer(val label:String) {
    SURFACE("Surface"), BIOMES("Biomes"), DEPTHS("Depths"), CLIMATE("Climate")
}

/** A pixel illustration of the sampled transect. No world queries or alternate
 * terrain noise. Seeded stippling is confined to the sky and material detail. */
internal class ForgeVistaArt(
    private val map:ForgePreview,
    val layer:VistaLayer,
    val width:Int,
    val height:Int
) {
    private val columns=map.columns
    private val count=columns.size
    private val cut=layer==VistaLayer.DEPTHS
    private val bands=layer==VistaLayer.CLIMATE
    private val seed=(map.seed xor (map.seed ushr 32)).toInt()
    private val top=min(columns.minOf { it.water },map.sea-8)
    private val base=max(columns.maxOf { it.surface },map.sea+8)
    private val high=height*(if(cut)19 else 36)/100
    private val low=height*(if(cut)47 else 81)/100
    private val bottom=height-6
    private val sunX=lightPosition()
    private val radius=height/(if(cut)11 else 8)
    private val sunY=high-radius/3
    val pixels=IntArray(width*height)

    private class Region(val name:String,val light:Int,val roots:Int,val foliage:Int)
    private companion object {
        // Preserve the complete Habitat ordinal table. A changed shoreline
        // can expose a different stratum even in the same climate.
        val paints=arrayOf(
            Region("Astral Frontier",0xe1dbff,0x484469,0xaaa2eb),
            Region("Cloudgardens",0xffdfef,0x8d719d,0xbaa8e0),
            Region("Zephyr Isles",0xb6fbe8,0x495997,0x3ea4bc),
            Region("Empyrean Cities",0xffdb86,0x905981,0xbc9762),
            Region("Thunderwreath",0xe1abff,0x42306a,0x9156ef),
            Region("Auroral Sea",0x8dffed,0x42659b,0x37897d),
            Region("Dreadtide",0xbbafff,0x533774,0x71629a),
            Region("Lanternfen",0xb1e38e,0x376360,0x429e82),
            Region("Vitrial Steppe",0xf9a5c2,0x844b74,0xc76591),
            Region("Sunscar",0xffd987,0xb95b43,0xd6814c),
            Region("Rimepeak",0xe1faff,0x5d78ac,0x83bdea),
            Region("Windgrass",0xd9ef8e,0x6e794c,0x75ad62),
            Region("Cloudpine",0x92ecdb,0x39526c,0x2e938a),
            Region("Rootlands",0xf4bc81,0x76414d,0xa2614f),
            Region("Sporewood",0xc8c0ff,0x753e93,0xb96cb2),
            Region("Crystal Vault",0x9ee9ff,0x5e468c,0x56b4c9),
            Region("Hollow Deeps",0x8d96cf,0x383257,0x6a77aa),
            Region("Buried Ages",0xc9b476,0x625263,0x92814e),
            Region("Abyssal Crust",0xff9063,0x713d4f,0xce6448),
            Region("Infernum",0xffb258,0x892040,0xf36146)
        )
        fun paint(c:ForgeColumn)=paints[c.habitat]
        fun blend(a:Int,b:Int,weight:Int):Int {
            val k=weight.coerceIn(0,256)
            val rb=((a and 0xff00ff)*(256-k)+(b and 0xff00ff)*k) ushr 8
            val g=((a and 0x00ff00)*(256-k)+(b and 0x00ff00)*k) ushr 8
            return (rb and 0xff00ff) or (g and 0x00ff00)
        }
    }
    fun region(i:Int)=paint(columns[i]).name
    fun x(i:Int)=(i*2+1)*width/(2*count)
    private fun row(y:Int)=high+(y-top)*(low-high)/(base-top)
    fun surface(i:Int)=row(columns[i].surface)
    fun water(i:Int)=row(columns[i].water)
    private fun lightPosition():Int {
        // Keep the pair of moons legible when a high ridge fills the frame.
        val desired=count*(24+grain(11,8)%53)/100
        val index=(count/6..count*5/6).maxByOrNull {
            min(height/2,water(it))-abs(it-desired)*height/count
        } ?: desired
        return x(index)
    }
    private fun grain(x:Int,y:Int):Int {
        val v=seed xor (x*0x4f1bbcdc) xor (y*0x24d8196d)
        val z=(v xor (v ushr 15))*0x45d9f3b
        return (z xor (z ushr 16)) and Int.MAX_VALUE
    }
    private fun dot(x:Int,y:Int,color:Int) {
        if(x in 0 until width && y in 0 until height) pixels[y*width+x]=color or -0x1000000
    }
    private fun line(left:Int,right:Int,y:Int,color:Int) {
        if(y !in 0 until height)return
        val l=left.coerceAtLeast(0)
        val r=right.coerceAtMost(width-1)
        if(l<=r)pixels.fill(color or -0x1000000,y*width+l,y*width+r+1)
    }
    private fun shine(x:Int,y:Int,tint:Int,weight:Int) {
        if(x in 0 until width && y in 0 until height)
            dot(x,y,blend(pixels[y*width+x],tint,weight))
    }

    private fun heavens() {
        val cool=columns.sumOf { it.moisture }/(count*16)
        val dawn=blend(0xff9178,0x89d9ff,cool)
        val horizon=blend(0xffca84,0xff98ba,cool)
        for(y in 0 until height) {
            val p=256*y/low
            val color=when {
                p<65 -> blend(0x120f30,0x523b78,p*4)
                p<108 -> blend(0x523b78,dawn,(p-65)*6)
                else -> blend(dawn,horizon,(p-108)*3)
            }
            line(0,width-1,y,color)
        }
        // Rings of warm light behind the two moons.
        val outer=radius*4
        for(y in max(0,sunY-outer)..min(height-1,sunY+outer))
            for(x in max(0,sunX-outer)..min(width-1,sunX+outer)) {
                val dx=x-sunX
                val dy=y-sunY
                val r2=dx*dx+dy*dy
                if(r2>outer*outer)continue
                val fade=outer-sqrt(r2.toDouble()).toInt()
                shine(x,y,0xffbd77,fade*fade*200/(outer*outer))
            }
        for(i in 0 until width/3) {
            val x=grain(i,22)%width
            val y=grain(i,19)%high
            shine(x,y,0xffefd5,40+grain(x,y)%150)
            if(i%19==0) {
                for(d in -2..2) shine(x,y+d,0xffdea5,220-abs(d)*85)
                for(d in -1..1) shine(x+d,y,0xfff5c8,210-abs(d)*109)
            }
        }
        for(dy in -radius..radius) {
            val r=sqrt((radius*radius-dy*dy).toDouble()).toInt()
            val tone=blend(0xfffee4,0xffad5f,(radius+dy)*116/radius)
            line(sunX-r,sunX+r,sunY+dy,tone)
            dot(sunX-r,sunY+dy,0xffedb0)
            dot(sunX+r,sunY+dy,0xffe8a2)
            if(dy<0 && r>5 && dy%4==0) line(sunX-r+3,sunX-r+5,sunY+dy,0xffedc0)
        }
        // A thin inclined orbit, broken where it passes behind the sun.
        val orbit=radius*2
        for(dx in -orbit..orbit) {
            val y=sqrt((orbit*orbit-dx*dx).toDouble()).toInt()/7
            if(abs(dx)>radius) shine(sunX+dx,sunY-dx/3-y,0xffdda8,145)
            shine(sunX+dx,sunY-dx/3+y,0xffdc92,211)
        }
        val satellite=sunX+orbit-3
        val altitude=sunY-orbit/3+1
        for(i in -2..2)line(satellite-2+abs(i),satellite+2-abs(i),altitude+i,0xffeab2)
        dot(satellite,altitude,0xfffdeb)
        for(i in 0 until width/11) {
            val x=grain(i,9)%width
            val y=high/2+grain(i,5)%max(1,high)
            val len=5+grain(i,7)%31
            for(k in 0..len) {
                shine(x+k,y,0xffdbbe,65)
                if(k in len/3..len*2/3) shine(x+k,y-1,0xffd8bc,51)
                if(k in 4..len/2)shine(x+k-2,y+1,0x603775,35)
            }
        }
    }

    // The hazy relief is a softened echo of this very same elevation profile.
    private fun distance() {
        for(pass in 0..1) for(i in columns.indices) {
            var ridge=0
            val n=if(pass==0)4 else 1
            for(k in -n..n)ridge+=water((i+k).coerceIn(columns.indices))
            ridge=ridge/(2*n+1)-height/(if(pass==0)6 else 12)
            val tint=if(pass==0)0x835988 else 0x4d456e
            for(px in i*width/count until (i+1)*width/count) {
                for(y in ridge..low)shine(px,y,tint,175-min(100,(y-ridge)*4))
            }
        }
    }

    private fun tree(i:Int,x:Int,y:Int,scale:Int,back:Boolean) {
        val c=columns[i]
        val scheme=paint(c)
        val tint=if(back)blend(scheme.foliage,0x4e4262,161) else scheme.foliage
        val shade=blend(tint,0x17182e,151)
        val glow=blend(tint,scheme.light,if(back)47 else 162)
        val tip=y-scale
        for(k in tip..y) {
            dot(x,k,0x34253e)
            if(scale>=11 && !back && (k-tip)%5!=3)dot(x-1,k,0x7f5162)
        }
        if(c.habitat==10 || c.habitat==12) {
            for(k in 0..scale*3/4) {
                val w=(k+1)/5+if(k%4==3)1 else 0
                line(x-w,x+w,tip+k,if(k%4==0)shade else tint)
                if(k%4!=0)dot(x-w,tip+k,glow)
            }
            dot(x,tip,glow)
        } else {
            val w=max(1,scale/3)
            val flat=c.habitat==8 || c.habitat==9
            val leaf=if(flat)max(2,scale/4) else w
            if(flat) {
                for(j in 1..w/2) {
                    dot(x-j,tip+leaf+w/2-j,0x4b3045)
                    dot(x+j,tip+leaf+w/2-j,0x4b3045)
                }
            }
            for(k in 0..leaf) {
                val r=w-abs(leaf-2*k)/2
                line(x-r,x+r,tip+k,if(k==0)glow else if(k==leaf)shade else tint)
                dot(x-r,tip+k,glow)
                if(k<leaf && r>1) {
                    dot(x-r+grain(x,k)%r,tip+k,glow)
                    dot(x+grain(y,k)%r,tip+k,shade)
                }
                if(c.habitat==7 && k==leaf) {
                    for(j in 1..scale/3)dot(x+r,tip+k+j,shade)
                }
            }
            if(flat && !back && scale>=9) {
                dot(x+w-1,tip+leaf+1,0xb96667)
                dot(x+w-1,tip+leaf+2,0xffcb79)
            }
        }
    }

    private fun skyline() {
        // At continental scales most slices can intersect Aetherstone.
        // Space the symbols while keeping each on a real sampled column.
        // Inspection still reports the full set, including hidden symbols.
        var next=0
        for(back in listOf(true,false)) for(i in columns.indices) {
            val c=columns[i]
            if(!back && c.sky>=0 && i>=next && abs(x(i)-sunX)>radius+8) {
                val y=(7+c.sky*(high-11)/max(1,c.surface)).coerceIn(7,high-2)
                val span=if(cut)3 else 4+grain(i,31)%4
                for(dx in -span..span) {
                    val len=(span-abs(dx))*2/3+grain(i,dx)%2+1
                    for(k in 0..len)dot(x(i)+dx,y+k,when(k) {
                        0 -> blend(paint(c).light,0x93dfed,112)
                        1 -> paint(c).roots
                        else -> if(dx<0)0x724f87 else 0x34274e
                    })
                    if(dx==0 && grain(i,3)%3==0)dot(x(i),y+len+2,0xffca93)
                }
                if(!cut) {
                    dot(x(i)-1,y-1,0x80add7)
                    dot(x(i),y-1,0xeba4de)
                    dot(x(i),y-2,0xffdcaa)
                }
                next=i+7+grain(i,14)%7
            }
            if(c.canopy<=0 || c.water<c.surface)continue
            val slots=if(back)2 else 1
            for(n in 0 until slots) {
                val h=grain(i,if(back)13+n else 16)
                if(h%5>=c.canopy)continue
                val size=(height*(7+h%7)/(if(back)85 else 128)).coerceIn(4,24)
                tree(i,x(i)+n,surface(i),size,back)
            }
        }
    }

    private fun country() {
        for(i in columns.indices) {
            val c=columns[i]
            val p=paint(c)
            val shore=surface(i)
            val tide=if(c.water<c.surface) min(shore-1,water(i)) else shore
            val lip=if(c.habitat==10)3 else 1
            val slope=surface(max(0,i-1))-shore
            for(px in i*width/count until (i+1)*width/count) {
                for(y in tide until shore) {
                    val glint=abs(px-sunX)<radius+(y-tide)/2 && grain(px/6,y)%5<2
                    val deep=if(c.habitat==6)0x2c254d else 0x1d4169
                    val sea=blend(0x41b9ca,deep,(y-tide)*13)
                    dot(px,y,when {
                        y==tide -> if(glint)0xffffbe else 0x9af5e6
                        glint -> blend(sea,0xffd88a,119)
                        grain(px/5,y)%11==0 -> blend(sea,0x73e7ef,79)
                        else -> sea
                    })
                }
                for(y in shore until height) {
                    val k=y-shore
                    val g=grain(px/3,y/2)
                    val sediment=if((y+grain(i/4,1)%3)%8==0)22 else 0
                    val bed=blend(p.roots,0x564578,min(196,k*7))
                    val rock=blend(bed,0x110f24,47+min(180,k*255/max(1,bottom-shore))+sediment+g%25)
                    val span=max(1,bottom-shore-lip-2)
                    val level=(k-lip-2)*16
                    val depth=(level/span).coerceIn(0,15)
                    val open=cut && y<bottom && (c.caves and (1 shl depth))!=0
                    dot(px,y,when {
                        k<lip -> if(tide<shore)blend(p.roots,0x588aaa,120) else p.light
                        k<lip+2 -> if(slope>0)blend(p.roots,p.light,96) else p.roots
                        open -> when {
                            level%span<16 && (depth==0 || c.caves and (1 shl (depth-1))==0) -> 0x382d58
                            else -> 0x090922
                        }
                        cut && g%17==0 -> blend(rock,0xc487aa,32)
                        else -> rock
                    })
                }
                if(layer==VistaLayer.BIOMES) {
                    for(y in height-10 until height-4)dot(px,y,p.light)
                } else if(bands) {
                    for(y in height-16 until height-10)dot(px,y,blend(0x8fd1ff,0xff9450,c.heat/16))
                    for(y in height-9 until height-3)dot(px,y,blend(0xf6c280,0x48cad9,c.moisture/16))
                }
            }
        }
    }
    fun draw():IntArray {
        heavens()
        distance()
        skyline()
        country()
        return pixels
    }
}
