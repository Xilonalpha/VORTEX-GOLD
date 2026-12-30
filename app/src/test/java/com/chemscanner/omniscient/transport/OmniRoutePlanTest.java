package com.chemscanner.omniscient.transport;
import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;
public class OmniRoutePlanTest {
    @Test public void onlyGrantedReadyLinks(){
        assertTrue(OmniRoutePlan.candidates(false,true,false,true,false).isEmpty());
        assertTrue(OmniRoutePlan.candidates(true,false,true,false,false).isEmpty());
        assertEquals(Collections.singletonList(OmniRoutePlan.Link.BLE),OmniRoutePlan.candidates(true,false,true,true,false));
        assertEquals(Collections.singletonList(OmniRoutePlan.Link.WIFI_DIRECT),OmniRoutePlan.candidates(true,true,false,true,true));
    }
    @Test public void orderedFallback(){
        assertEquals(Arrays.asList(OmniRoutePlan.Link.WIFI_DIRECT,OmniRoutePlan.Link.BLE),OmniRoutePlan.candidates(true,true,true,true,false));
        assertEquals(Arrays.asList(OmniRoutePlan.Link.BLE,OmniRoutePlan.Link.WIFI_DIRECT),OmniRoutePlan.candidates(true,true,true,true,true));
    }
    @Test public void roundRobinHandlesStalePeers(){
        assertNull(OmniRoutePlan.nextPeer(Collections.emptyList(),"a"));
        assertEquals("a",OmniRoutePlan.nextPeer(Arrays.asList("b","a","a"),null));
        assertEquals("b",OmniRoutePlan.nextPeer(Arrays.asList("a","b"),"a"));
        assertEquals("a",OmniRoutePlan.nextPeer(Arrays.asList("a","b"),"b"));
        assertEquals("a",OmniRoutePlan.nextPeer(Arrays.asList("b","a"),"gone"));
    }
}
