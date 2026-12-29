package com.chemscanner.omniscient.optical;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.EncodeHintType;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/** Bounded mask selection against ZXing's geometric detector, not PURE_BARCODE.
 * Does not change the wire format or guarantee a physical camera read. */
public final class OpticalQrCodec {
    public static final int DISPLAY_SIZE = 900;
    private static final Map<DecodeHintType, Object> DECODE_HINTS =
            Collections.singletonMap(DecodeHintType.TRY_HARDER, Boolean.TRUE);
    private OpticalQrCodec() {}

    public static BitMatrix encode(String frame) throws WriterException {
        if (frame == null || frame.isEmpty() || frame.length() > 1400)
            throw new IllegalArgumentException("Invalid optical frame");
        Map<EncodeHintType, Object> hints = new EnumMap<>(EncodeHintType.class);
        hints.put(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M);
        hints.put(EncodeHintType.MARGIN, 4);
        QRCodeWriter writer = new QRCodeWriter();
        // Keep the normal mask when possible; retry only the eight standard masks.
        for (int mask = -1; mask < 8; mask++) {
            if (mask >= 0) hints.put(EncodeHintType.QR_MASK_PATTERN, mask);
            BitMatrix display = writer.encode(frame, BarcodeFormat.QR_CODE,
                    DISPLAY_SIZE, DISPLAY_SIZE, hints);
            if (!roundTrips(frame, display)) continue;
            // A second raster size catches scale-dependent false alignment patterns.
            BitMatrix smaller = writer.encode(frame, BarcodeFormat.QR_CODE, 450, 450, hints);
            if (roundTrips(frame, smaller)) return display;
        }
        throw new WriterException("No QR mask passed geometric decode");
    }

    private static boolean roundTrips(String frame, BitMatrix matrix) {
        int w = matrix.getWidth(), h = matrix.getHeight();
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                pixels[y * w + x] = matrix.get(x, y) ? 0xff000000 : 0xffffffff;
        try {
            return frame.equals(new QRCodeReader().decode(new BinaryBitmap(
                    new HybridBinarizer(new RGBLuminanceSource(w, h, pixels))),
                    DECODE_HINTS).getText());
        } catch (ReaderException e) {
            return false;
        }
    }
}
