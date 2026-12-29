package com.chemscanner.omniscient.transport;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.zip.CRC32;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Audible half-duplex modem framing; CRC is error detection, not authentication.
 * The application accepts data only through the PQ envelope verifier. */
public final class AcousticFrames {
    public static final int DATA=1, RECEIPT=2, PARITY=3, CHUNK=128, MAX_DATA=12288, TAG=32, BLOCK=8;
    public static final int FRAME_BYTES=1+8+2+2+CHUNK+4;
    public static final long TTL_MS=150000;
    public static final int MAX_FRAMES=MAX_DATA/CHUNK+(MAX_DATA/CHUNK+BLOCK-1)/BLOCK;
    private static final byte[] DOMAIN="VORTEX-ACOUSTIC-RECEIPT-V1\u0000".getBytes(StandardCharsets.US_ASCII);
    private AcousticFrames(){}
    public static final class Frame {
        public final int kind,total,index;
        public final long id;
        private final byte[] part;
        Frame(int kind,long id,int total,int index,byte[] part){
            this.kind=kind;this.id=id;this.total=total;this.index=index;this.part=part;
        }
    }
    public static final class Transfer {
        public final int kind;
        public final byte[] bytes;
        Transfer(int kind,byte[] bytes){this.kind=kind;this.bytes=bytes;}
    }
    private static boolean valid(int kind,int total) {
        return kind==DATA ? total>0&&total<=MAX_DATA : kind==RECEIPT&&total==TAG;
    }
    public static int frameCount(int kind,int size){
        if(!valid(kind,size))throw new IllegalArgumentException("Invalid acoustic transfer");
        int data=(size+CHUNK-1)/CHUNK;
        return kind==DATA?data+(data+BLOCK-1)/BLOCK:data;
    }
    private static byte[] frame(int kind,long id,int total,int index,byte[] part,int offset,int size){
        byte[] frame=new byte[FRAME_BYTES];ByteBuffer b=ByteBuffer.wrap(frame);
        b.put((byte)kind).putLong(id).putShort((short)total).putShort((short)index);b.put(part,offset,size);
        CRC32 crc=new CRC32();crc.update(frame,0,FRAME_BYTES-4);
        b.position(FRAME_BYTES-4);b.putInt((int)crc.getValue());return frame;
    }
    public static List<byte[]> encode(int kind,byte[] bytes,long id){
        if(bytes==null||!valid(kind,bytes.length))throw new IllegalArgumentException("Invalid acoustic transfer");
        List<byte[]> result=new ArrayList<>();byte[] parity=new byte[CHUNK];
        int count=(bytes.length+CHUNK-1)/CHUNK;
        for(int i=0;i<count;i++){
            int size=Math.min(CHUNK,bytes.length-i*CHUNK);
            result.add(frame(kind,id,bytes.length,i,bytes,i*CHUNK,size));
            if(kind==DATA){
                for(int j=0;j<size;j++)parity[j]^=bytes[i*CHUNK+j];
                if((i+1)%BLOCK==0||i+1==count){
                    result.add(frame(PARITY,id,bytes.length,i/BLOCK,parity,0,CHUNK));Arrays.fill(parity,(byte)0);
                }
            }
        }
        return result;
    }
    public static Frame decode(byte[] bytes){
        if(bytes==null||bytes.length!=FRAME_BYTES)return null;
        CRC32 crc=new CRC32();crc.update(bytes,0,FRAME_BYTES-4);
        ByteBuffer b=ByteBuffer.wrap(bytes);
        int kind=b.get()&255;long id=b.getLong();int total=b.getShort()&65535,index=b.getShort()&65535;
        int count=(total+CHUNK-1)/CHUNK;
        if(!valid(kind==PARITY?DATA:kind,total)||index>=(kind==PARITY?(count+BLOCK-1)/BLOCK:count)||
                ByteBuffer.wrap(bytes,FRAME_BYTES-4,4).getInt()!=(int)crc.getValue())return null;
        int n=kind==PARITY?CHUNK:Math.min(CHUNK,total-index*CHUNK);
        byte[] part=new byte[n];b.get(part);
        for(int j=n;j<CHUNK;j++)if(b.get()!=0)return null;
        return new Frame(kind,id,total,index,part);
    }
    public static final class Assembler {
        private Frame first;
        private byte[][] parts,parity;
        private int received,kind;
        private long started;
        private final Set<Long> finished=new LinkedHashSet<>();
        public Transfer accept(Frame f,long now){
            if(f==null||now<0||finished.contains(f.id))return null;
            if(first!=null&&(now<started||now-started>=TTL_MS))reset();
            if(first==null){
                first=f;started=now;kind=f.kind==PARITY?DATA:f.kind;
                parts=new byte[(f.total+CHUNK-1)/CHUNK][];parity=new byte[(parts.length+BLOCK-1)/BLOCK][];received=0;
            }
            if(f.id!=first.id||(f.kind==PARITY?DATA:f.kind)!=kind||f.total!=first.total)return null;
            int block=f.kind==PARITY?f.index:f.index/BLOCK;
            byte[][] target=f.kind==PARITY?parity:parts;
            if(target[f.index]!=null){
                if(!Arrays.equals(target[f.index],f.part)){remember(f.id);reset();}
                return null;
            }
            target[f.index]=f.part.clone();if(f.kind!=PARITY)received++;
            if(kind==DATA&&parity[block]!=null){
                int missing=-1,count=0,from=block*BLOCK,to=Math.min(parts.length,from+BLOCK);
                for(int i=from;i<to;i++)if(parts[i]==null){missing=i;count++;}
                if(count==1){
                    byte[] recovered=parity[block].clone();
                    for(int i=from;i<to;i++)if(i!=missing)for(int j=0;j<parts[i].length;j++)recovered[j]^=parts[i][j];
                    int size=Math.min(CHUNK,first.total-missing*CHUNK);
                    for(int j=size;j<CHUNK;j++)if(recovered[j]!=0){remember(f.id);reset();return null;}
                    parts[missing]=Arrays.copyOf(recovered,size);received++;
                }
            }
            if(received!=parts.length)return null;
            byte[] raw=new byte[first.total];int at=0;
            for(byte[] part:parts){System.arraycopy(part,0,raw,at,part.length);at+=part.length;}
            Transfer t=new Transfer(kind,raw);remember(f.id);reset();return t;
        }
        public int received(){return received;}
        public int expected(){return parts==null?0:parts.length;}
        private void remember(long id){if(finished.size()>=16)finished.remove(finished.iterator().next());finished.add(id);}
        private void reset(){first=null;parts=null;parity=null;received=0;}
    }
    public static byte[] receipt(byte[] root,byte[] raw)throws GeneralSecurityException{
        if(root==null||root.length!=32||raw==null||raw.length<1||raw.length>MAX_DATA)throw new IllegalArgumentException("Invalid receipt");
        Mac mac=Mac.getInstance("HmacSHA256");mac.init(new SecretKeySpec(root,"HmacSHA256"));
        mac.update(DOMAIN);return mac.doFinal(MessageDigest.getInstance("SHA-256").digest(raw));
    }
    public static boolean matches(byte[] expected,byte[] got){
        return expected!=null&&got!=null&&expected.length==TAG&&got.length==TAG&&MessageDigest.isEqual(expected,got);
    }
}
