package com.chemscanner.omniscient.security;

import java.io.*;

/** R04 link framing. Original OMEGA ciphertext unchanged. No transport-level trust. */
public final class NearbyFrames {
    public static final int MAX_BATCH = 2 * WireGuard.MAX_FRAME + 12;
    private static final int MAGIC = 0x564f5234; // VOR4
    private NearbyFrames() {}
    public static byte[] encode(byte[] identity, byte[] message) throws IOException {return encodeWithMagic(identity,message,MAGIC);}
    public static byte[] encodeReliable(byte[] identity, byte[] message) throws IOException {return encodeWithMagic(identity,message,0x564f5235);}
    public static boolean reliable(byte[] batch){return batch.length>=4 && batch[0]==0x56 && batch[1]==0x4f && batch[2]==0x52 && batch[3]==0x35;}
    private static byte[] encodeWithMagic(byte[] identity,byte[] message,int magic) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        DataOutputStream d = new DataOutputStream(buf);
        d.writeInt(magic);
        for (byte[] b : new byte[][]{identity,message}) {
            if (b.length < 1 || b.length > WireGuard.MAX_FRAME) throw new IOException("Envelope size");
            d.writeInt(b.length); d.write(b);
        }
        return buf.toByteArray();
    }
    public static byte[][] decode(byte[] batch) throws IOException {
        if (batch.length > MAX_BATCH) throw new IOException("Batch size");
        DataInputStream d = new DataInputStream(new ByteArrayInputStream(batch));
        int magic=d.readInt(); if (magic != MAGIC && magic != 0x564f5235) throw new IOException("Protocol");
        byte[][] data = {WireGuard.readField(d,1,WireGuard.MAX_FRAME),WireGuard.readField(d,1,WireGuard.MAX_FRAME)};
        if (d.read() != -1) throw new IOException("Trailing bytes");
        return data;
    }
    // ATT payload = MTU-3, five-byte fragment header. Message id unnecessary:
    // one ordered batch per GATT connection, reset on new START or disconnect.
    public static byte[] fragment(byte[] batch, int offset, int attPayload) {
        if (batch.length < 1 || batch.length > MAX_BATCH ||
            offset < 0 || offset >= batch.length || attPayload < 20 || attPayload > 512)
            throw new IllegalArgumentException("Fragment bounds");
        int n = Math.min(attPayload-5,batch.length-offset);
        byte[] f = new byte[n+5];
        f[0]=(byte)(offset == 0 ? 1 : 0);
        int value = offset == 0 ? batch.length : offset;
        for(int i=0;i<4;i++) f[1+i]=(byte)(value >>> (24-8*i));
        System.arraycopy(batch,offset,f,5,n);
        return f;
    }
    public static final class Receiver {
        private ByteArrayOutputStream buf;
        private int total;
        public synchronized void reset(){buf=null;total=0;}
        public synchronized byte[] accept(byte[] f) throws IOException {
            try {
                if(f.length<6 || f.length>512 || (f[0]!=0 && f[0]!=1)) throw new IOException("Fragment format");
                int v=0; for(int i=1;i<5;i++) v=(v<<8)|(f[i]&255);
                if(f[0]==1){
                    if(v<1 || v>MAX_BATCH) throw new IOException("Batch size");
                    buf=new ByteArrayOutputStream(Math.min(v,4096));total=v;
                } else if(buf==null || v!=buf.size()) throw new IOException("Fragment sequence");
                if(f.length-5>total-buf.size()) throw new IOException("Fragment overflow");
                buf.write(f,5,f.length-5);
                if(buf.size()==total){byte[] done=buf.toByteArray(); reset(); return done;}
                return null;
            } catch(IOException e){reset();throw e;}
        }
    }
}
