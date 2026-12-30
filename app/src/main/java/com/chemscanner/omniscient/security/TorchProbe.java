package com.chemscanner.omniscient.security;

/** Manchester-coded short optical diagnostic, deliberately not a PQ message transport. */
public final class TorchProbe {
    public static final int CHIPS=64;
    private static int crc(int a,int b,int c){
        int crc=0;
        for(int v:new int[]{a,b,c}){crc^=v;for(int i=0;i<8;i++)crc=((crc<<1)^((crc&128)!=0?7:0))&255;}
        return crc;
    }
    public static boolean[] encode(int code){
        if(code<0||code>65535)throw new IllegalArgumentException();
        int[] bytes={0xA6,code>>>8,code&255,crc(0xA6,code>>>8,code&255)};
        boolean[] out=new boolean[CHIPS];int j=0;
        for(int b:bytes)for(int i=7;i>=0;i--){boolean bit=(b&(1<<i))!=0;out[j++]=bit;out[j++]=!bit;}
        return out;
    }
    public static int decode(boolean[] chips){
        if(chips.length!=CHIPS)return -1;
        int x=0;
        for(int i=0;i<CHIPS;i+=2){if(chips[i]==chips[i+1])return -1;x=(x<<1)|(chips[i]?1:0);}
        int a=x>>>24,b=(x>>>16)&255,c=(x>>>8)&255;
        return a==0xA6&&(x&255)==crc(a,b,c)?(b<<8)|c:-1;
    }
}
