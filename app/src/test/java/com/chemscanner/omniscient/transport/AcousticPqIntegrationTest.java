package com.chemscanner.omniscient.transport;
import com.chemscanner.omniscient.security.PqEnvelope;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import static org.junit.Assert.*;

public class AcousticPqIntegrationTest {
    private static byte[] transmit(int kind,byte[] raw,int offset){
        AcousticFrames.Assembler assembler=new AcousticFrames.Assembler();
        AcousticModem.Decoder modem=new AcousticModem.Decoder();
        AcousticFrames.Transfer[] result={null};Random noise=new Random(31);
        modem.accept(new short[offset],offset,f->{});
        long[] time={0};
        for(byte[] frame:AcousticFrames.encode(kind,raw,1234)){
            AcousticFrames.Frame parsed=AcousticFrames.decode(frame);
            // Deliberately erase one entire data frame in every eight-frame block.
            if(kind==AcousticFrames.DATA&&parsed.kind==AcousticFrames.DATA&&parsed.index%AcousticFrames.BLOCK==0)continue;
            short[] wave=AcousticModem.encode(frame);
            short[] samples=new short[wave.length+5];
            for(int i=0;i<samples.length;i++){
                double x=i*(wave.length-1.0)/(samples.length-1.0);int p=(int)x,q=Math.min(wave.length-1,p+1);
                samples[i]=(short)Math.round(0.65*(wave[p]*(1-x+p)+wave[q]*(x-p))+noise.nextGaussian()*150);
            }
            for(int pos=0;pos<samples.length;){
                int n=Math.min(1920,samples.length-pos);
                modem.accept(Arrays.copyOfRange(samples,pos,pos+n),n,f->{
                    AcousticFrames.Transfer t=assembler.accept(f,time[0]);if(t!=null)result[0]=t;
                });
                pos+=n;time[0]+=n*1000L/AcousticModem.RATE;
            }
        }
        assertNotNull(result[0]);assertEquals(kind,result[0].kind);return result[0].bytes;
    }
    @Test public void actualSignedPqEnvelopeAndAcousticReceipt()throws Exception{
        SecureRandom rng=new SecureRandom();byte[] key=new byte[32];rng.nextBytes(key);
        long now=System.currentTimeMillis();
        byte[] plain="G_MSG|GLOBAL|Ciao XilonDev 🌍".getBytes(StandardCharsets.UTF_8);
        var identity=PqEnvelope.newIdentity(rng);
        byte[] raw=PqEnvelope.seal(plain,key,(DilithiumPublicKeyParameters)identity.getPublic(),
                (DilithiumPrivateKeyParameters)identity.getPrivate(),now,rng);
        assertTrue(raw.length<=AcousticFrames.MAX_DATA);
        byte[] reproduced=transmit(AcousticFrames.DATA,raw,39);
        assertArrayEquals(raw,reproduced);
        assertArrayEquals(plain,PqEnvelope.verify(reproduced,now).open(key));
        byte[] wrong=key.clone();wrong[0]^=1;
        try{PqEnvelope.verify(reproduced,now).open(wrong);fail("Wrong key accepted");}catch(Exception expected){}
        byte[] tag=AcousticFrames.receipt(key,reproduced);
        assertTrue(AcousticFrames.matches(AcousticFrames.receipt(key,raw),transmit(AcousticFrames.RECEIPT,tag,17)));
        assertFalse(AcousticFrames.matches(AcousticFrames.receipt(wrong,raw),tag));
        System.out.println("Acoustic PQ packet "+raw.length+" bytes, nominal PCM airtime "+AcousticModem.durationMs(AcousticFrames.frameCount(AcousticFrames.DATA,raw.length))+" ms");
    }
}
