package com.shamelessabyss.vesperwake;
import java.nio.*;
import java.util.Arrays;
public class AtlasTapCheck {
  static void require(boolean x) { if (!x) throw new AssertionError(); }
  public static void main(String[] ignored) throws Exception {
    Object lease = new Object();
    var clip = new EidolithFieldTerrainSlice.Bounds(12,21,52,26);
    var tap = new EidolithFieldTerrainSlice(lease,9,4,clip);
    tap.arm(0,0,60,30);
    int[] source=new int[64];
    Arrays.fill(source,-1); source[9]=96;
    tap.record(92, -12,-3,180,189,source);
    source[9]=144;
    var snap=tap.seal();
    require(snap!=null && snap.lease==lease && snap.frameSerial==9 && snap.artEpoch==4 && tap.seal()==null);
    var bytes=EidolithAtlasCropPacket.encode(snap);
    require(bytes!=null && bytes.isReadOnly() && bytes.isDirect() && bytes.order()==ByteOrder.LITTLE_ENDIAN);
    require(bytes.remaining()==4*71 && bytes.getInt()==40 && bytes.getInt()==5 && bytes.getInt()==1);
    require(bytes.getInt()==-24 && bytes.getInt()==-24 && bytes.getInt()==168 && bytes.getInt()==168);
    require(bytes.getInt(4*(7+9))==96 && bytes.getInt(4*7)==-1);
    var intersect=new EidolithFieldTerrainSlice(lease,10,4,clip);
    intersect.arm(0,0,60,30);
    intersect.record(1,0,0,30,30,source); intersect.record(2,29,0,50,30,source);
    require(EidolithAtlasCropPacket.encode(intersect.seal())==null);
    var partial=new EidolithFieldTerrainSlice(lease,10,4,clip);
    partial.arm(15,0,60,30); partial.record(92,0,0,30,30,source);
    require(partial.seal()==null);
    var foreign=new EidolithFieldTerrainSlice(lease,10,4,clip);
    Thread t=new Thread(()->{foreign.arm(0,0,60,30);foreign.record(2,0,0,30,30,source);});
    t.start(); t.join(); require(foreign.seal()==null);
    System.out.println("EIDOLITH_ATLAS_PAINTER_TAP_JVM_PASS");
  }
}
