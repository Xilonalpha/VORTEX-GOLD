package com.chemscanner.omniscient.optical;

import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class OpticalQrCodecTest {
    private String decode(BitMatrix m) throws Exception {
        int w=m.getWidth(), h=m.getHeight();
        int[] pixels=new int[w*h];
        for(int y=0;y<h;y++) for(int x=0;x<w;x++)
            pixels[y*w+x]=m.get(x,y)?0xff000000:0xffffffff;
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(w,h,pixels))), Map.of(DecodeHintType.TRY_HARDER,true)).getText();
    }

    @Test public void deterministicDenseFramesAndCompatibility() throws Exception {
        Random random=new Random(54321);
        int checked=0, baselineFailures=0;
        for(int i=0;i<20;i++) {
            byte[] data=new byte[4500]; random.nextBytes(data);
            String payload=Base64.getEncoder().encodeToString(data);
            for(boolean legacy:new boolean[]{false,true}) {
                List<String> frames=legacy?OpticalFrames.encodeLegacy(payload):OpticalFrames.encode(payload);
                OpticalFrames.Receiver receiver=new OpticalFrames.Receiver();
                String result=null;
                for(String frame:frames) {
                    try {
                        BitMatrix original=new QRCodeWriter().encode(frame,BarcodeFormat.QR_CODE,900,900,
                                Map.of(EncodeHintType.ERROR_CORRECTION,ErrorCorrectionLevel.M,EncodeHintType.MARGIN,4));
                        if(!frame.equals(decode(original))) baselineFailures++;
                    } catch(ReaderException e) { baselineFailures++; }
                    String decoded=decode(OpticalQrCodec.encode(frame));
                    assertEquals(frame,decoded);
                    String next=receiver.accept(decoded,1);
                    if(next!=null) result=next;
                    checked++;
                }
                assertEquals(payload,result);
            }
        }
        assertEquals(420,checked);
        System.out.println("QR corpus: "+checked+" exact decodes; old mask failures: "+baselineFailures);
    }

    @Test public void invalidInputRejected() throws Exception {
        for(String invalid:new String[]{null,"","x".repeat(1401)}) {
            try { OpticalQrCodec.encode(invalid); fail("Invalid frame accepted"); }
            catch(IllegalArgumentException expected) { }
        }
    }
}
