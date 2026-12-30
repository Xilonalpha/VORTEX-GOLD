package com.chemscanner.omniscient.transport;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class AwareWire {
    static final int PORT=8890;
    static final int TOKEN_BYTES=32;
    private static final SecureRandom RNG=new SecureRandom();
    private AwareWire(){}
    private static byte[] mac(String room,String secret,String domain,byte[] nonce){
        try {
            Mac m=Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
            m.update(("VORTEX-AWARE-1/"+domain+"\0").getBytes(StandardCharsets.UTF_8));
            byte[] r=room.getBytes(StandardCharsets.UTF_8);
            m.update(new byte[]{(byte)(r.length>>>24),(byte)(r.length>>>16),(byte)(r.length>>>8),(byte)r.length});
            m.update(r);return m.doFinal(nonce);
        }catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    private static String hex(byte[] b,int length){
        StringBuilder s=new StringBuilder(length*2);
        for(int i=0;i<length;i++){int n=b[i]&255;s.append("0123456789abcdef".charAt(n>>>4)).append("0123456789abcdef".charAt(n&15));}
        return s.toString();
    }
    static String service(String room,String secret){return "vortex-"+hex(mac(room,secret,"discovery",new byte[0]),12);}
    static String psk(String room,String secret){return hex(mac(room,secret,"ndp",new byte[0]),31);}
    static byte[] request(String room,String secret){
        byte[] nonce=new byte[16];RNG.nextBytes(nonce);return token(room,secret,"request",nonce);
    }
    private static byte[] token(String room,String secret,String domain,byte[] nonce){
        byte[] out=Arrays.copyOf(nonce,TOKEN_BYTES);
        System.arraycopy(mac(room,secret,domain,nonce),0,out,16,16);return out;
    }
    static boolean validRequest(String room,String secret,byte[] req){
        return req!=null&&req.length==TOKEN_BYTES&&MessageDigest.isEqual(req,token(room,secret,"request",Arrays.copyOf(req,16)));
    }
    static byte[] reply(String room,String secret,byte[] req){
        if(!validRequest(room,secret,req))throw new IllegalArgumentException("Invalid request");
        return token(room,secret,"reply",Arrays.copyOf(req,16));
    }
    static boolean validReply(String room,String secret,byte[] req,byte[] rep){
        return validRequest(room,secret,req)&&rep!=null&&MessageDigest.isEqual(reply(room,secret,req),rep);
    }
    static void write(DataOutputStream out,byte[] batch,int max)throws IOException{
        if(batch.length<1||batch.length>max)throw new IOException("frame length");
        out.writeInt(batch.length);out.write(batch);out.flush();
    }
    static byte[] read(DataInputStream in,int max)throws IOException{
        int n=in.readInt();if(n<1||n>max)throw new IOException("frame length");
        byte[] b=new byte[n];in.readFully(b);return b;
    }
}
