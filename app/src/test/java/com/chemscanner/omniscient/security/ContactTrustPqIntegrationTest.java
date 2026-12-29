package com.chemscanner.omniscient.security;

import java.security.SecureRandom;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ContactTrustPqIntegrationTest {
    @Test public void actualSignedEnvelopeMatchesPinnedFingerprint() throws Exception {
        SecureRandom rng = new SecureRandom();
        var a = PqEnvelope.newIdentity(rng);
        var b = PqEnvelope.newIdentity(rng);
        var ap = (DilithiumPublicKeyParameters)a.getPublic();
        var bp = (DilithiumPublicKeyParameters)b.getPublic();
        byte[] root = new byte[32]; rng.nextBytes(root);
        byte[] plaintext = "G_MSG|GLOBAL|salut".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        long now = System.currentTimeMillis();
        ContactTrust trust = ContactTrust.decode(ContactTrust.empty().pin(ContactTrust.card(ap.getEncoded())).withStrict(true).encode());
        byte[] raw = PqEnvelope.seal(plaintext,root,ap,(DilithiumPrivateKeyParameters)a.getPrivate(),now,rng);
        var packet = PqEnvelope.verify(raw,now);
        assertTrue(trust.allows(packet.nodeId,packet.publicKey()));
        assertArrayEquals(plaintext,packet.open(root));
        byte[] other = PqEnvelope.seal(plaintext,root,bp,(DilithiumPrivateKeyParameters)b.getPrivate(),now,rng);
        var otherPacket = PqEnvelope.verify(other,now);
        assertFalse(trust.allows(otherPacket.nodeId,otherPacket.publicKey()));
        assertTrue(trust.withStrict(false).allows(otherPacket.nodeId,otherPacket.publicKey()));
        raw[raw.length-1] ^= 1;
        try { PqEnvelope.verify(raw,now); fail("Forged signature accepted"); }
        catch (java.security.GeneralSecurityException expected) { }
    }
}
