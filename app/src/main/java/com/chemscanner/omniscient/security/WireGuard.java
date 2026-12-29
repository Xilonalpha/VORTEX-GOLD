package com.chemscanner.omniscient.security;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Pure JVM input constraints, canonical authenticated framing and bounded replay history. */
public final class WireGuard {
    public static final int MAX_FRAME = 128 * 1024;
    public static final int MAX_FILE = 4 * 1024 * 1024;
    public static final long WINDOW_MS = 300_000;
    private WireGuard() {}
    public static byte[] readField(DataInputStream in, int min, int max) throws IOException {
        int n = in.readInt();
        if (n < min || n > max) throw new IOException("Invalid field length");
        byte[] b = new byte[n]; in.readFully(b); return b;
    }
    public static byte[] readLimited(InputStream in, int max) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) != -1) {
            if (n > max - out.size()) throw new IOException("Size limit exceeded");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
    public static byte[] fields(byte[]... fields) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(out);
        for (byte[] b : fields) {
            if (b.length > MAX_FRAME || out.size() + 4L + b.length > MAX_FRAME) throw new IOException("Frame too large");
            d.writeInt(b.length); d.write(b);
        }
        return out.toByteArray();
    }
    public static byte[] secret(String s) {
        try {
            if (s == null || !s.matches("[A-Za-z0-9_-]{43}")) return null;
            byte[] b = Base64.getUrlDecoder().decode(s);
            return b.length == 32 && Base64.getUrlEncoder().withoutPadding().encodeToString(b).equals(s) ? b : null;
        } catch (IllegalArgumentException e) { return null; }
    }
    public static boolean validSecret(String s) { return secret(s) != null; }
    public static String randomSecret() {
        byte[] b = new byte[32]; new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
    public static byte[] derive(byte[] root, byte[] context) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(root, "HmacSHA256")); return mac.doFinal(context);
    }
    public static String nodeId(byte[] publicKey) throws GeneralSecurityException {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(publicKey);
        StringBuilder out = new StringBuilder("X_");
        for (int i=0;i<16;i++) out.append(String.format(Locale.ROOT,"%02x",hash[i]&255));
        return out.toString();
    }
    public static boolean fresh(long timestamp, long now) {
        return timestamp >= now - WINDOW_MS && timestamp <= now + WINDOW_MS;
    }
    public static String safeFilename(String name) {
        if (name == null || name.length() > 128 || !name.matches("[A-Za-z0-9][A-Za-z0-9._ -]*") || name.contains("..")) throw new IllegalArgumentException("Invalid filename");
        return name;
    }
    public static final class ReplayCache {
        private final int limit;
        private final LinkedHashMap<String, Long> seen = new LinkedHashMap<>();
        public ReplayCache(int limit) { if(limit<1) throw new IllegalArgumentException(); this.limit=limit; }
        public synchronized boolean accept(String key, long now) {
            seen.entrySet().removeIf(e -> e.getValue() < now - 2*WINDOW_MS);
            if (seen.containsKey(key) || seen.size() >= limit) return false;
            seen.put(key, now); return true;
        }
        public synchronized void clear() { seen.clear(); }
    }
}
