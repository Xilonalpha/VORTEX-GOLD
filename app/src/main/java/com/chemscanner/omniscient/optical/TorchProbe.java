package com.chemscanner.omniscient.optical;

/** Low-rate visible-light hardware probe, NOT an encrypted messaging protocol.
 * Width-coded pulses retain repeated bits; a CRC-4 detects test errors.
 * Long dark gaps, no rapid strobe. */
public final class TorchProbe {
    public static final int GAP_MS=750, SYNC_MS=800, ZERO_MS=180, ONE_MS=420;
    public static final int MAX_DURATION_MS=SYNC_MS+GAP_MS+8*(ONE_MS+GAP_MS);
    private TorchProbe(){}
    private static int crc4(int value){
        int reg=value<<4;
        for(int i=7;i>=4;i--)if((reg&(1<<i))!=0)reg^=0x13<<(i-4);
        return reg&15;
    }
    public static int[] widths(int nibble){
        if(nibble<0||nibble>15)throw new IllegalArgumentException("4-bit probe");
        int packed=(nibble<<4)|crc4(nibble);
        int[] widths=new int[9];widths[0]=SYNC_MS;
        for(int i=0;i<8;i++)widths[i+1]=(packed&(1<<(7-i)))==0?ZERO_MS:ONE_MS;
        return widths;
    }
    public static final class Receiver{
        private int bits=-1,packed;
        /** Monotonic measured on-width and preceding dark gap. Null until complete valid probe. */
        public Integer pulse(long width,long darkGap){
            if(width>=640&&width<=1050){bits=0;packed=0;return null;}
            if(bits<0)return null;
            if(darkGap<500||darkGap>1100){bits=-1;return null;}
            int b=width>=90&&width<=285?0:width>=320&&width<=560?1:-1;
            if(b<0){bits=-1;return null;}
            packed=(packed<<1)|b;
            if(++bits<8)return null;
            bits=-1;int value=packed>>>4;
            return (packed&15)==crc4(value)?value:null;
        }
    }
}
