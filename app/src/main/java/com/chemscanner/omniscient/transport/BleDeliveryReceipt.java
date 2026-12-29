package com.chemscanner.omniscient.transport;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Group-key proof of acceptance of the exact encrypted envelope. Not a recipient identity signature.
 * 17 bytes fit a single ATT read even at MTU 23. */
public final class BleDeliveryReceipt {
    private static final byte[] DOMAIN = "VORTEX-BLE-RECEIPT-V1\u0000".getBytes(StandardCharsets.US_ASCII);
    public static final int SIZE = 17;
    private BleDeliveryReceipt() {}

    public static byte[] create(byte[] root, String envelope) {
        if (root == null || root.length != 32 || envelope == null || envelope.isEmpty()
                || envelope.length() > GattFragmentCodec.MAX_MESSAGE)
            throw new IllegalArgumentException("Invalid receipt input");
        byte[] bytes = envelope.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > GattFragmentCodec.MAX_MESSAGE) throw new IllegalArgumentException("Envelope size");
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(root, "HmacSHA256"));
            mac.update(DOMAIN);
            byte[] tag = mac.doFinal(MessageDigest.getInstance("SHA-256").digest(bytes));
            byte[] result = new byte[SIZE];
            result[0] = 1;
            System.arraycopy(tag, 0, result, 1, SIZE - 1);
            Arrays.fill(tag, (byte) 0);
            return result;
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static boolean matches(byte[] expected, byte[] candidate) {
        return expected != null && candidate != null && expected.length == SIZE &&
                candidate.length == SIZE && expected[0] == 1 && candidate[0] == 1 &&
                MessageDigest.isEqual(expected, candidate);
    }

    /** Per-connection receipt generation: stale async results cannot replace a newer transaction. */
    public static final class Slot {
        private long generation;
        private byte[] value;
        public synchronized long begin() { value = null; return ++generation; }
        public synchronized boolean complete(long ticket, byte[] receipt) {
            if (ticket != generation || receipt == null || receipt.length != SIZE || receipt[0] != 1)
                return false;
            value = receipt.clone();
            return true;
        }
        public synchronized byte[] read() {
            return value == null ? new byte[]{0} : value.clone();
        }
    }
}
