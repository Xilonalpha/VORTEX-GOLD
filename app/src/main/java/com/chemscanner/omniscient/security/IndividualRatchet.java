package com.chemscanner.omniscient.security;

import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.SecretWithEncapsulation;
import org.bouncycastle.pqc.crypto.mlkem.*;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/**
 * R06 individual KEM + bounded directional chain. NOT the Signal/PQXDH double ratchet.
 * Authenticated sender and advertised recipient key must be verified by the outer
 * OMEGA signature before use. Recipient key is random and held only in RAM.
 * Every 16 messages a fresh ML-KEM encapsulation starts a new directional chain.
 * No post-compromise security or full forward secrecy is claimed.
 */
public final class IndividualRatchet {
    public static final int KEY_BYTES=1568, CT_BYTES=1568, MAX_PLAIN=3072, LIMIT=16;
    static final int HEADER=4+CT_BYTES+1+12;
    private static final int MAGIC=0x56523649;
    private static final SecureRandom RNG=new SecureRandom();
    private static final byte[] MSG="VORTEX-R06-individual-message".getBytes(StandardCharsets.US_ASCII),
        NEXT="VORTEX-R06-individual-chain".getBytes(StandardCharsets.US_ASCII);
    private IndividualRatchet(){}
    public static AsymmetricCipherKeyPair generate(){
        MLKEMKeyPairGenerator g=new MLKEMKeyPairGenerator();
        g.init(new MLKEMKeyGenerationParameters(RNG,MLKEMParameters.ml_kem_1024));
        return g.generateKeyPair();
    }
    private static byte[] context(String from,String to,byte[] ct)throws Exception{
        return WireGuard.fields("VORTEX-R06-INDIVIDUAL".getBytes(StandardCharsets.US_ASCII),
            from.getBytes(StandardCharsets.UTF_8),to.getBytes(StandardCharsets.UTF_8),ct);
    }
    private static byte[] crypt(int mode,byte[] key,byte[] nonce,byte[] aad,byte[] value)throws Exception{
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));c.updateAAD(aad);
        return c.doFinal(value);
    }
    private static byte[] advance(byte[] key)throws Exception{return WireGuard.derive(key,NEXT);}
    private static void wipe(byte[] key){if(key!=null)Arrays.fill(key,(byte)0);}
    public static final class Sender {
        private final String from,to;
        private final MLKEMPublicKeyParameters peer;
        private byte[] ct,chain;
        private int index=LIMIT;
        public Sender(String from,String to,byte[] publicKey){
            if(publicKey.length!=KEY_BYTES)throw new IllegalArgumentException("key");
            this.from=from;this.to=to;peer=new MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_1024,publicKey);
        }
        public synchronized void clear(){wipe(chain);chain=null;index=LIMIT;}
        public synchronized byte[] seal(byte[] plain)throws Exception{
            if(plain.length<1||plain.length>MAX_PLAIN)throw new IllegalArgumentException("size");
            if(index>=LIMIT){
                clear();
                SecretWithEncapsulation s=new MLKEMGenerator(RNG).generateEncapsulated(peer);
                byte[] ss=s.getSecret();
                try{ct=s.getEncapsulation();chain=WireGuard.derive(ss,context(from,to,ct));index=0;}
                finally{wipe(ss);s.destroy();}
            }
            byte[] nonce=new byte[12];RNG.nextBytes(nonce);
            byte[] header=ByteBuffer.allocate(HEADER).putInt(MAGIC).put(ct).put((byte)index).put(nonce).array();
            byte[] key=WireGuard.derive(chain,MSG);
            try{
                byte[] cipher=crypt(Cipher.ENCRYPT_MODE,key,nonce,WireGuard.fields(context(from,to,ct),header),plain);
                byte[] next=advance(chain);wipe(chain);chain=next;index++;
                return ByteBuffer.allocate(header.length+cipher.length).put(header).put(cipher).array();
            }finally{wipe(key);}
        }
    }
    private static final class Session{
        byte[] chain;int next;int used;
        final Map<Integer,byte[]> skipped=new HashMap<>();
        long updated;
        Session(byte[] root,long timestamp){chain=root;updated=timestamp;}
        void clear(){wipe(chain);skipped.values().forEach(IndividualRatchet::wipe);skipped.clear();}
    }
    public static final class Receiver{
        private final MLKEMPrivateKeyParameters key;
        private final String to;
        private final Map<String,Session> sessions=new LinkedHashMap<>();
        public Receiver(String to,MLKEMPrivateKeyParameters key){this.to=to;this.key=key;}
        public synchronized void clear(){sessions.values().forEach(Session::clear);sessions.clear();}
        public synchronized byte[] open(String from,byte[] packet,long now)throws Exception{
            if(packet.length<HEADER+17||packet.length>HEADER+MAX_PLAIN+16)throw new GeneralSecurityException("size");
            ByteBuffer b=ByteBuffer.wrap(packet);if(b.getInt()!=MAGIC)throw new GeneralSecurityException("version");
            byte[] ct=new byte[CT_BYTES],nonce=new byte[12];b.get(ct);int index=b.get()&255;b.get(nonce);
            if(index>=LIMIT)throw new GeneralSecurityException("counter");
            byte[] ctx=context(from,to,ct);
            String id=Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(ctx));
            sessions.entrySet().removeIf(e->{if(now-e.getValue().updated>600000){e.getValue().clear();return true;}return false;});
            Session s=sessions.get(id);
            boolean fresh=s==null;
            if(fresh){
                if(sessions.size()>=256)throw new GeneralSecurityException("session quota");
                byte[] ss=new MLKEMExtractor(key).extractSecret(ct);
                try{s=new Session(WireGuard.derive(ss,ctx),now);}finally{wipe(ss);}
            }
            if((s.used&(1<<index))!=0)throw new GeneralSecurityException("replay");
            byte[] mk=null,staged=null;
            Map<Integer,byte[]> newSkipped=new HashMap<>();
            try{
                if(index<s.next){
                    mk=s.skipped.get(index);
                    if(mk==null)throw new GeneralSecurityException("old key");
                    mk=mk.clone();
                } else {
                    staged=s.chain.clone();
                    for(int i=s.next;i<=index;i++){
                        byte[] m=WireGuard.derive(staged,MSG);byte[] next=advance(staged);wipe(staged);staged=next;
                        if(i==index)mk=m;else newSkipped.put(i,m);
                    }
                }
                byte[] plain=crypt(Cipher.DECRYPT_MODE,mk,nonce,WireGuard.fields(ctx,Arrays.copyOf(packet,HEADER)),Arrays.copyOfRange(packet,HEADER,packet.length));
                if(index<s.next)wipe(s.skipped.remove(index));
                else{wipe(s.chain);s.chain=staged;staged=null;s.next=index+1;s.skipped.putAll(newSkipped);newSkipped.clear();}
                s.used|=1<<index;s.updated=now;
                if(fresh)sessions.put(id,s);
                return plain;
            }catch(Exception e){if(fresh)s.clear();throw e;}
            finally{wipe(mk);wipe(staged);newSkipped.values().forEach(IndividualRatchet::wipe);}
        }
    }
}
