package com.chemscanner.omniscient.optical;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

/** Screen-to-camera optical framing. Integrity only; authentication remains in PqEnvelope. */
public final class OpticalFrames {
    public static final int MAX_BYTES = 128 * 1024;
    public static final int LEGACY_CHUNK = 900;
    public static final int CHUNK = 450;
    public static final int MAX_PAGES = (MAX_BYTES + CHUNK - 1) / CHUNK;
    public static final long TIMEOUT_MS = 240_000;
    private static String hash(byte[] bytes) {
        try {
            StringBuilder s = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes))
                s.append(String.format(Locale.ROOT, "%02x", b & 255));
            return s.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
    private static String crc(byte[] bytes) {
        CRC32 c = new CRC32(); c.update(bytes);
        return String.format(Locale.ROOT, "%08x", c.getValue());
    }
    public static List<String> encode(String payload) { return encode(payload, false); }
    public static List<String> encodeLegacy(String payload) { return encode(payload, true); }
    private static List<String> encode(String payload, boolean legacy) {
        int chunk = legacy ? LEGACY_CHUNK : CHUNK;
        String version = legacy ? "VXOPT1" : "VXOPT2";
        byte[] all = payload.getBytes(StandardCharsets.UTF_8);
        if (all.length == 0 || all.length > MAX_BYTES) throw new IllegalArgumentException("Invalid envelope size");
        int count = (all.length + chunk - 1) / chunk;
        String id = hash(all);
        List<String> frames = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            byte[] part = Arrays.copyOfRange(all, i * chunk, Math.min(all.length, (i + 1) * chunk));
            frames.add(version + "|" + id + "|" + i + "|" + count + "|" + all.length + "|" + crc(part) + "|" + Base64.getUrlEncoder().withoutPadding().encodeToString(part));
        }
        return frames;
    }
    public static final class Receiver {
        private String id;
        private byte[][] parts;
        private int size, seen, chunkSize;
        private long started;
        private boolean complete;
        public int received() { return seen; }
        public int total() { return parts == null ? 0 : parts.length; }
        public String id() { return id; }
        public void reset() { id = null; parts = null; seen = size = chunkSize = 0; complete = false; started = 0; }
        public String accept(String frame, long now) {
            if (id != null && (now < started || now - started >= TIMEOUT_MS)) reset();
            if (frame == null || frame.length() > 1400) throw new IllegalArgumentException("Invalid frame");
            String[] f = frame.split("\\|", -1);
            if (f.length != 7 || !(f[0].equals("VXOPT1") || f[0].equals("VXOPT2")) || !f[1].matches("[0-9a-f]{64}") || !f[5].matches("[0-9a-f]{8}")) throw new IllegalArgumentException("Invalid header");
            int chunk = f[0].equals("VXOPT1") ? LEGACY_CHUNK : CHUNK;
            int index = Integer.parseInt(f[2]), count = Integer.parseInt(f[3]), length = Integer.parseInt(f[4]);
            if (length < 1 || length > MAX_BYTES || count != (length + chunk - 1) / chunk || index < 0 || index >= count) throw new IllegalArgumentException("Invalid bounds");
            byte[] part = Base64.getUrlDecoder().decode(f[6]);
            if (part.length != Math.min(chunk, length - index * chunk) || !crc(part).equals(f[5])) throw new IllegalArgumentException("Invalid CRC or length");
            if (id == null) { id = f[1]; parts = new byte[count][]; size = length; chunkSize = chunk; started = now; }
            if (!id.equals(f[1]) || count != parts.length || size != length || chunkSize != chunk) throw new IllegalArgumentException("Different transfer; reset first");
            if (parts[index] != null) {
                if (!Arrays.equals(parts[index], part)) throw new IllegalArgumentException("Conflicting page");
                return null;
            }
            if (complete) return null;
            parts[index] = part; seen++;
            if (seen != count) return null;
            ByteArrayOutputStream all = new ByteArrayOutputStream(size);
            for (byte[] p : parts) all.write(p, 0, p.length);
            byte[] bytes = all.toByteArray();
            if (!id.equals(hash(bytes))) { reset(); throw new IllegalArgumentException("Envelope digest mismatch"); }
            complete = true;
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }
}
