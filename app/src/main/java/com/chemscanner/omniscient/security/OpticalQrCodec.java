package com.chemscanner.omniscient.security;

import com.google.zxing.*;
import com.google.zxing.common.*;
import com.google.zxing.qrcode.*;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.*;

/** Use the actual detector to select a robust QR mask, not a pure-barcode bypass.
 * Digital readability is only a minimum gate; camera geometry is unvalidated. */
public final class OpticalQrCodec {
    public static final int SIZE=768;
    private static final Map<DecodeHintType,Object> HINTS=Collections.singletonMap(DecodeHintType.TRY_HARDER,true);
    private OpticalQrCodec(){}
    public static String decode(LuminanceSource source)throws ReaderException{
        try{return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source)),HINTS).getText();}
        catch(ReaderException first){return new QRCodeReader().decode(new BinaryBitmap(new GlobalHistogramBinarizer(source)),HINTS).getText();}
    }
    public static int[] render(String text)throws Exception{
        if(text==null||text.length()<1||text.length()>900)throw new IllegalArgumentException("QR data length");
        for(int mask=-1;mask<8;mask++){
            Map<EncodeHintType,Object> encode=new EnumMap<>(EncodeHintType.class);
            encode.put(EncodeHintType.MARGIN,4);
            encode.put(EncodeHintType.ERROR_CORRECTION,ErrorCorrectionLevel.M);
            if(mask>=0)encode.put(EncodeHintType.QR_MASK_PATTERN,mask);
            BitMatrix m=new QRCodeWriter().encode(text,BarcodeFormat.QR_CODE,SIZE,SIZE,encode);
            int[] pixels=new int[SIZE*SIZE];
            for(int y=0;y<SIZE;y++)for(int x=0;x<SIZE;x++)pixels[y*SIZE+x]=m.get(x,y)?0xff000000:0xffffffff;
            try{
                if(text.equals(decode(new RGBLuminanceSource(SIZE,SIZE,pixels))))return pixels;
            }catch(ReaderException ignored){}
        }
        throw new WriterException("No digitally readable QR mask");
    }
}
