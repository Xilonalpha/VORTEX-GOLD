package com.chemscanner.omniscient.security;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.crypto.SecretWithEncapsulation;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.bouncycastle.pqc.crypto.mlkem.*;

/**
 * Experimental VXPR1 interactive mutually pinned session. No shared group key.
 * Fresh bidirectional ML-KEM contributions + transcript signatures + key confirmation.
 * Independent ordered symmetric send/receive chains, NOT Signal Double Ratchet.
 * No disk state, skipped keys, offline prekeys, or implicit fallback.
 */
public final class PrivateSession implements AutoCloseable {
    public static final int MAX_TEXT = 8192, MAX_RECORD = 16384, MAX_MESSAGES = 4096;
    private static final byte[] DOMAIN = ascii("VORTEX-PRIVATE-1");
    private static final int SIGN_PK=2592, KEM_PK=1568, KEM_CT=1568, SIG=4627;
    private final Chain send, receive;
    private final byte[] sessionId;
    private PrivateSession(byte[] sessionId, byte[] c2s, byte[] s2c, boolean client) {
        this.sessionId=sessionId.clone();
        send=new Chain(client?c2s:s2c, client?1:2);
        receive=new Chain(client?s2c:c2s, client?2:1);
    }
    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }
    private static byte[] hash(byte[] input) throws Exception { return MessageDigest.getInstance("SHA-256").digest(input); }
    private static byte[] transcript(byte[]... parts) throws Exception { return hash(WireGuard.fields(parts)); }
    private static void equal(byte[] a, byte[] b) throws GeneralSecurityException {
        if (!MessageDigest.isEqual(a,b)) throw new GeneralSecurityException("Private transcript/authentication mismatch");
    }
    private static byte[] random(SecureRandom rng) { byte[] b=new byte[32];rng.nextBytes(b);return b; }
    private static void wipe(byte[]... arrays) { for(byte[] b:arrays) if(b!=null) Arrays.fill(b,(byte)0); }
    private static byte[] fixed(DataInputStream d,int size) throws IOException { return WireGuard.readField(d,size,size); }
    private static DataInputStream reader(byte[] raw) { return new DataInputStream(new ByteArrayInputStream(raw)); }
    private static void end(DataInputStream d) throws IOException { if(d.available()!=0) throw new IOException("Trailing private record"); }
    private static void domain(DataInputStream d,String kind) throws Exception {
        equal(fixed(d,DOMAIN.length),DOMAIN); equal(fixed(d,kind.length()),ascii(kind));
    }
    private static byte[] sign(byte[] data,DilithiumPrivateKeyParameters sk) {
        DilithiumSigner signer=new DilithiumSigner(); signer.init(true,sk); return signer.generateSignature(data);
    }
    private static byte[] signed(byte[] body,DilithiumPrivateKeyParameters sk) throws Exception {
        return WireGuard.fields(body,sign(body,sk));
    }
    private static final class Signed {
        final byte[] body,sig;
        Signed(byte[] raw) throws IOException { DataInputStream d=reader(raw);body=WireGuard.readField(d,1,10000);sig=fixed(d,SIG);end(d); }
        void verify(byte[] pk) throws GeneralSecurityException {
            DilithiumSigner v=new DilithiumSigner();v.init(false,new DilithiumPublicKeyParameters(DilithiumParameters.dilithium5,pk));
            if(!v.verifySignature(body,sig)) throw new GeneralSecurityException("Private signature invalid");
        }
    }
    private static final class Hello {
        final byte[] pk,kem,ct;
        Hello(byte[] raw,String kind,String peer,String own,byte[] previous) throws Exception {
            Signed s=new Signed(raw);
            DataInputStream d=reader(s.body);
            domain(d,kind);pk=fixed(d,SIGN_PK);
            equal(ascii(ContactTrust.fingerprint(pk)),ascii(peer));equal(fixed(d,64),ascii(own));
            fixed(d,32);kem=fixed(d,KEM_PK);
            if(previous!=null) { equal(fixed(d,32),previous);ct=fixed(d,KEM_CT); } else ct=null;
            end(d);s.verify(pk);
        }
    }
    private static AsymmetricCipherKeyPair keyPair(SecureRandom rng) {
        MLKEMKeyPairGenerator g=new MLKEMKeyPairGenerator();
        g.init(new MLKEMKeyGenerationParameters(rng, MLKEMParameters.ml_kem_1024));return g.generateKeyPair();
    }
    private static SecretWithEncapsulation encaps(byte[] pk,SecureRandom rng) {
        return new MLKEMGenerator(rng).generateEncapsulated(new MLKEMPublicKeyParameters(MLKEMParameters.ml_kem_1024,pk));
    }
    private static byte[] decaps(AsymmetricCipherKeyPair pair,byte[] ct) {
        return new MLKEMExtractor((MLKEMPrivateKeyParameters)pair.getPrivate()).extractSecret(ct);
    }
    public static void writeRecord(DataOutputStream out,byte[] raw) throws IOException {
        if(raw.length<1||raw.length>MAX_RECORD) throw new IOException("Private frame limit");
        out.writeInt(raw.length);out.write(raw);out.flush();
    }
    public static byte[] readRecord(DataInputStream in) throws IOException { return WireGuard.readField(in,1,MAX_RECORD); }
    /** Both parties must supply a previously pinned, full 64-hex peer fingerprint. I/O deadlines are caller-owned. */
    public static PrivateSession handshake(boolean client,DataInputStream in,DataOutputStream out,
             DilithiumPublicKeyParameters pub,DilithiumPrivateKeyParameters priv,String peer,SecureRandom rng) throws Exception {
        ContactTrust.nodeId(peer);
        if(pub.getParameters()!=DilithiumParameters.dilithium5||priv.getParameters()!=DilithiumParameters.dilithium5)
            throw new GeneralSecurityException("Private identity algorithm");
        byte[] pk=pub.getEncoded();
        String own=ContactTrust.fingerprint(pk);
        if(own.equals(peer)) throw new GeneralSecurityException("Self session");
        byte[] a=null,b=null,prk=null,confirmA=null,confirmB=null,confirmDone=null,c2s=null,s2c=null,ikm=null;
        SecretWithEncapsulation generated=null;
        try {
            byte[] first,second,third;
            if(client) {
                AsymmetricCipherKeyPair ephemeral=keyPair(rng);
                byte[] epk=((MLKEMPublicKeyParameters)ephemeral.getPublic()).getEncoded();
                first=signed(WireGuard.fields(DOMAIN,ascii("C1"),pk,ascii(peer),random(rng),epk),priv);
                writeRecord(out,first);
                second=readRecord(in);
                Hello reply=new Hello(second,"S1",peer,own,transcript(first));
                a=decaps(ephemeral,reply.ct);
                generated=encaps(reply.kem,rng);b=generated.getSecret();
                third=signed(WireGuard.fields(DOMAIN,ascii("C2"),transcript(first,second),generated.getEncapsulation()),priv);
                writeRecord(out,third);
            } else {
                first=readRecord(in);Hello request=new Hello(first,"C1",peer,own,null);
                AsymmetricCipherKeyPair ephemeral=keyPair(rng);
                byte[] epk=((MLKEMPublicKeyParameters)ephemeral.getPublic()).getEncoded();
                generated=encaps(request.kem,rng);a=generated.getSecret();
                second=signed(WireGuard.fields(DOMAIN,ascii("S1"),pk,ascii(peer),random(rng),epk,transcript(first),generated.getEncapsulation()),priv);
                writeRecord(out,second);
                third=readRecord(in);Signed finish=new Signed(third);
                DataInputStream d=reader(finish.body);domain(d,"C2");equal(fixed(d,32),transcript(first,second));
                byte[] ct=fixed(d,KEM_CT);end(d);finish.verify(request.pk);
                b=decaps(ephemeral,ct);
            }
            // HKDF-SHA256 extract, then independent one-block expand labels (RFC 5869).
            byte[] id=transcript(first,second,third);
            ikm=WireGuard.fields(a,b);
            prk=WireGuard.derive(id,ikm);
            confirmA=expand(prk,"client confirmation",id);
            confirmB=expand(prk,"server confirmation",id);
            confirmDone=expand(prk,"server accepted client confirmation",id);
            c2s=expand(prk,"client to server chain",id);s2c=expand(prk,"server to client chain",id);
            byte[] tagA=WireGuard.derive(confirmA,id),tagB=WireGuard.derive(confirmB,id);
            byte[] done=WireGuard.derive(confirmDone,WireGuard.fields(id,tagA,tagB));
            if(client) { equal(readRecord(in),tagB);writeRecord(out,tagA);equal(readRecord(in),done); }
            else { writeRecord(out,tagB);equal(readRecord(in),tagA);writeRecord(out,done); }
            return new PrivateSession(id,c2s,s2c,client);
        } finally {
            wipe(a,b,prk,confirmA,confirmB,confirmDone,c2s,s2c,ikm);
            if(generated!=null) generated.destroy();
        }
    }
    private static byte[] expand(byte[] prk,String label,byte[] id) throws Exception {
        byte[] info=WireGuard.fields(DOMAIN,ascii(label),id);
        byte[] input=Arrays.copyOf(info,info.length+1);input[info.length]=1;
        return WireGuard.derive(prk,input);
    }
    public byte[] sessionId() { return sessionId.clone(); }
    public byte[] seal(byte[] plaintext) throws Exception { return send.seal(plaintext,sessionId); }
    public byte[] open(byte[] record) throws Exception { return receive.open(record,sessionId); }
    @Override public void close() { send.close();receive.close(); }
    private static final class Chain {
        private byte[] key;
        private long counter;
        private final int direction;
        Chain(byte[] key,int dir) { this.key=key.clone();direction=dir; }
        private void ready() throws GeneralSecurityException {
            if(key==null||counter>=MAX_MESSAGES) throw new GeneralSecurityException("Private session closed or exhausted");
        }
        private byte[] header(byte[] id,long seq) throws IOException {
            return WireGuard.fields(DOMAIN,ascii("MSG"),id,new byte[]{(byte)direction},ByteBuffer.allocate(8).putLong(seq).array());
        }
        private byte[] crypt(int mode,byte[] messageKey,byte[] aad,byte[] data) throws Exception {
            // Fixed unique counter nonce within each directional chain. Each message also has a distinct AES key.
            byte[] nonce=ByteBuffer.allocate(12).putInt(direction).putLong(counter).array();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode,new SecretKeySpec(messageKey,"AES"),new GCMParameterSpec(128,nonce));
            cipher.updateAAD(aad);return cipher.doFinal(data);
        }
        private void advance(byte[] next) { wipe(key);key=next;counter++; }
        synchronized byte[] seal(byte[] message,byte[] id) throws Exception {
            ready();if(message==null||message.length<1||message.length>MAX_TEXT)throw new IOException("Private plaintext size");
            byte[] mk=null,next=null;
            try {
                byte[] aad=header(id,counter);mk=WireGuard.derive(key,ascii("VXPR1 message"));next=WireGuard.derive(key,ascii("VXPR1 next"));
                byte[] ct=crypt(Cipher.ENCRYPT_MODE,mk,aad,message);
                byte[] record=WireGuard.fields(aad,ct);
                advance(next);next=null;return record;
            } finally { wipe(mk,next); }
        }
        synchronized byte[] open(byte[] record,byte[] id) throws Exception {
            ready();if(record==null||record.length>MAX_RECORD)throw new IOException("Private frame size");
            DataInputStream d=reader(record);byte[] aad=WireGuard.readField(d,1,256);
            equal(aad,header(id,counter));byte[] ct=WireGuard.readField(d,17,MAX_TEXT+16);end(d);
            byte[] mk=null,next=null;
            try {
                mk=WireGuard.derive(key,ascii("VXPR1 message"));next=WireGuard.derive(key,ascii("VXPR1 next"));
                byte[] message=crypt(Cipher.DECRYPT_MODE,mk,aad,ct);
                // Failed authentication never consumes chain state.
                advance(next);next=null;return message;
            } finally { wipe(mk,next); }
        }
        synchronized void close() { wipe(key);key=null; }
    }
}
