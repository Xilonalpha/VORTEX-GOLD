package com.chemscanner.omniscient.transport;
import org.junit.Test;
import static org.junit.Assert.*;
public class RadioRetryTest {
    @Test public void busyRetriesAreBoundedAndIncreasing() {
        long total=0;
        for(int i=0;i<4;i++){ long delay=RadioRetry.delayMillis(2,2,i);assertEquals(700L*(i+1),delay);total+=delay; }
        assertEquals(7000L,total);
        assertEquals(-1L,RadioRetry.delayMillis(2,2,4));
        assertEquals(-1L,RadioRetry.delayMillis(2,2,-1));
    }
    @Test public void otherErrorsAreNotRetriedAsBusy() {
        for(int code:new int[]{-1,0,1,3,99})assertEquals(-1L,RadioRetry.delayMillis(code,2,0));
    }
}
