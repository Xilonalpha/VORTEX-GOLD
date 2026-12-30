package com.chemscanner.omniscient.security;

import org.junit.Test;
import java.security.SecureRandom;
import java.util.Arrays;
import static org.junit.Assert.*;

public class OriginalOmegaCodecTest {
    @Test public void actualOriginalShuffleReversible() {
        SecureRandom random=new SecureRandom(); byte[] payload=new byte[16384], key=new byte[32];random.nextBytes(payload);random.nextBytes(key);
        byte[] transformed=OriginalOmegaCodec.shuffle(payload,key,false);
        assertFalse(Arrays.equals(payload,transformed));
        assertArrayEquals(payload,OriginalOmegaCodec.shuffle(transformed,key,true));
    }
    @Test public void paddingExactAndRandom() {
        byte[] raw=new byte[]{0x53,0x01,0x02};SecureRandom random=new SecureRandom();
        byte[] a=OriginalOmegaCodec.pad(raw,8192,random),b=OriginalOmegaCodec.pad(raw,8192,random);
        assertEquals(8192,a.length);assertFalse(Arrays.equals(a,b));
        assertArrayEquals(raw,OriginalOmegaCodec.unpad(a));assertArrayEquals(raw,OriginalOmegaCodec.unpad(b));
    }
    @Test(expected=IllegalArgumentException.class) public void rejectsMalformedLength() {
        OriginalOmegaCodec.unpad(new byte[]{127,127,127,127,0});
    }
}
