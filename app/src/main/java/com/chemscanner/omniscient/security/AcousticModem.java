package com.chemscanner.omniscient.security;

import java.util.Arrays;
import java.util.function.Consumer;

/** Audible 4-FSK: 48 kHz mono PCM, 1 ms symbols, 2 kb/s raw. 
 * Each independently synchronized frame has a length; PhysicalFrames verifies its integrity. */
public final class AcousticModem {
    public static final int RATE=48000, S=48, GUARD=480;
    private static final int[] PRE={0,3,1,2,0,2,3,0,1,3,2,1,0,3,2,0,1,2,3,1,0,2,1,3};
    private static final double[][] COS=new double[4][S], SIN=new double[4][S];
    static {
        for(int i=0;i<4;i++)for(int j=0;j<S;j++){
            double a=2*Math.PI*(3+2*i)*j/S; COS[i][j]=Math.cos(a);SIN[i][j]=Math.sin(a);
        }
    }
    private AcousticModem(){}
    private static void symbol(short[] p,int offset,int value){
        for(int i=0;i<S;i++)p[offset+i]=(short)Math.round(7000*SIN[value][i]);
    }
    public static short[] encode(byte[] frame){
        if(frame.length<1||frame.length>PhysicalFrames.MAX_FRAME)throw new IllegalArgumentException("frame");
        byte[] bytes=new byte[frame.length+2];bytes[0]=(byte)(frame.length>>>8);bytes[1]=(byte)frame.length;
        System.arraycopy(frame,0,bytes,2,frame.length);
        short[] pcm=new short[GUARD*2+(PRE.length+bytes.length*4)*S];
        int p=GUARD;
        for(int v:PRE){symbol(pcm,p,v);p+=S;}
        for(byte v:bytes)for(int shift=6;shift>=0;shift-=2){symbol(pcm,p,(v>>>shift)&3);p+=S;}
        return pcm;
    }
    private static int detect(short[] x,int offset){
        double max=0,second=0,energy=0;int best=-1;
        for(int j=0;j<S;j++)energy+=(double)x[offset+j]*x[offset+j];
        if(energy<S*100*100)return -1;
        for(int i=0;i<4;i++){
            double c=0,s=0;
            for(int j=0;j<S;j++){c+=x[offset+j]*COS[i][j];s+=x[offset+j]*SIN[i][j];}
            double v=c*c+s*s;
            if(v>max){second=max;max=v;best=i;}else if(v>second)second=v;
        }
        return max>second*1.5 && max>energy*S*.14?best:-1;
    }
    public static final class Decoder {
        private static final int CAP=(PRE.length+4*(PhysicalFrames.MAX_FRAME+2))*S+GUARD*2;
        private final short[] buf=new short[CAP+8192];
        private int size=0,scan=0,candidate=-1,expected=-1;
        private final Consumer<byte[]> sink;
        public Decoder(Consumer<byte[]> sink){this.sink=sink;}
        private int readByte(int p){
            int v=0;
            for(int j=0;j<4;j++){int z=detect(buf,p+j*S);if(z<0)return -1;v=(v<<2)|z;}
            return v;
        }
        private void discard(int n){System.arraycopy(buf,n,buf,0,size-n);size-=n;scan=0;candidate=-1;expected=-1;}
        public void push(short[] x,int n){
            if(n<0||n>x.length)throw new IllegalArgumentException();
            int pos=0;
            while(pos<n){
                int take=Math.min(n-pos,buf.length-size);
                if(take==0){discard(Math.max(1,size-PRE.length*S));continue;}
                System.arraycopy(x,pos,buf,size,take);size+=take;pos+=take;
                parse();
            }
        }
        private void parse(){
            while(true){
                if(candidate<0){
                    while(scan+PRE.length*S<=size){
                        if(detect(buf,scan)==PRE[0]){
                            boolean ok=true;
                            for(int i=1;i<PRE.length;i++)if(detect(buf,scan+i*S)!=PRE[i]){ok=false;break;}
                            if(ok){candidate=scan;break;}
                        }
                        scan+=8;
                    }
                    if(candidate<0){if(scan>0)discard(scan);return;}
                }
                int start=candidate+PRE.length*S;
                if(size<start+8*S)return;
                if(expected<0){
                    int a=readByte(start),b=readByte(start+4*S);
                    expected=(a<0||b<0)?-1:(a<<8)|b;
                    if(expected<1||expected>PhysicalFrames.MAX_FRAME){discard(candidate+8);continue;}
                }
                int end=start+(expected+2)*4*S;
                if(size<end)return;
                byte[] frame=new byte[expected];boolean ok=true;
                for(int i=0;i<expected;i++){int v=readByte(start+(i+2)*4*S);if(v<0){ok=false;break;}frame[i]=(byte)v;}
                if(ok){discard(end);sink.accept(frame);}else discard(candidate+8);
            }
        }
    }
}
