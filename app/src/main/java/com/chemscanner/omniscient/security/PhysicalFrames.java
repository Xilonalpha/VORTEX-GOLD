package com.chemscanner.omniscient.security;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.zip.CRC32;

/** Bounded unordered data frames shared by the acoustic and screen/camera routes. 
 * CRC detects transmission errors; the application verifies authentication separately. */
public final class PhysicalFrames {
    public static final int MAX = 65536, CHUNK = 512, HEADER = 28, MAX_FRAME = HEADER + CHUNK;
    private static final int MAGIC = 0x56365048;
    private PhysicalFrames() {}
    public static byte[] digest(byte[] d) {
        try { return Arrays.copyOf(MessageDigest.getInstance("SHA-256").digest(d), 16); }
        catch (Exception e) { throw new IllegalStateException(e); }
    }
    public static byte[][] split(byte[] data) {
        if(data.length < 1 || data.length > MAX) throw new IllegalArgumentException("physical size");
        int count=(data.length+CHUNK-1)/CHUNK;
        byte[][] frames=new byte[count][];
        byte[] id=digest(data);
        for(int i=0;i<count;i++) {
            int n=Math.min(CHUNK,data.length-i*CHUNK);
            ByteBuffer b=ByteBuffer.allocate(HEADER+n);
            b.putInt(MAGIC).put(id).putInt(data.length).putShort((short)i).put(data,i*CHUNK,n);
            CRC32 crc=new CRC32(); crc.update(b.array(),0,b.position());
            b.putShort((short)crc.getValue());
            frames[i]=b.array();
        }
        return frames;
    }
    public static final class Receiver {
        private byte[] id, data;
        private boolean[] seen;
        private int received;
        private long started;
        public synchronized void reset(){ id=null;data=null;seen=null;received=0;started=0; }
        public synchronized int received(){return received;}
        public synchronized int count(){return seen==null?0:seen.length;}
        public synchronized byte[] accept(byte[] frame,long now) {
            if(frame.length<=HEADER||frame.length>MAX_FRAME) return null;
            ByteBuffer b=ByteBuffer.wrap(frame);
            if(b.getInt()!=MAGIC)return null;
            byte[] key=new byte[16]; b.get(key);
            int total=b.getInt(), index=b.getShort()&65535, n=frame.length-HEADER;
            if(total<1||total>MAX||index>=(total+CHUNK-1)/CHUNK||n!=Math.min(CHUNK,total-index*CHUNK))return null;
            CRC32 crc=new CRC32();crc.update(frame,0,frame.length-2);
            if((ByteBuffer.wrap(frame,frame.length-2,2).getShort()&65535)!=((int)crc.getValue()&65535))return null;
            if(id!=null && now-started>300000)reset();
            if(id==null) {id=key;data=new byte[total];seen=new boolean[(total+CHUNK-1)/CHUNK];started=now;}
            if(!Arrays.equals(id,key)||total!=data.length)return null;
            if(seen[index])return null;
            System.arraycopy(frame,26,data,index*CHUNK,n);seen[index]=true;received++;
            if(received==seen.length){
                byte[] result=data;byte[] expected=id;reset();
                return MessageDigest.isEqual(expected,digest(result))?result:null;
            }
            return null;
        }
    }
}
