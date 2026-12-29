package com.chemscanner.omniscient.optical;

import com.chemscanner.omniscient.security.PqEnvelope;
import com.chemscanner.omniscient.security.WireGuard;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import static org.junit.Assert.*;

public class OpticalPqIntegrationTest {
    @Test public void actualPqEnvelopeThroughQrImages() throws Exception {
        for (int i = 0; i < 4; i++) roundTrip();
    }

    private void roundTrip() throws Exception {
        SecureRandom rng = new SecureRandom();
        var identity = PqEnvelope.newIdentity(rng);
        byte[] key = WireGuard.secret(WireGuard.randomSecret());
        byte[] plain = "G_MSG|GLOBAL|Salut România 🌍".getBytes(StandardCharsets.UTF_8);
        long now = System.currentTimeMillis();
        byte[] sealed = PqEnvelope.seal(plain, key,
                (DilithiumPublicKeyParameters) identity.getPublic(),
                (DilithiumPrivateKeyParameters) identity.getPrivate(), now, rng);
        String payload = "{\"type\":\"vortex-ce-v2\",\"payload\":\"" + Base64.getEncoder().encodeToString(sealed) + "\"}";
        List<String> pages = OpticalFrames.encode(payload);
        assertTrue(pages.size() > 10);
        Collections.shuffle(pages, new Random(12));
        OpticalFrames.Receiver receiver = new OpticalFrames.Receiver();
        String completed = null;
        for (String page : pages) {
            BitMatrix matrix = new QRCodeWriter().encode(page, BarcodeFormat.QR_CODE, 900, 900,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 4));
            int w = matrix.getWidth(), h = matrix.getHeight();
            int[] pixels = new int[w * h];
            for (int y=0;y<h;y++) for (int x=0;x<w;x++) pixels[y*w+x] = matrix.get(x,y) ? 0xff000000 : 0xffffffff;
            String decoded = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(new RGBLuminanceSource(w,h,pixels))), Map.of(DecodeHintType.TRY_HARDER, Boolean.TRUE)).getText();
            assertEquals(page, decoded);
            String next = receiver.accept(decoded, 1);
            if (next != null) completed = next;
            assertNull(receiver.accept(decoded, 1));
        }
        assertEquals(payload, completed);
        String envelope = completed.substring(completed.indexOf("\"payload\":\"") + 11, completed.length() - 2);
        byte[] reconstructed = Base64.getDecoder().decode(envelope);
        assertArrayEquals(sealed, reconstructed);
        assertArrayEquals(plain, PqEnvelope.verify(reconstructed, now).open(key));
    }
}

