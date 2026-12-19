// SPDX-License-Identifier: Apache-2.0
package com.shamelessabyss.vesperwake;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Owner-thread snapshot of the playing Field's canonical terrain source. This
 * is observational: no render suppression, buffer lease, or presentation proof.
 */
final class EidolithFieldTerrainSlice {
    static final int MAX_WIDTH=192, MAX_HEIGHT=128, MAX_CHUNKS=16, DESCRIPTORS=64;

    static final class Bounds {
        final int left,top,right,bottom;
        Bounds(int left,int top,int right,int bottom) {
            this.left=left; this.top=top; this.right=right; this.bottom=bottom;
        }
        boolean valid() { return left<right&&top<bottom; }
        boolean contains(Bounds b) {
            return b.valid()&&left<=b.left&&top<=b.top&&right>=b.right&&bottom>=b.bottom;
        }
        boolean overlaps(Bounds b) {
            return valid()&&b.valid()&&left<b.right&&b.left<right&&top<b.bottom&&b.top<bottom;
        }
    }
    static final class Chunk {
        final long key;
        final Bounds destination;
        private final int[] descriptors;
        Chunk(long key, Bounds destination, int[] source) {
            this.key=key; this.destination=destination; descriptors=source.clone();
        }
        int descriptor(int index) { return descriptors[index]; }
    }
    static final class Snapshot {
        final Object lease; // Opaque reference; checked by the Field, not JNI.
        final long frameSerial, artEpoch;
        final Bounds crop;
        final List<Chunk> chunks;
        Snapshot(EidolithFieldTerrainSlice builder) {
            lease=builder.lease; frameSerial=builder.frameSerial; artEpoch=builder.artEpoch;
            crop=builder.crop; chunks=Collections.unmodifiableList(new ArrayList<>(builder.chunks));
        }
    }

    private final Thread owner=Thread.currentThread();
    private final Object lease;
    private final long frameSerial,artEpoch;
    private final Bounds crop;
    private final ArrayList<Chunk> chunks=new ArrayList<>(MAX_CHUNKS);
    private boolean armed,failed,sealed;
    EidolithFieldTerrainSlice(Object lease,long frameSerial,long artEpoch,Bounds crop) {
        this.lease=lease; this.frameSerial=frameSerial; this.artEpoch=artEpoch; this.crop=crop;
        failed=lease==null||frameSerial<=0||artEpoch<=0||crop==null||!crop.valid()||
            (long)crop.right-crop.left>MAX_WIDTH||(long)crop.bottom-crop.top>MAX_HEIGHT;
    }
    void arm(int left,int top,int right,int bottom) {
        if(Thread.currentThread()!=owner||failed||sealed) return;
        if(armed||!new Bounds(left,top,right,bottom).contains(crop)) { failed=true; return; }
        armed=true;
    }
    void record(long key,int left,int top,int right,int bottom,int[] descriptor) {
        if(Thread.currentThread()!=owner||failed||sealed||!armed) return;
        Bounds dst=new Bounds(left,top,right,bottom);
        if(!crop.overlaps(dst)) return;
        if(descriptor==null||descriptor.length!=DESCRIPTORS||chunks.size()==MAX_CHUNKS) {
            failed=true; return;
        }
        for(Chunk chunk:chunks) if(chunk.key==key) { failed=true; return; }
        chunks.add(new Chunk(key,dst,descriptor));
    }
    Snapshot seal() {
        if(Thread.currentThread()!=owner||failed||sealed||!armed||chunks.isEmpty()) return null;
        sealed=true;
        return new Snapshot(this);
    }
}
