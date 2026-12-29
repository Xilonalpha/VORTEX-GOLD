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
import org.bouncycastle.pqc.crypto.util.PrivateKeyFactory;
import org.bouncycastle.pqc.crypto.util.PublicKeyFactory;
import org.bouncycastle.pqc.crypto.util.PrivateKeyInfoFactory;
import org.bouncycastle.pqc.crypto.util.SubjectPublicKeyInfoFactory;

/** CE v2 group-key envelope. Experimental group PSK protocol: not individual E2EE or forward secrecy. */
public final class PqEnvelope {
    private static final byte[] DOMAIN = "VORTEX-CE-V2".getBytes(StandardCharsets.UTF_8);
    private static final byte[] AES_DOMAIN = "VORTEX-CE-AES".getBytes(StandardCharsets.UTF_8);
    private PqEnvelope() {}
    public static AsymmetricCipherKeyPair newIdentity(SecureRandom rng) {
        DilithiumKeyPairGenerator gen = new DilithiumKeyPairGenerator();
        gen.init(new DilithiumKeyGenerationParameters(rng, DilithiumParameters.dilithium5));
        return gen.generateKeyPair();
    }
    /** PKCS#8 + SPKI stored only through an authenticated local keystore wrapper. */
    public static byte[] encodeIdentity(AsymmetricCipherKeyPair pair) throws IOException {
        return WireGuard.fields(PrivateKeyInfoFactory.createPrivateKeyInfo(pair.getPrivate()).getEncoded(),
                SubjectPublicKeyInfoFactory.createSubjectPublicKeyInfo(pair.getPublic()).getEncoded());
    }
    public static AsymmetricCipherKeyPair restoreIdentity(byte[] encoded) throws Exception {
        if(encoded.length > 32768) throw new IOException("Identity size");
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(encoded));
        byte[] privBytes=WireGuard.readField(in,1,16384),pubBytes=WireGuard.readField(in,1,16384);
        try {
            if(in.available()!=0) throw new IOException("Trailing identity data");
            var priv=PrivateKeyFactory.createKey(privBytes);
            var pub=PublicKeyFactory.createKey(pubBytes);
            if(!(priv instanceof DilithiumPrivateKeyParameters) || !(pub instanceof DilithiumPublicKeyParameters)
               || ((DilithiumPrivateKeyParameters)priv).getParameters()!=DilithiumParameters.dilithium5
               || ((DilithiumPublicKeyParameters)pub).getParameters()!=DilithiumParameters.dilithium5)
                throw new GeneralSecurityException("Identity algorithm");
            byte[] challenge="VORTEX-CE-IDENTITY-CHECK".getBytes(StandardCharsets.UTF_8);
            DilithiumSigner signer=new DilithiumSigner();signer.init(true,priv);
            byte[] sig=signer.generateSignature(challenge);
            signer.init(false,pub);
            if(!signer.verifySignature(challenge,sig)) throw new GeneralSecurityException("Identity pair mismatch");
            return new AsymmetricCipherKeyPair(pub,priv);
        } finally {Arrays.fill(privBytes,(byte)0);}
    }
    private static AsymmetricCipherKeyPair groupKem(byte[] root) throws GeneralSecurityException {
        if(root.length != 32) throw new GeneralSecurityException("Key size");
        byte[] d = WireGuard.derive(root, "VORTEX-CE-GROUP-KEM-D".getBytes(StandardCharsets.UTF_8));
        byte[] z = WireGuard.derive(root, "VORTEX-CE-GROUP-KEM-Z".getBytes(StandardCharsets.UTF_8));
        try {
            MLKEMKeyPairGenerator gen = new MLKEMKeyPairGenerator();
            gen.init(new MLKEMKeyGenerationParameters(new SecureRandom(), MLKEMParameters.ml_kem_1024));
            return gen.internalGenerateKeyPair(d,z);
        } finally { Arrays.fill(d,(byte)0); Arrays.fill(z,(byte)0); }
    }
    private static byte[] crypt(int mode, byte[] root, byte[] shared, byte[] nonce, byte[] aad, byte[] data) throws Exception {
        byte[] k = WireGuard.derive(root, WireGuard.fields(AES_DOMAIN, shared, aad));
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode,new SecretKeySpec(k,"AES"),new GCMParameterSpec(128,nonce));
            cipher.updateAAD(aad);
            return cipher.doFinal(data);
        } finally { Arrays.fill(k,(byte)0); }
    }
    public static byte[] seal(byte[] plaintext, byte[] root, DilithiumPublicKeyParameters pub,
                             DilithiumPrivateKeyParameters priv, long ts, SecureRandom rng) throws Exception {
        if(plaintext.length<1 || plaintext.length>65500)throw new IOException("Plaintext size");
        byte[] pk=pub.getEncoded(), nonce=new byte[12], timestamp=ByteBuffer.allocate(8).putLong(ts).array();
        rng.nextBytes(nonce);
        AsymmetricCipherKeyPair pair=groupKem(root);
        SecretWithEncapsulation kem=new MLKEMGenerator(rng).generateEncapsulated(pair.getPublic());
        byte[] shared=kem.getSecret(), encapsulation=kem.getEncapsulation();
        byte[] aad=WireGuard.fields(DOMAIN,timestamp,pk,nonce,encapsulation);
        byte[] ct;
        try { ct=crypt(Cipher.ENCRYPT_MODE,root,shared,nonce,aad,plaintext); }
        finally { Arrays.fill(shared,(byte)0); kem.destroy(); }
        byte[] signed=WireGuard.fields(DOMAIN,timestamp,pk,nonce,encapsulation,ct);
        DilithiumSigner signer=new DilithiumSigner(); signer.init(true,priv);
        byte[] sig=signer.generateSignature(signed);
        return WireGuard.fields(DOMAIN,timestamp,pk,nonce,encapsulation,ct,sig);
    }
    public static final class Verified {
        private final byte[] pk,nonce,kem,ct,aad,signed;
        public final String nodeId;
        private Verified(byte[] pk,byte[] nonce,byte[] kem,byte[] ct,byte[] aad,byte[] signed) throws GeneralSecurityException {
            this.pk=pk;this.nonce=nonce;this.kem=kem;this.ct=ct;this.aad=aad;this.signed=signed;nodeId=WireGuard.nodeId(pk);
        }
        public byte[] publicKey(){return pk.clone();}
        public byte[] signedBytes(){return signed.clone();}
        public byte[] open(byte[] root) throws Exception {
            byte[] shared=new MLKEMExtractor((MLKEMPrivateKeyParameters)groupKem(root).getPrivate()).extractSecret(kem);
            try { return crypt(Cipher.DECRYPT_MODE,root,shared,nonce,aad,ct); }
            finally { Arrays.fill(shared,(byte)0); }
        }
    }
    public static Verified verify(byte[] bytes,long now) throws Exception {
        if(bytes.length>WireGuard.MAX_FRAME)throw new IOException("Frame too large");
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes));
        byte[] domain=WireGuard.readField(in,12,12);
        if(!Arrays.equals(domain,DOMAIN))throw new IOException("Protocol version");
        byte[] ts=WireGuard.readField(in,8,8);
        if(!WireGuard.fresh(ByteBuffer.wrap(ts).getLong(),now))throw new IOException("Expired frame");
        byte[] pk=WireGuard.readField(in,2592,2592), nonce=WireGuard.readField(in,12,12);
        byte[] kem=WireGuard.readField(in,1568,1568), ct=WireGuard.readField(in,17,65536),sig=WireGuard.readField(in,1,8192);
        if(in.available()!=0)throw new IOException("Trailing data");
        byte[] aad=WireGuard.fields(domain,ts,pk,nonce,kem), signed=WireGuard.fields(domain,ts,pk,nonce,kem,ct);
        DilithiumSigner verifier=new DilithiumSigner();
        verifier.init(false,new DilithiumPublicKeyParameters(DilithiumParameters.dilithium5,pk));
        if(!verifier.verifySignature(signed,sig))throw new GeneralSecurityException("Invalid signature");
        return new Verified(pk,nonce,kem,ct,aad,signed);
    }
}
