package com.chemscanner.omniscient.transport;
import java.util.*;

public final class AcousticModemTests {
    private static int checks;
    private static void ok(boolean b){checks++;if(!b)throw new AssertionError("check "+checks);}
    private static AcousticFrames.Transfer reconstruct(byte[] raw,double scale,int offset,double noise,double clock)throws Exception{
        List<byte[]> frames=AcousticFrames.encode(AcousticFrames.DATA,raw,12);
        AcousticFrames.Assembler assembler=new AcousticFrames.Assembler();
        AcousticModem.Decoder decoder=new AcousticModem.Decoder();
        AcousticFrames.Transfer[] result={null};Random rng=new Random(876);
        short[] silence=new short[offset];decoder.accept(silence,silence.length,f->{});
        long[] time={0};
        for(byte[] frame:frames){
            short[] wave=AcousticModem.encode(frame);
            short[] pcm=new short[(int)Math.round(wave.length*clock)];
            for(int i=0;i<pcm.length;i++){
                double x=i/clock;int j=Math.min(wave.length-1,(int)x),k=Math.min(wave.length-1,j+1);
                double v=(wave[j]*(1-(x-j))+wave[k]*(x-j))*scale+rng.nextGaussian()*noise+120;
                pcm[i]=(short)Math.max(Short.MIN_VALUE,Math.min(Short.MAX_VALUE,Math.round(v)));
            }
            for(int p=0;p<pcm.length;){
                int n=Math.min(pcm.length-p,1+rng.nextInt(2200));
                decoder.accept(Arrays.copyOfRange(pcm,p,p+n),n,f->{
                    AcousticFrames.Transfer t=assembler.accept(f,time[0]);if(t!=null)result[0]=t;
                });
                p+=n;time[0]+=Math.round(1000.0*n/AcousticModem.RATE);
            }
        }
        return result[0];
    }
    public static void main(String[] args)throws Exception{
        Random r=new Random(19);
        for(int size:new int[]{1,127,128,129,1200,8192,12288}){
            byte[] raw=new byte[size];r.nextBytes(raw);
            var frames=AcousticFrames.encode(AcousticFrames.DATA,raw,42);
            AcousticFrames.Assembler a=new AcousticFrames.Assembler();AcousticFrames.Transfer result=null;
            Collections.shuffle(frames,new Random(42));
            for(byte[] frame:frames){
                var decoded=AcousticFrames.decode(frame);ok(decoded!=null);
                var t=a.accept(decoded,10);
                if(t!=null)result=t;
                ok(a.accept(decoded,10)==null);
                byte[] corrupt=frame.clone();corrupt[25]^=1;ok(AcousticFrames.decode(corrupt)==null);
            }
            ok(result!=null&&Arrays.equals(result.bytes,raw));
        }
        byte[] raw=new byte[512];r.nextBytes(raw);
        for(int offset:new int[]{0,3,17,39,73,137}) {
            var t=reconstruct(raw,0.5,offset,210,1.0);ok(t!=null&&Arrays.equals(t.bytes,raw));
        }
        for(double drift:new double[]{0.9998,1.0002}){
            var t=reconstruct(raw,0.65,33,160,drift);ok(t!=null&&Arrays.equals(t.bytes,raw));
        }
        byte[] large=new byte[8192];r.nextBytes(large);
        var t=reconstruct(large,0.65,23,160,1.0001);ok(t!=null&&Arrays.equals(t.bytes,large));
        short[] quiet=new short[48000];int[] hits={0};new AcousticModem.Decoder().accept(quiet,quiet.length,f->hits[0]++);ok(hits[0]==0);
        byte[] key=new byte[32],wrong=new byte[32];wrong[0]=1;
        byte[] tag=AcousticFrames.receipt(key,raw);ok(AcousticFrames.matches(tag,AcousticFrames.receipt(key,raw)));
        ok(!AcousticFrames.matches(tag,AcousticFrames.receipt(wrong,raw)));
        raw[0]^=1;ok(!AcousticFrames.matches(tag,AcousticFrames.receipt(key,raw)));
        try{AcousticFrames.encode(1,new byte[12289],1);ok(false);}catch(IllegalArgumentException ex){ok(true);}
        try{AcousticFrames.encode(2,new byte[31],1);ok(false);}catch(IllegalArgumentException ex){ok(true);}
        // Single erased frame per block is reconstructed from independent parity.
        byte[] fec=new byte[2049];r.nextBytes(fec);
        var frames=AcousticFrames.encode(AcousticFrames.DATA,fec,7);
        AcousticFrames.Assembler fecReceiver=new AcousticFrames.Assembler();AcousticFrames.Transfer recovered=null;
        for(byte[] frame:frames){
            var f=AcousticFrames.decode(frame);
            if(f.kind==AcousticFrames.DATA&&f.index%AcousticFrames.BLOCK==0)continue;
            var next=fecReceiver.accept(f,0);if(next!=null)recovered=next;
        }
        ok(recovered!=null&&Arrays.equals(fec,recovered.bytes));
        fecReceiver=new AcousticFrames.Assembler();recovered=null;
        for(byte[] frame:frames){
            var f=AcousticFrames.decode(frame);
            if(f.kind==AcousticFrames.DATA&&(f.index==0||f.index==1))continue;
            var next=fecReceiver.accept(f,0);if(next!=null)recovered=next;
        }
        ok(recovered==null);
        ok(AcousticModem.durationMs(AcousticFrames.MAX_FRAMES)<120000);
        System.out.println("Acoustic modem: "+checks+" checks PASS; maximum nominal audio "+AcousticModem.durationMs(AcousticFrames.MAX_FRAMES)+" ms");
    }
}
