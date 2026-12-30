package com.chemscanner.omniscient.security;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;

public class NearbyReliableTest {
    @Test public void receiptBoundToBatchAndSecret() throws Exception {
        byte[] batch=NearbyFrames.encodeReliable(new byte[]{1,2},new byte[]{3,4});
        byte[] tag=NearbyReceipt.tag("shared-long-secret",batch);
        assertEquals(16,tag.length);assertTrue(NearbyReceipt.matches("shared-long-secret",batch,tag));
        assertFalse(NearbyReceipt.matches("wrong",batch,tag));
        batch[batch.length-1]^=1;assertFalse(NearbyReceipt.matches("shared-long-secret",batch,tag));
        assertFalse(NearbyReceipt.matches("shared-long-secret",batch,new byte[0]));
    }
    @Test public void versionedFramePreservesLegacy() throws Exception {
        byte[] a={1,2},b={3,4};
        assertFalse(NearbyFrames.reliable(NearbyFrames.encode(a,b)));
        byte[] v=NearbyFrames.encodeReliable(a,b);assertTrue(NearbyFrames.reliable(v));
        assertArrayEquals(b,NearbyFrames.decode(v)[1]);
        assertArrayEquals(b,NearbyFrames.decode(NearbyFrames.encode(a,b))[1]);
    }
    @Test public void fileAndVoiceExactOrderedAssembly() throws Exception {
        for(String kind:new String[]{"FILE","VOICE"}){
            byte[] data=new byte[32777];new Random(73).nextBytes(data);
            String id=UUID.randomUUID().toString(),hash=NearbyReceipt.id(data);
            NearbyTransfers rx=new NearbyTransfers();int[] calls={0};
            for(int i=0;i<NearbyTransfers.count(data.length);i++){
                assertTrue(rx.accept("peer",NearbyTransfers.chunk("GLOBAL",id,kind,"audio.m4a",data,i,hash),i,(k,n,d)->{
                    assertEquals(kind,k);assertArrayEquals(data,d);calls[0]++;return true;
                }));
            }
            assertEquals(1,calls[0]);
            assertFalse(rx.accept("peer",NearbyTransfers.chunk("GLOBAL",id,kind,"audio.m4a",data,0,hash),100,(k,n,d)->false));
        }
    }
    @Test public void rejectWrongOrderMetadataAndHash() throws Exception {
        byte[] data=new byte[9000];String id=UUID.randomUUID().toString(),hash=NearbyReceipt.id(data);
        NearbyTransfers rx=new NearbyTransfers();NearbyTransfers.Sink sink=(k,n,d)->{fail("unexpected commit");return false;};
        String a=NearbyTransfers.chunk("GLOBAL",id,"FILE","file.bin",data,0,hash);
        String b=NearbyTransfers.chunk("GLOBAL",id,"FILE","file.bin",data,1,hash);
        assertFalse(rx.accept("peer",b,0,sink));assertTrue(rx.accept("peer",a,1,sink));
        assertFalse(rx.accept("peer",b.replace("file.bin","other.bin"),2,sink));
        assertFalse(rx.accept("other",b,2,sink));assertFalse(rx.accept("peer",a,3,sink));
        data[8999]=1;assertFalse(rx.accept("peer",NearbyTransfers.chunk("GLOBAL",id,"FILE","file.bin",data,1,hash),4,sink));
    }
    @Test public void boundedAndExpiredTransfers() throws Exception {
        NearbyTransfers rx=new NearbyTransfers();byte[] d=new byte[8193];String hash=NearbyReceipt.id(d);
        NearbyTransfers.Sink sink=(k,n,b)->false;
        for(int i=0;i<4;i++)assertTrue(rx.accept("p",NearbyTransfers.chunk("GLOBAL",UUID.randomUUID().toString(),"FILE","f",d,0,hash),0,sink));
        String fifth=NearbyTransfers.chunk("GLOBAL",UUID.randomUUID().toString(),"FILE","f",d,0,hash);
        assertFalse(rx.accept("p",fifth,5,sink));assertTrue(rx.accept("p",fifth,600001,sink));
    }
}
