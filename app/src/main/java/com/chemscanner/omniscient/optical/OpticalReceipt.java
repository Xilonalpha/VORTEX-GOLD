package com.chemscanner.omniscient.optical;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Shared-key acknowledgement of one exact encrypted optical envelope.
 * Not a per-recipient identity signature: anyone holding the chat key and envelope can create it. */
public final class OpticalReceipt {
    private static final byte[] DOMAIN = "VORTEX-OPTICAL-RECEIPT-V1\u0000".getBytes(StandardCharsets.US_ASCII);
    private OpticalReceipt() {}
    public static String create(byte[] root, String envelope) {
        if (root == null || root.length != 32 || envelope == null || envelope.isEmpty()) throw new IllegalArgumentException("Invalid receipt input");
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(envelope.getBytes(StandardCharsets.UTF_8));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(root, "HmacSHA256")); mac.update(DOMAIN);
            return "VXACK1|" + Base64.getUrlEncoder().withoutPadding().encodeToString(digest) + "|" +
                Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(digest));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    public static boolean matches(String expected, String candidate) {
        if (expected == null || candidate == null || candidate.length() != 94 || expected.length() != 94) return false;
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII), candidate.getBytes(StandardCharsets.UTF_8));
    }
}
