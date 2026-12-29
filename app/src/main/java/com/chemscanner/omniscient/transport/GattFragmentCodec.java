package com.chemscanner.omniscient.transport;

import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Bounded application fragmentation for BLE GATT writes. The original BLE adapter
 * attempted a whole serialized envelope in one write. This codec works at ATT
 * MTU 23 through 517; it is not a BLE connection or a delivery/authentication proof.
 * Only pass already-encrypted/authenticated application envelopes through it.
 */
public final class GattFragmentCodec {
    public static final int HEADER = 12, MAX_MESSAGE = 65536, MIN_WRITE = 20, MAX_WRITE = 514;
    private static final int MAGIC = 0x5647, VERSION = 1;
    private static final SecureRandom RANDOM = new SecureRandom();

    private GattFragmentCodec() {}

    public static List<byte[]> encode(byte[] envelope, int attMtu) {
        return encode(envelope, attMtu, RANDOM.nextInt());
    }

    static List<byte[]> encode(byte[] envelope, int attMtu, int id) {
        if (envelope == null || envelope.length < 1 || envelope.length > MAX_MESSAGE ||
                attMtu < 23 || attMtu > 517) throw new IllegalArgumentException("Invalid envelope or MTU");
        int capacity = attMtu - 3 - HEADER;
        int count = (envelope.length + capacity - 1) / capacity;
        List<byte[]> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int offset = i * capacity, size = Math.min(capacity, envelope.length - offset);
            out.add(ByteBuffer.allocate(HEADER + size).putShort((short) MAGIC)
                    .put((byte) VERSION).put((byte) 0).putInt(id)
                    .putShort((short) i).putShort((short) count)
                    .put(envelope, offset, size).array());
        }
        return out;
    }

    /** Caller passes monotonic elapsed milliseconds, negotiated MTU per connection,
     * and a stable connection identifier (not an authenticated identity). */
    public static final class Receiver {
        private static final int MAX_PENDING = 8, MAX_PER_PEER = 2, MAX_DONE = 256;
        private static final long TTL_MS = 60_000;
        private final Map<Key, Assembly> pending = new HashMap<>();
        private final Map<Key, Long> done = new HashMap<>();

        private static final class Key {
            final String peer; final int id;
            Key(String peer, int id) { this.peer = peer; this.id = id; }
            @Override public boolean equals(Object o) {
                if (!(o instanceof Key)) return false;
                Key k = (Key) o; return id == k.id && peer.equals(k.peer);
            }
            @Override public int hashCode() { return 31 * peer.hashCode() + id; }
        }
        private static final class Assembly {
            final byte[][] parts; final int capacity; final long created;
            int bytes, received;
            Assembly(int count, int capacity, long now) {
                parts = new byte[count][]; this.capacity = capacity; created = now;
            }
        }

        public synchronized byte[] accept(String peer, byte[] frame, int attMtu, long now) {
            if (peer == null || peer.isEmpty() || peer.length() > 128 || frame == null ||
                attMtu < 23 || attMtu > 517 || now < 0 ||
                frame.length <= HEADER || frame.length > attMtu - 3) return null;
            expire(now);
            ByteBuffer b = ByteBuffer.wrap(frame);
            if ((b.getShort() & 0xffff) != MAGIC || (b.get() & 0xff) != VERSION || b.get() != 0) return null;
            Key key = new Key(peer, b.getInt());
            int index = b.getShort() & 0xffff, count = b.getShort() & 0xffff;
            int capacity = attMtu - 3 - HEADER, size = b.remaining();
            if (count < 1 || index >= count || (long) (count - 1) * capacity + 1 > MAX_MESSAGE ||
                (index != count - 1 && size != capacity) ||
                (index == count - 1 && (long) (count - 1) * capacity + size > MAX_MESSAGE) ||
                done.containsKey(key)) return null;
            Assembly a = pending.get(key);
            if (a == null) {
                if (pending.size() >= MAX_PENDING || pending.size() + done.size() >= MAX_DONE) return null;
                int peers = 0;
                for (Key k : pending.keySet()) if (k.peer.equals(peer)) peers++;
                if (peers >= MAX_PER_PEER) return null;
                a = new Assembly(count, capacity, now); pending.put(key, a);
            } else if (a.parts.length != count || a.capacity != capacity) {
                pending.remove(key); quarantine(key, now); return null;
            }
            byte[] data = new byte[size]; b.get(data);
            if (a.parts[index] != null) {
                if (!Arrays.equals(a.parts[index], data)) {
                    pending.remove(key); quarantine(key, now);
                }
                return null;
            }
            if (a.bytes + size > MAX_MESSAGE) {
                pending.remove(key); quarantine(key, now); return null;
            }
            a.parts[index] = data; a.bytes += size; a.received++;
            if (a.received != count) return null;
            byte[] result = new byte[a.bytes]; int at = 0;
            for (byte[] part : a.parts) {
                System.arraycopy(part, 0, result, at, part.length); at += part.length;
            }
            pending.remove(key); quarantine(key, now);
            return result;
        }

        private void quarantine(Key key, long now) {
            if (done.size() < MAX_DONE) done.put(key, now);
        }
        private void expire(long now) {
            Iterator<Map.Entry<Key, Assembly>> p = pending.entrySet().iterator();
            while (p.hasNext()) {
                long t = p.next().getValue().created;
                if (now < t || now - t >= TTL_MS) p.remove();
            }
            Iterator<Map.Entry<Key, Long>> d = done.entrySet().iterator();
            while (d.hasNext()) {
                long t = d.next().getValue();
                if (now < t || now - t >= TTL_MS) d.remove();
            }
        }
        public synchronized void disconnect(String peer) {
            if (peer == null) return;
            pending.keySet().removeIf(k -> peer.equals(k.peer));
            done.keySet().removeIf(k -> peer.equals(k.peer));
        }
    }
}
