package com.chemscanner.omniscient.security;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;
import org.bouncycastle.crypto.SecretWithEncapsulation;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.bouncycastle.pqc.crypto.mlkem.*;

/** Signed store-carry-forward records. Transport group receipt is never an endpoint receipt. */
public final class RelayPacket {
    public static final int CARD=1, DATA=2, ACK=3, MAX_TEXT=512, MAX_PACKET=12288;
    public static final long TTL=86400000L, SKEW=300000L;
    private static final byte[] DOMAIN="VORTEX-R075-RELAY-1".getBytes(StandardCharsets.US_ASCII);
    private static final SecureRandom RNG=new SecureRandom();
    public final int kind;
    public final String from,to;
    public final long created;
    private final byte[] room,nonce,publicKey,payload,encoded;
    private RelayPacket(int kind,String from,String to,long created,byte[] room,byte[] nonce,byte[] publicKey,byte[] payload,byte[] encoded){
        this.kind=kind;this.from=from;this.to=to;this.created=created;this.room=room;this.nonce=nonce;this.publicKey=publicKey;this.payload=payload;this.encoded=encoded;
    }
    public static byte[] room(String secret)throws Exception{
        if(secret.length()<16)throw new GeneralSecurityException("room key");
        return WireGuard.derive(secret.getBytes(StandardCharsets.UTF_8),DOMAIN);
    }
    public static boolean fresh(long created,long now){return created>=now-TTL&&created<=now+SKEW;}
    public byte[] encoded(){return encoded.clone();}
    public byte[] publicKey(){return publicKey.clone();}
    public byte[] payload(){return payload.clone();}
    public byte[] hash()throws Exception{return MessageDigest.getInstance("SHA-256").digest(encoded);}
    public String id()throws Exception{return Base64.getUrlEncoder().withoutPadding().encodeToString(hash());}
    private static byte[] ascii(String s){return s.getBytes(StandardCharsets.US_ASCII);}
    private static boolean node(String s){return s.matches("X_[0-9a-f]{32}");}
    private static byte[] random(int n){byte[] b=new byte[n];RNG.nextBytes(b);return b;}
    private static byte[] header(int kind,byte[] room,long created,byte[] nonce,byte[] pk,String to)throws Exception{
        return WireGuard.fields(DOMAIN,new byte[]{(byte)kind},room,ByteBuffer.allocate(8).putLong(created).array(),nonce,pk,ascii(to));
    }
    private static RelayPacket sign(int kind,byte[] room,long now,byte[] nonce,DilithiumPublicKeyParameters pub,DilithiumPrivateKeyParameters priv,String to,byte[] payload)throws Exception{
        byte[] body=WireGuard.fields(header(kind,room,now,nonce,pub.getEncoded(),to),payload);
        DilithiumSigner signer=new DilithiumSigner();signer.init(true,priv);
        return parse(WireGuard.fields(body,signer.generateSignature(body)),room,now);
    }
    public static RelayPacket card(byte[] room,long now,DilithiumPublicKeyParameters pub,DilithiumPrivateKeyParameters priv,byte[] kem)throws Exception{
        return sign(CARD,room,now,random(16),pub,priv,"",kem);
    }
    private static byte[] crypt(int mode,byte[] ss,byte[] ct,byte[] iv,byte[] aad,byte[] input)throws Exception{
        byte[] key=WireGuard.derive(ss,WireGuard.fields(DOMAIN,ct,aad));
        try{Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));c.updateAAD(aad);return c.doFinal(input);}
        finally{Arrays.fill(key,(byte)0);}
    }
    public static RelayPacket data(byte[] room,long now,DilithiumPublicKeyParameters pub,DilithiumPrivateKeyParameters priv,RelayPacket recipient,byte[] plain)throws Exception{
        if(recipient.kind!=CARD||!Arrays.equals(room,recipient.room)||!fresh(recipient.created,now)||plain.length<1||plain.length>MAX_TEXT)throw new GeneralSecurityException("recipient/text");
        byte[] nonce=random(16),iv=random(12);
        byte[] h=header(DATA,room,now,nonce,pub.getEncoded(),recipient.from);
        SecretWithEncapsulation kem=new MLKEMGenerator(RNG).generateEncapsulated(new MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_1024,recipient.payload));
        byte[] ss=kem.getSecret();
        try{byte[] ct=kem.getEncapsulation();return sign(DATA,room,now,nonce,pub,priv,recipient.from,WireGuard.fields(ct,iv,crypt(Cipher.ENCRYPT_MODE,ss,ct,iv,h,plain)));}
        finally{Arrays.fill(ss,(byte)0);kem.destroy();}
    }
    public byte[] open(String local,MLKEMPrivateKeyParameters key)throws Exception{
        if(kind!=DATA||!to.equals(local))throw new GeneralSecurityException("destination");
        DataInputStream d=new DataInputStream(new ByteArrayInputStream(payload));
        byte[] ct=WireGuard.readField(d,1568,1568),iv=WireGuard.readField(d,12,12),cipher=WireGuard.readField(d,17,MAX_TEXT+16);
        if(d.read()!=-1)throw new IOException("trailing");
        byte[] ss=new MLKEMExtractor(key).extractSecret(ct);
        try{return crypt(Cipher.DECRYPT_MODE,ss,ct,iv,header(kind,room,created,nonce,publicKey,to),cipher);}
        finally{Arrays.fill(ss,(byte)0);}
    }
    public static RelayPacket ack(RelayPacket data,long now,DilithiumPublicKeyParameters pub,DilithiumPrivateKeyParameters priv)throws Exception{
        if(data.kind!=DATA||!fresh(data.created,now)||!data.to.equals(WireGuard.nodeId(pub.getEncoded())))throw new GeneralSecurityException("not recipient");
        return sign(ACK,data.room,now,random(16),pub,priv,data.from,data.hash());
    }
    public boolean acknowledges(RelayPacket data)throws Exception{
        return kind==ACK&&data.kind==DATA&&from.equals(data.to)&&to.equals(data.from)&&Arrays.equals(room,data.room)&&MessageDigest.isEqual(payload,data.hash());
    }
    public static RelayPacket parse(byte[] packet,byte[] expectedRoom,long now)throws Exception{
        if(packet.length<1||packet.length>MAX_PACKET||expectedRoom.length!=32)throw new IOException("size");
        DataInputStream frame=new DataInputStream(new ByteArrayInputStream(packet));
        byte[] body=WireGuard.readField(frame,1,MAX_PACKET),sig=WireGuard.readField(frame,4627,4627);
        if(frame.read()!=-1)throw new IOException("trailing");
        DataInputStream b=new DataInputStream(new ByteArrayInputStream(body));
        byte[] h=WireGuard.readField(b,1,4096),payload=WireGuard.readField(b,1,2200);
        if(b.read()!=-1)throw new IOException("trailing body");
        DataInputStream d=new DataInputStream(new ByteArrayInputStream(h));
        if(!Arrays.equals(WireGuard.readField(d,DOMAIN.length,DOMAIN.length),DOMAIN))throw new IOException("domain");
        int kind=WireGuard.readField(d,1,1)[0]&255;
        byte[] room=WireGuard.readField(d,32,32);long created=ByteBuffer.wrap(WireGuard.readField(d,8,8)).getLong();
        byte[] nonce=WireGuard.readField(d,16,16),pk=WireGuard.readField(d,2592,2592);
        String to=new String(WireGuard.readField(d,0,34),StandardCharsets.US_ASCII);
        if(d.read()!=-1||!Arrays.equals(room,expectedRoom)||!fresh(created,now))throw new IOException("room/time");
        String from=WireGuard.nodeId(pk);
        if(kind==CARD){if(!to.isEmpty()||payload.length!=1568)throw new IOException("card");new MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_1024,payload);}
        else if(kind==DATA){if(!node(to)||to.equals(from)||payload.length<1609||payload.length>2120)throw new IOException("data");}
        else if(kind==ACK){if(!node(to)||to.equals(from)||payload.length!=32)throw new IOException("ack");}
        else throw new IOException("type");
        DilithiumSigner verifier=new DilithiumSigner();verifier.init(false,new DilithiumPublicKeyParameters(DilithiumParameters.dilithium5,pk));
        if(!verifier.verifySignature(body,sig))throw new GeneralSecurityException("signature");
        return new RelayPacket(kind,from,to,created,room,nonce,pk,payload,packet.clone());
    }
}
