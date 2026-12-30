package com.chemscanner.omniscient.security;

import org.junit.Test;
import static org.junit.Assert.*;
import java.util.*;
import com.google.zxing.*;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

public class PhysicalFramesTest {
    @Test public void actualQrImagesFullBatch() throws Exception {
        byte[] data=new byte[42167];new Random(6).nextBytes(data);
        byte[][] frames=PhysicalFrames.split(data);
        var receiver=new PhysicalFrames.Receiver();byte[] done=null;
        for(int i=frames.length-1;i>=0;i--){
            String code="VG6D:"+Base64.getEncoder().encodeToString(frames[i]);
            var matrix=new QRCodeWriter().encode(code,BarcodeFormat.QR_CODE,512,512,
                Map.of(EncodeHintType.MARGIN,4,EncodeHintType.ERROR_CORRECTION,ErrorCorrectionLevel.M));
            int[] pixels=new int[matrix.getWidth()*matrix.getHeight()];
            for(int y=0;y<matrix.getHeight();y++)for(int x=0;x<matrix.getWidth();x++)
                pixels[y*matrix.getWidth()+x]=matrix.get(x,y)?0xff000000:0xffffffff;
            String decoded=new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(matrix.getWidth(),matrix.getHeight(),pixels)))).getText();
            assertEquals(code,decoded);
            done=receiver.accept(Base64.getDecoder().decode(decoded.substring(5)),200);
        }
        assertArrayEquals(data,done);
    }
    @Test public void pcmFullBatchWithNoiseAndArbitraryBlocks(){
        byte[] data=new byte[42167];new Random(7).nextBytes(data);
        var receiver=new PhysicalFrames.Receiver();byte[][] done={null};
        var decoder=new AcousticModem.Decoder(f->{byte[] r=receiver.accept(f,10);if(r!=null)done[0]=r;});
        var rng=new Random(8);decoder.push(new short[137],137);
        for(var f:PhysicalFrames.split(data)){
            short[] p=AcousticModem.encode(f);
            for(int i=0;i<p.length;i++)p[i]=(short)(p[i]*.5+rng.nextInt(601)-300);
            for(int i=0;i<p.length;){int n=Math.min(p.length-i,1+rng.nextInt(3000));decoder.push(Arrays.copyOfRange(p,i,i+n),n);i+=n;}
        }
        assertArrayEquals(data,done[0]);
    }
    @Test public void badFramesAndDuplicates(){
        var r=new PhysicalFrames.Receiver();byte[] data=new byte[1100];new Random(1).nextBytes(data);
        var f=PhysicalFrames.split(data);byte[] bad=f[0].clone();bad[30]^=1;
        assertNull(r.accept(bad,5));assertEquals(0,r.received());
        assertNull(r.accept(f[1],5));assertNull(r.accept(f[1],6));assertEquals(1,r.received());
        assertNull(r.accept(f[0],6));assertArrayEquals(data,r.accept(f[2],6));
        assertNull(r.accept(new byte[PhysicalFrames.MAX_FRAME+1],6));
    }
    @Test public void torchManchesterAllByteValues(){
        for(int i=0;i<65536;i+=127){boolean[] frame=TorchProbe.encode(i);assertEquals(i,TorchProbe.decode(frame));frame[5]=!frame[5];assertEquals(-1,TorchProbe.decode(frame));}
    }
}
