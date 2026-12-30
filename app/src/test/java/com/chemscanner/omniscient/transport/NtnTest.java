package com.chemscanner.omniscient.transport;
import com.chemscanner.omniscient.security.NearbyReceipt;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Arrays;
import java.io.IOException;
import java.security.SecureRandom;
public class NtnTest {
    @Test public void actualSatelliteAndCandidateAreDistinct(){
        assertEquals(NtnPolicy.Kind.SATELLITE,NtnPolicy.classify(true,true,true,true,true,false));
        assertEquals(NtnPolicy.Kind.CONSTRAINED_CELLULAR,NtnPolicy.classify(true,false,true,true,true,false));
        assertEquals(NtnPolicy.Kind.INTERNET,NtnPolicy.classify(true,false,true,false,false,true));
        assertEquals(NtnPolicy.Kind.NONE,NtnPolicy.classify(false,true,true,true,true,false));
        assertEquals(NtnPolicy.Kind.NONE,NtnPolicy.classify(true,false,false,true,true,true));
    }
    @Test public void noImplicitCostOrFallback(){
        for(NtnPolicy.Kind k:NtnPolicy.Kind.values()){
            assertFalse(NtnPolicy.allowed(k,true,false,true,false));
            assertFalse(NtnPolicy.allowed(k,true,true,false,false));
        }
        assertTrue(NtnPolicy.allowed(NtnPolicy.Kind.SATELLITE,true,true,true,false));
        assertFalse(NtnPolicy.allowed(NtnPolicy.Kind.INTERNET,true,true,true,true));
        assertFalse(NtnPolicy.allowed(NtnPolicy.Kind.SATELLITE,false,true,true,true));
        assertTrue(NtnPolicy.allowed(NtnPolicy.Kind.CONSTRAINED_CELLULAR,true,false,false,true));
    }
    @Test public void compressionAndReceiptBoundToExactBatch()throws Exception{
        byte[] ciphertext=new byte[42000];new SecureRandom().nextBytes(ciphertext);
        byte[] record=NtnWire.data(ciphertext);
        assertArrayEquals(ciphertext,NtnWire.decode(record));
        String secret="test-only-strong-random-secret";
        byte[] ack=NtnWire.ack(ciphertext,NearbyReceipt.tag(secret,ciphertext));
        assertArrayEquals(NearbyReceipt.tag(secret,ciphertext),NtnWire.verifiedAck(secret,ciphertext,ack));
        ciphertext[0]^=1;assertNull(NtnWire.verifiedAck(secret,ciphertext,ack));ciphertext[0]^=1;
        ack[50]^=1;assertNull(NtnWire.verifiedAck(secret,ciphertext,ack));
    }
    @Test public void compressionRejectsBadAndOversize()throws Exception{
        try{NtnWire.data(new byte[NtnWire.MAX+1]);fail();}catch(IOException expected){}
        try{NtnWire.decode(new byte[]{1,2,3,4});fail();}catch(IOException expected){}
        java.io.ByteArrayOutputStream b=new java.io.ByteArrayOutputStream();
        b.write(0x4e);b.write(0x37);b.write(1);
        try(java.util.zip.GZIPOutputStream z=new java.util.zip.GZIPOutputStream(b)){z.write(new byte[NtnWire.MAX+1]);}
        try{NtnWire.decode(b.toByteArray());fail();}catch(IOException expected){}
    }
    @Test public void expiryAndRoomIsolation()throws Exception{
        long now=12345678L;
        assertTrue(NtnPolicy.fresh(now,now));assertFalse(NtnPolicy.fresh(now,now+NtnPolicy.TTL_MS));assertFalse(NtnPolicy.fresh(now,now-1));
        String s="test-only-strong-random-secret";
        assertNotEquals(NtnWire.topic("GLOBAL",s),NtnWire.topic("GRP_test",s));
        assertNotEquals(NtnWire.topic("GLOBAL",s),NtnWire.topic("GLOBAL",s+"X"));
        try{NtnWire.topic("GLOBAL","1234");fail();}catch(IllegalArgumentException expected){}
    }
}
