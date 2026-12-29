package com.chemscanner.omniscient.transport;

import com.chemscanner.omniscient.security.PqEnvelope;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;
import static org.junit.Assert.*;

/** Actual CE crypto and production GATT codec; no Android radio involved. */
public class BlePqIntegrationTest {
    @Test public void signedEnvelopeAndReceiptAtFourMtus() throws Exception {
        SecureRandom rng=new SecureRandom();
        var identity=PqEnvelope.newIdentity(rng);
        byte[] key=new byte[32]; rng.nextBytes(key);
        byte[] wrong=key.clone(); wrong[0]^=1;
        byte[] plain="G_MSG|GLOBAL|Salut România 🌍".getBytes(StandardCharsets.UTF_8);
        long now=System.currentTimeMillis();
        byte[] raw=PqEnvelope.seal(plain,key,(DilithiumPublicKeyParameters)identity.getPublic(),
                (DilithiumPrivateKeyParameters)identity.getPrivate(),now,rng);
        String payload="{\"type\":\"vortex-ce-v2\",\"payload\":\""+Base64.getEncoder().encodeToString(raw)+"\"}";
        byte[] encoded=payload.getBytes(StandardCharsets.UTF_8);
        for(int mtu:new int[]{23,128,247,517}) {
            GattFragmentCodec.Receiver receiver=new GattFragmentCodec.Receiver();
            byte[] assembled=null;
            List<byte[]> fragments=GattFragmentCodec.encode(encoded,mtu);
            Collections.shuffle(fragments,new Random(mtu));
            for(byte[] fragment:fragments) {
                byte[] result=receiver.accept("peer",fragment,mtu,17);
                if(result!=null) assembled=result;
            }
            assertArrayEquals(encoded,assembled);
            String received=new String(assembled,StandardCharsets.UTF_8);
            byte[] reconstructed=Base64.getDecoder().decode(received.substring(received.indexOf("\"payload\":\"")+11,received.length()-2));
            assertArrayEquals(raw,reconstructed);
            var verified=PqEnvelope.verify(reconstructed,now);
            try { verified.open(wrong); fail("Wrong root accepted"); } catch (Exception expected) { }
            assertArrayEquals(plain,verified.open(key));
            assertTrue(BleDeliveryReceipt.matches(BleDeliveryReceipt.create(key,payload),BleDeliveryReceipt.create(key,received)));
            assertFalse(BleDeliveryReceipt.matches(BleDeliveryReceipt.create(key,payload),BleDeliveryReceipt.create(wrong,received)));
        }
    }
}
