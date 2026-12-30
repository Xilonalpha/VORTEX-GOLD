package com.chemscanner.omniscient.security;

import org.junit.Test;
import java.io.*;
import java.util.*;
import static org.junit.Assert.*;

public class NearbyFramesTest {
    @Test public void actualEnvelopeSizedBatchAcrossMtuLimits() throws Exception {
        byte[] identity=new byte[19300],message=new byte[19500];
        new Random(114).nextBytes(identity);new Random(115).nextBytes(message);
        byte[] batch=NearbyFrames.encode(identity,message);
        for(int mtu:new int[]{23,64,185,247,517}){
            NearbyFrames.Receiver receiver=new NearbyFrames.Receiver();
            byte[] done=null;
            for(int offset=0;offset<batch.length;){
                byte[] f=NearbyFrames.fragment(batch,offset,Math.min(mtu-3,512));
                offset+=f.length-5;done=receiver.accept(f);
                if(offset<batch.length)assertNull(done);
            }
            assertArrayEquals(batch,done);
            byte[][] decoded=NearbyFrames.decode(done);
            assertArrayEquals(identity,decoded[0]);assertArrayEquals(message,decoded[1]);
        }
    }
    @Test public void actualPqComponentsSurviveBatchAndTcpLoopback() throws Exception {
        java.security.SecureRandom rng=new java.security.SecureRandom();
        var kem = new org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyPairGenerator();
        kem.init(new org.bouncycastle.pqc.crypto.mlkem.MLKEMKeyGenerationParameters(rng,
            org.bouncycastle.pqc.crypto.mlkem.MLKEMParameters.ml_kem_1024));
        var kp=kem.generateKeyPair();
        var enc=new org.bouncycastle.pqc.crypto.mlkem.MLKEMGenerator(rng).generateEncapsulated(
            (org.bouncycastle.pqc.crypto.mlkem.MLKEMPublicKeyParameters)kp.getPublic());
        byte[] iv=new byte[12];rng.nextBytes(iv);
        byte[] plaintext=OriginalOmegaCodec.pad("salut".getBytes(java.nio.charset.StandardCharsets.UTF_8),8192,rng);
        javax.crypto.Cipher cipher=javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE,new javax.crypto.spec.SecretKeySpec(enc.getSecret(),"AES"),
            new javax.crypto.spec.GCMParameterSpec(128,iv));
        byte[] ciphertext=cipher.doFinal(plaintext);
        var gen=new org.bouncycastle.pqc.crypto.crystals.dilithium.DilithiumKeyPairGenerator();
        gen.init(new org.bouncycastle.pqc.crypto.crystals.dilithium.DilithiumKeyGenerationParameters(rng,
            org.bouncycastle.pqc.crypto.crystals.dilithium.DilithiumParameters.dilithium5));
        var pair=gen.generateKeyPair();
        var signer=new org.bouncycastle.pqc.crypto.crystals.dilithium.DilithiumSigner();
        signer.init(true,pair.getPrivate());
        byte[] signature=signer.generateSignature(ciphertext);
        byte[] body=WireGuard.fields(iv,enc.getEncapsulation(),ciphertext,signature);
        byte[] batch=NearbyFrames.encode(((org.bouncycastle.pqc.crypto.crystals.dilithium.DilithiumPublicKeyParameters)pair.getPublic()).getEncoded(),body);
        // Exact real PQ/AES/signature batch through actual generated QR images first.
        PhysicalFrames.Receiver optical=new PhysicalFrames.Receiver();
        byte[] opticalBatch=null;
        for(byte[] physical:PhysicalFrames.split(batch)){
            String encoded="VG6D:"+Base64.getEncoder().encodeToString(physical);
            int[] pixels=OpticalQrCodec.render(encoded);
            String read=OpticalQrCodec.decode(new com.google.zxing.RGBLuminanceSource(OpticalQrCodec.SIZE,OpticalQrCodec.SIZE,pixels));
            opticalBatch=optical.accept(Base64.getDecoder().decode(read.substring(5)),200);
        }
        assertArrayEquals(batch,opticalBatch);
        byte[] received=null;
        NearbyFrames.Receiver receiver=new NearbyFrames.Receiver();
        for(int offset=0;offset<batch.length;){
            byte[] f=NearbyFrames.fragment(batch,offset,182);offset+=f.length-5;received=receiver.accept(f);
        }
        try(java.net.ServerSocket server=new java.net.ServerSocket(0,1,java.net.InetAddress.getLoopbackAddress());
            java.net.Socket tx=new java.net.Socket(java.net.InetAddress.getLoopbackAddress(),server.getLocalPort());
            java.net.Socket rx=server.accept()){
            DataOutputStream out=new DataOutputStream(tx.getOutputStream());
            out.writeInt(received.length);out.write(received);out.flush();
            received=WireGuard.readField(new DataInputStream(rx.getInputStream()),1,NearbyFrames.MAX_BATCH);
        }
        byte[][] frames=NearbyFrames.decode(received);
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(frames[1]));
        byte[] nonce=WireGuard.readField(in,12,12);
        byte[] ct=WireGuard.readField(in,1568,1568);
        byte[] encrypted=WireGuard.readField(in,1,WireGuard.MAX_FRAME);
        byte[] sig=WireGuard.readField(in,4627,4627);
        signer.init(false,new org.bouncycastle.pqc.crypto.crystals.dilithium.DilithiumPublicKeyParameters(
            org.bouncycastle.pqc.crypto.crystals.dilithium.DilithiumParameters.dilithium5,frames[0]));
        assertTrue(signer.verifySignature(encrypted,sig));
        byte[] shared=new org.bouncycastle.pqc.crypto.mlkem.MLKEMExtractor(
            (org.bouncycastle.pqc.crypto.mlkem.MLKEMPrivateKeyParameters)kp.getPrivate()).extractSecret(ct);
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE,new javax.crypto.spec.SecretKeySpec(shared,"AES"),new javax.crypto.spec.GCMParameterSpec(128,nonce));
        assertEquals("salut",new String(OriginalOmegaCodec.unpad(cipher.doFinal(encrypted)),java.nio.charset.StandardCharsets.UTF_8));
    }
    @Test public void maxBatchRoundTrip() throws Exception {
        byte[] data=new byte[WireGuard.MAX_FRAME];new Random(1).nextBytes(data);
        byte[] batch=NearbyFrames.encode(data,data);assertEquals(NearbyFrames.MAX_BATCH,batch.length);
        assertArrayEquals(data,NearbyFrames.decode(batch)[1]);
        NearbyFrames.Receiver receiver=new NearbyFrames.Receiver();
        byte[] done=null;
        for(int offset=0;offset<batch.length;){
            byte[] f=NearbyFrames.fragment(batch,offset,512);offset+=f.length-5;done=receiver.accept(f);
        }
        assertArrayEquals(batch,done);
    }
    @Test public void rejectsWrongLengthMagicTrailingAndTruncated() throws Exception {
        byte[] b=NearbyFrames.encode(new byte[]{1},new byte[]{2});
        byte[] wrong=b.clone();wrong[0]=0;
        for(byte[] malformed:new byte[][]{wrong,Arrays.copyOf(b,b.length-1),Arrays.copyOf(b,b.length+1),new byte[NearbyFrames.MAX_BATCH+1]}){
            try{NearbyFrames.decode(malformed);fail("accepted malformed");}catch(IOException expected){}
        }
        try{NearbyFrames.encode(new byte[0],new byte[]{1});fail();}catch(IOException expected){}
    }
    @Test public void rejectsMissingReorderedDuplicateAndOversizedFragments() throws Exception{
        byte[] batch=NearbyFrames.encode(new byte[100],new byte[100]);
        byte[] first=NearbyFrames.fragment(batch,0,20);
        byte[] second=NearbyFrames.fragment(batch,15,20);
        byte[] third=NearbyFrames.fragment(batch,30,20);
        NearbyFrames.Receiver r=new NearbyFrames.Receiver();
        try{r.accept(second);fail();}catch(IOException expected){}
        r.accept(first);
        try{r.accept(third);fail();}catch(IOException expected){}
        r.accept(first);r.accept(second);
        try{r.accept(second);fail();}catch(IOException expected){}
        byte[] bad=first.clone();bad[1]=0x7f;
        try{r.accept(bad);fail();}catch(IOException expected){}
        r.accept(first);r.reset();
        try{r.accept(second);fail();}catch(IOException expected){}
    }
    @Test public void independentPeersAndReset() throws Exception {
        byte[] a=NearbyFrames.encode(new byte[20],new byte[]{1}),b=NearbyFrames.encode(new byte[21],new byte[]{2});
        NearbyFrames.Receiver r1=new NearbyFrames.Receiver(),r2=new NearbyFrames.Receiver();
        assertNull(r1.accept(NearbyFrames.fragment(a,0,20)));
        assertNull(r2.accept(NearbyFrames.fragment(b,0,20)));
        assertArrayEquals(a,r1.accept(NearbyFrames.fragment(a,15,512)));
        assertArrayEquals(b,r2.accept(NearbyFrames.fragment(b,15,512)));
    }
}
