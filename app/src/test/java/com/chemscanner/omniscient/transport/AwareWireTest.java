package com.chemscanner.omniscient.transport;
import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.util.Arrays;

public class AwareWireTest {
    private static final String ROOM="GRP_test", KEY="test-only-high-entropy-example-1234";
    @Test public void domainAndRoomSeparation(){
        assertEquals(AwareWire.service(ROOM,KEY),AwareWire.service(ROOM,KEY));
        assertNotEquals(AwareWire.service(ROOM,KEY),AwareWire.service("other",KEY));
        assertNotEquals(AwareWire.psk(ROOM,KEY),AwareWire.psk(ROOM,"other-secret"));
        assertEquals(62,AwareWire.psk(ROOM,KEY).length());
        assertTrue(AwareWire.service(ROOM,KEY).matches("[a-z0-9-]+"));
    }
    @Test public void requestReplyAuthentication(){
        byte[] a=AwareWire.request(ROOM,KEY), b=AwareWire.request(ROOM,KEY);
        assertFalse(Arrays.equals(a,b));
        assertTrue(AwareWire.validRequest(ROOM,KEY,a));
        assertFalse(AwareWire.validRequest("other",KEY,a));
        assertFalse(AwareWire.validRequest(ROOM,"other",a));
        byte[] reply=AwareWire.reply(ROOM,KEY,a);
        assertTrue(AwareWire.validReply(ROOM,KEY,a,reply));
        assertFalse(AwareWire.validReply(ROOM,KEY,b,reply));
        assertFalse(AwareWire.validRequest(ROOM,KEY,reply));
        reply[31]^=1;
        assertFalse(AwareWire.validReply(ROOM,KEY,a,reply));
        assertFalse(AwareWire.validRequest(ROOM,KEY,new byte[31]));
    }
    @Test public void framingBounds()throws Exception{
        byte[] data=new byte[4096];new java.util.Random(123).nextBytes(data);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        AwareWire.write(new DataOutputStream(bytes),data,4096);
        assertArrayEquals(data,AwareWire.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),4096));
        for(int n:new int[]{-1,0,4097,Integer.MAX_VALUE}){
            ByteArrayOutputStream bad=new ByteArrayOutputStream();new DataOutputStream(bad).writeInt(n);
            try{AwareWire.read(new DataInputStream(new ByteArrayInputStream(bad.toByteArray())),4096);fail("length accepted");}catch(IOException expected){}
        }
        try{AwareWire.read(new DataInputStream(new ByteArrayInputStream(Arrays.copyOf(bytes.toByteArray(),20))),4096);fail("truncated");}catch(EOFException expected){}
        try{AwareWire.write(new DataOutputStream(new ByteArrayOutputStream()),data,4095);fail("oversized");}catch(IOException expected){}
    }
    @Test public void automaticCandidatesPreserveExistingPriority(){
        assertEquals(Arrays.asList(OmniRoutePlan.Link.WIFI_DIRECT,OmniRoutePlan.Link.BLE,OmniRoutePlan.Link.WIFI_AWARE),OmniRoutePlan.candidates(true,true,true,true,false,true,true));
        assertEquals(Arrays.asList(OmniRoutePlan.Link.WIFI_AWARE),OmniRoutePlan.candidates(false,false,false,false,false,true,true));
        assertTrue(OmniRoutePlan.candidates(false,false,false,false,false,false,true).isEmpty());
        assertEquals(Arrays.asList(OmniRoutePlan.Link.BLE,OmniRoutePlan.Link.WIFI_DIRECT,OmniRoutePlan.Link.WIFI_AWARE),OmniRoutePlan.candidates(true,true,true,true,true,true,true));
    }
}
