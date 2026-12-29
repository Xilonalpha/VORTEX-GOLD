package com.chemscanner.omniscient.transport;

import java.util.Arrays;
import java.util.function.Consumer;

/** 4-FSK audible PCM modem. 48 kHz, 600 symbols/s, 1200 raw bits/s.
 * Each frame has independent sync and CRC; no claim of ultrasonic steganography. */
public final class AcousticModem {
    public static final int RATE=48000, SYMBOL=80, GAP=3840;
    private static final int[] TONES={1800,2400,3000,3600};
    private static final int[] SYNC={0,3,1,2,3,0,2,1,3,2,0,1,1,3,0,2,2,0,3,1,0,2,1,3};
    private static final double[] COEFF=new double[4];
    private static final short[][] WAVE=new short[4][SYMBOL];
    private static final int[] PREFIX=new int[SYNC.length];
    public static final int FRAME_SAMPLES=(SYNC.length+AcousticFrames.FRAME_BYTES*4)*SYMBOL+GAP;
    static{
        for(int k=0;k<4;k++){
            double w=2*Math.PI*TONES[k]/RATE;COEFF[k]=2*Math.cos(w);
            for(int j=0;j<SYMBOL;j++)WAVE[k][j]=(short)Math.round(5900*Math.sin(w*j));
        }
        for(int i=1,j=0;i<SYNC.length;i++){while(j>0&&SYNC[i]!=SYNC[j])j=PREFIX[j-1];if(SYNC[i]==SYNC[j])j++;PREFIX[i]=j;}
    }
    private AcousticModem(){}
    public static long durationMs(int frames){
        if(frames<1||frames>AcousticFrames.MAX_FRAMES)throw new IllegalArgumentException("Frame count");
        return ((long)FRAME_SAMPLES*frames*1000+RATE-1)/RATE;
    }
    public static short[] encode(byte[] frame){
        if(AcousticFrames.decode(frame)==null)throw new IllegalArgumentException("Invalid frame");
        short[] out=new short[FRAME_SAMPLES];int p=0;
        for(int s:SYNC){System.arraycopy(WAVE[s],0,out,p,SYMBOL);p+=SYMBOL;}
        for(byte b:frame)for(int shift=6;shift>=0;shift-=2){
            System.arraycopy(WAVE[(b>>>shift)&3],0,out,p,SYMBOL);p+=SYMBOL;
        }
        return out;
    }
    private static int classify(short[] samples){
        double power=0,mean=0;
        for(short sample:samples)mean+=sample;
        mean/=SYMBOL;
        for(short sample:samples){double x=sample-mean;power+=x*x;}
        if(power<SYMBOL*25.0*25.0)return -1;
        double best=0,second=0;int winner=-1;
        for(int k=0;k<4;k++){
            double q0=0,q1=0,q2=0,c=COEFF[k];
            for(short sample:samples){q0=sample-mean+c*q1-q2;q2=q1;q1=q0;}
            double p=q1*q1+q2*q2-c*q1*q2;
            if(p>best){second=best;best=p;winner=k;}else if(p>second)second=p;
        }
        return best>second*1.35 && best>power*SYMBOL*0.12 ? winner:-1;
    }
    /** Eight independent sample phases, each retaining state across arbitrary read boundaries.
     * Each frame resynchronizes to limit sample-clock drift. The assembler deduplicates phases. */
    public static final class Decoder {
        private final Phase[] phases=new Phase[8];
        public Decoder(){for(int i=0;i<phases.length;i++)phases[i]=new Phase(i*SYMBOL/phases.length);}
        public void accept(short[] buffer,int count,Consumer<AcousticFrames.Frame> sink){
            if(buffer==null||count<0||count>buffer.length||sink==null)throw new IllegalArgumentException("PCM bounds");
            for(int i=0;i<count;i++)for(Phase p:phases)p.sample(buffer[i],sink);
        }
        private static final class Phase {
            final short[] window=new short[SYMBOL];
            final byte[] frame=new byte[AcousticFrames.FRAME_BYTES];
            int skip,pos,sync,used=-1;
            Phase(int skip){this.skip=skip;}
            void sample(short value,Consumer<AcousticFrames.Frame> sink){
                if(skip>0){skip--;return;}
                window[pos++]=value;if(pos<SYMBOL)return;pos=0;
                int s=classify(window);
                if(used>=0){
                    if(s<0){used=-1;sync=0;return;}
                    int idx=used/4;frame[idx]=(byte)((frame[idx]<<2)|s);used++;
                    if(used==frame.length*4){
                        AcousticFrames.Frame decoded=AcousticFrames.decode(frame);
                        used=-1;sync=0;
                        if(decoded!=null)sink.accept(decoded);
                    }
                    return;
                }
                if(s<0){sync=0;return;}
                while(sync>0&&s!=SYNC[sync])sync=PREFIX[sync-1];
                if(s==SYNC[sync])sync++;
                if(sync==SYNC.length){sync=0;used=0;Arrays.fill(frame,(byte)0);}
            }
        }
    }
}
