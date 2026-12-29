package com.chemscanner.omniscient.transport;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Authenticated, bounded, duplex Wi-Fi Direct socket framing. Requires caller to
 * bind sockets to the actual Wi-Fi P2P group interface, never a default address.
 * Group proof is not individual identity authentication. */
public final class WifiDirectWire {
    public static final int PORT = 39851, MAX_ENVELOPE = 128 * 1024;
    public static final int ENVELOPE = 1, RECEIPT = 2, TAG = 32;
    private static final int MAGIC = 0x56584431; // VXD1
    private static final byte[] DOMAIN = "VORTEX-WIFI-DIRECT-V1\u0000".getBytes(StandardCharsets.US_ASCII);
    private WifiDirectWire() {}

    private static byte[] mac(byte[] root, byte purpose, byte[]... fields) throws GeneralSecurityException {
        if (root == null || root.length != 32) throw new IllegalArgumentException("Invalid group key");
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(root, "HmacSHA256"));
        m.update(DOMAIN); m.update(purpose);
        for (byte[] f : fields) m.update(f);
        return m.doFinal();
    }
    public static byte[] receipt(byte[] root, String envelope) throws GeneralSecurityException {
        byte[] bytes = envelope.getBytes(StandardCharsets.UTF_8);
        if (bytes.length == 0 || bytes.length > MAX_ENVELOPE) throw new IllegalArgumentException("Envelope size");
        return mac(root,(byte)3,MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    /** Mutual challenge/response; client sends first, server authenticates client
     * only after it verifies the server. Socket must have a finite handshake timeout. */
    public static void handshake(DataInputStream in, DataOutputStream out, byte[] root,
            boolean owner, SecureRandom random) throws IOException, GeneralSecurityException {
        byte[] client = new byte[32], server = new byte[32];
        if (owner) {
            if (in.readInt()!=MAGIC) throw new IOException("Wrong protocol");
            in.readFully(client); random.nextBytes(server);
            out.writeInt(MAGIC); out.write(server); out.write(mac(root,(byte)1,client,server)); out.flush();
            byte[] proof=new byte[TAG]; in.readFully(proof);
            if (!MessageDigest.isEqual(proof,mac(root,(byte)2,client,server))) throw new GeneralSecurityException("Client proof rejected");
            out.writeByte(1); out.flush();
        } else {
            random.nextBytes(client); out.writeInt(MAGIC); out.write(client); out.flush();
            if (in.readInt()!=MAGIC) throw new IOException("Wrong protocol");
            in.readFully(server);
            byte[] proof=new byte[TAG]; in.readFully(proof);
            if (!MessageDigest.isEqual(proof,mac(root,(byte)1,client,server))) throw new GeneralSecurityException("Owner proof rejected");
            out.write(mac(root,(byte)2,client,server)); out.flush();
            if (in.readUnsignedByte()!=1) throw new IOException("Handshake incomplete");
        }
    }

    public static final class Frame {
        public final int kind;
        public final byte[] body;
        private Frame(int kind,byte[] body) { this.kind=kind;this.body=body; }
    }
    private static void validate(int kind,int length) throws IOException {
        if (kind==ENVELOPE ? length<1 || length>MAX_ENVELOPE : kind!=RECEIPT || length!=TAG)
            throw new IOException("Invalid frame kind/length");
    }
    public static Frame read(DataInputStream in) throws IOException {
        int kind=in.readUnsignedByte(), length=in.readInt(); validate(kind,length);
        byte[] b=new byte[length]; in.readFully(b); return new Frame(kind,b);
    }
    public static void write(DataOutputStream out,int kind,byte[] body) throws IOException {
        validate(kind,body.length);
        synchronized(out) { out.writeByte(kind);out.writeInt(body.length);out.write(body);out.flush(); }
    }
    public static boolean matches(byte[] expected,byte[] received) {
        return expected!=null && received!=null && expected.length==TAG && received.length==TAG &&
                MessageDigest.isEqual(expected,received);
    }

    /** Restrict candidate addresses to the actual interface prefix, not a hard-coded GO address. */
    public static boolean sameSubnet(InetAddress local,InetAddress remote,int prefix) {
        if (!(local instanceof Inet4Address) || !(remote instanceof Inet4Address) || prefix<1 || prefix>32
                || local.isAnyLocalAddress() || local.isLoopbackAddress() || remote.isAnyLocalAddress()
                || remote.isLoopbackAddress() || remote.isMulticastAddress() || local.equals(remote)) return false;
        byte[] a=local.getAddress(),b=remote.getAddress();
        for(int i=0;i<4;i++) {
            int bits=Math.max(0,Math.min(8,prefix-8*i));
            int mask=bits==0?0:(0xff<<(8-bits))&0xff;
            if (((a[i]^b[i])&mask)!=0) return false;
        }
        return true;
    }
}
