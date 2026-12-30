package com.chemscanner.omniscient.transport;
import com.chemscanner.omniscient.security.NearbyReceipt;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Separate bounded binary protocol on the voluntary public test broker. No plaintext message. */
public final class NtnWire {
    private NtnWire(){}
    public static final int MAX=65536;
    public static byte[] data(byte[] batch) throws IOException {
        if(batch.length<1||batch.length>MAX)throw new IOException("size");
        ByteArrayOutputStream b=new ByteArrayOutputStream();
        b.write(0x4e); b.write(0x37); b.write(1);
        try(GZIPOutputStream z=new GZIPOutputStream(b)){z.write(batch);}
        byte[] out=b.toByteArray();if(out.length>MAX+128)throw new IOException("compressed size");
        return out;
    }
    public static byte[] decode(byte[] record) throws IOException {
        if(record.length<4||record.length>MAX+128||record[0]!=0x4e||record[1]!=0x37||record[2]!=1)throw new IOException("record");
        try(GZIPInputStream z=new GZIPInputStream(new ByteArrayInputStream(record,3,record.length-3))){
            ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[2048];
            int n;while((n=z.read(buf))!=-1){if(out.size()+n>MAX)throw new IOException("inflated size");out.write(buf,0,n);}
            if(out.size()==0)throw new IOException("empty");return out.toByteArray();
        }
    }
    public static byte[] ack(byte[] batch,byte[] tag)throws Exception {
        if(tag.length!=NearbyReceipt.SIZE)throw new IOException("tag");
        ByteArrayOutputStream b=new ByteArrayOutputStream();b.write(0x4e);b.write(0x37);b.write(2);
        b.write(NearbyReceipt.digest(batch));b.write(tag);return b.toByteArray();
    }
    public static byte[] verifiedAck(String secret,byte[] batch,byte[] record)throws Exception{
        if(record.length!=51||record[0]!=0x4e||record[1]!=0x37||record[2]!=2)return null;
        if(!MessageDigest.isEqual(NearbyReceipt.digest(batch),Arrays.copyOfRange(record,3,35)))return null;
        byte[] tag=Arrays.copyOfRange(record,35,51);
        return NearbyReceipt.matches(secret,batch,tag)?tag:null;
    }
    public static String topic(String group,String secret)throws Exception{
        if(secret.length()<16)throw new IllegalArgumentException("strong room secret required");
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
        byte[] digest=mac.doFinal(("VORTEX-NTN-R72|"+group).getBytes(StandardCharsets.UTF_8));
        StringBuilder s=new StringBuilder("vortex/test/ntn7/");
        for(byte v:digest)s.append(String.format(java.util.Locale.ROOT,"%02x",v&255));return s.toString();
    }
}
