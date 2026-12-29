package com.chemscanner.omniscient.security;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** Offline license: VG1.base64url(payload).base64url(ECDSA signature). */
public final class SignedLicense {
    private SignedLicense() {}
    public static boolean verify(String token, String issuer, long nowSeconds) {
        try {
            if (token == null || token.length() > 4096 || issuer == null || issuer.isEmpty()) return false;
            String[] p = token.split("\\.", -1);
            if (p.length != 3 || !p[0].equals("VG1")) return false;
            byte[] message = Base64.getUrlDecoder().decode(p[1]);
            String[] claims = new String(message, StandardCharsets.UTF_8).split("\\|", -1);
            if (claims.length != 3 || !claims[0].equals("VORTEX-GOLD-CE") || !claims[1].matches("[A-Za-z0-9_-]{8,64}")) return false;
            long expiry = Long.parseLong(claims[2]);
            if (expiry <= nowSeconds) return false;
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(issuer)));
            Signature signer = Signature.getInstance("SHA256withECDSA");
            signer.initVerify(key); signer.update(message);
            return signer.verify(Base64.getUrlDecoder().decode(p[2]));
        } catch (Exception e) { return false; }
    }
}
