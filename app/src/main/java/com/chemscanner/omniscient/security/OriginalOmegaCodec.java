package com.chemscanner.omniscient.security;

import java.security.SecureRandom;
import java.util.Arrays;
import java.nio.ByteBuffer;

/** Original GOLD RomanianShuffler and length-prefixed padding, with corrected random fill. */
public final class OriginalOmegaCodec {
    private OriginalOmegaCodec() {}
    public static byte[] shuffle(byte[] input, byte[] entropy, boolean inverse) {
        if (entropy.length == 0) throw new IllegalArgumentException("No entropy");
        byte[] result=input.clone();
        for(int i=0;i<result.length;i++) {
            int k=entropy[i%entropy.length]&255, b=result[i]&255, shift=(k+i)&7;
            if(!inverse) {b^=k; b=((b<<shift)|(b>>>(8-shift)))&255;}
            else {b=((b>>>shift)|(b<<(8-shift)))&255; b^=k;}
            result[i]=(byte)b;
        }
        return result;
    }
    public static byte[] pad(byte[] input, int minimum, SecureRandom random) {
        if(input.length<1 || input.length>WireGuard.MAX_FRAME-4 || minimum<4 || minimum>WireGuard.MAX_FRAME) throw new IllegalArgumentException("Invalid length");
        byte[] result=new byte[Math.max(minimum,input.length+4)];
        random.nextBytes(result);
        ByteBuffer.wrap(result).putInt(input.length).put(input);
        return result;
    }
    public static byte[] unpad(byte[] input) {
        if(input.length<5 || input.length>WireGuard.MAX_FRAME) throw new IllegalArgumentException("Invalid padding");
        int length=ByteBuffer.wrap(input).getInt();
        if(length<1 || length>input.length-4) throw new IllegalArgumentException("Invalid padding");
        return Arrays.copyOfRange(input,4,4+length);
    }
}
