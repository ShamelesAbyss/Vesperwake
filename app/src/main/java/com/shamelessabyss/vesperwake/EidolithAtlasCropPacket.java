// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Exact descriptor input for eidolith_atlas_crop.comp; no managed Vulkan handles. */
final class EidolithAtlasCropPacket {
    static ByteBuffer encode(EidolithFieldTerrainSlice.Snapshot frame) {
        if(frame==null||frame.chunks.size()>16) return null;
        final EidolithFieldTerrainSlice.Bounds crop=frame.crop;
        final long width=(long)crop.right-crop.left,height=(long)crop.bottom-crop.top;
        if(width<1||width>192||height<1||height>128) return null;
        ByteBuffer b=ByteBuffer.allocateDirect(4*(3+68*frame.chunks.size())).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt((int)width).putInt((int)height).putInt(frame.chunks.size());
        for(int i=0;i<frame.chunks.size();i++) {
            final EidolithFieldTerrainSlice.Chunk c=frame.chunks.get(i);
            final EidolithFieldTerrainSlice.Bounds r=c.destination;
            if(!crop.overlaps(r)) return null;
            for(int j=0;j<i;j++) if(r.overlaps(frame.chunks.get(j).destination)) return null;
            final long l=(long)r.left-crop.left,t=(long)r.top-crop.top;
            final long x=(long)r.right-crop.left,y=(long)r.bottom-crop.top;
            if(l< -32768||t< -32768||x>32768||y>32768||l>=x||t>=y) return null;
            b.putInt((int)l).putInt((int)t).putInt((int)x).putInt((int)y);
            for(int k=0;k<64;k++) {
                final int id=c.descriptor(k);
                if(id< -1||id>=240) return null;
                b.putInt(id);
            }
        }
        b.flip();
        return b.asReadOnlyBuffer().order(ByteOrder.LITTLE_ENDIAN);
    }
}
