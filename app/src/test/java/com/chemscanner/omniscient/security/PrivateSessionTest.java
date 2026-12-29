package com.chemscanner.omniscient.security;

import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.concurrent.*;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class PrivateSessionTest {
    private static final SecureRandom RNG=new SecureRandom();
    private static final AsymmetricCipherKeyPair A=PqEnvelope.newIdentity(RNG), B=PqEnvelope.newIdentity(RNG), C=PqEnvelope.newIdentity(RNG);
    private static DilithiumPublicKeyParameters pub(AsymmetricCipherKeyPair pair) { return (DilithiumPublicKeyParameters)pair.getPublic(); }
    private static String pin(AsymmetricCipherKeyPair pair) throws Exception { return ContactTrust.fingerprint(pub(pair).getEncoded()); }
    private static PrivateSession handshake(boolean client,AsymmetricCipherKeyPair pair,String peer,DataInputStream in,DataOutputStream out) throws Exception {
        return PrivateSession.handshake(client,in,out,pub(pair),(DilithiumPrivateKeyParameters)pair.getPrivate(),peer,RNG);
    }
    private static final class Pair implements AutoCloseable {
        final PrivateSession a,b;
        Pair(PrivateSession a,PrivateSession b){this.a=a;this.b=b;}
        public void close(){a.close();b.close();}
    }
    // Real TCP loopback, both independent roles run concurrently. No group root exists.
    private static Pair connect(String expectedA,String expectedB,int corruptClient,int corruptServer,boolean success) throws Exception {
        ExecutorService workers=Executors.newFixedThreadPool(2);
        try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
            Socket client=new Socket(InetAddress.getLoopbackAddress(),listener.getLocalPort());
            Socket server=listener.accept()) {
            client.setSoTimeout(2500);server.setSoTimeout(2500);
            Future<PrivateSession> ca=workers.submit(()->{
                try { return handshake(true,A,expectedA,new DataInputStream(client.getInputStream()),
                    new DataOutputStream(new Tamper(client.getOutputStream(),corruptClient))); }
                catch(Exception e){client.close();throw e;}
            });
            Future<PrivateSession> cb=workers.submit(()->{
                try { return handshake(false,B,expectedB,new DataInputStream(server.getInputStream()),
                    new DataOutputStream(new Tamper(server.getOutputStream(),corruptServer))); }
                catch(Exception e){server.close();throw e;}
            });
            PrivateSession a=null,b=null;
            try {a=ca.get(6,TimeUnit.SECONDS);} catch(ExecutionException e){if(success)throw e;}
            try {b=cb.get(6,TimeUnit.SECONDS);} catch(ExecutionException e){if(success)throw e;}
            if(success){assertNotNull(a);assertNotNull(b);return new Pair(a,b);}
            // For a corrupted final server confirmation the server may have locally finished writing before client refusal.
            boolean both=a!=null&&b!=null;
            if(a!=null)a.close();if(b!=null)b.close();
            assertFalse("Both endpoints accepted invalid transcript",both);return null;
        } finally {workers.shutdownNow();}
    }
    private static final class Tamper extends OutputStream {
        final OutputStream target;final int at;int count;
        final ByteArrayOutputStream pending=new ByteArrayOutputStream();
        Tamper(OutputStream target,int at){this.target=target;this.at=at;}
        public void write(int b){pending.write(b);}
        public void write(byte[] b,int off,int len){pending.write(b,off,len);}
        public void flush()throws IOException {
            byte[] raw=pending.toByteArray();pending.reset();
            if(++count==at&&raw.length>4)raw[raw.length-1]^=1;
            target.write(raw);target.flush();
        }
    }
    private static void rejected(Throwing action)throws Exception {
        try{action.run();fail("Expected rejection");}catch(IOException|java.security.GeneralSecurityException|IllegalArgumentException expected){}
    }
    private interface Throwing {void run()throws Exception;}
    @Test public void actualHandshakeDuplexRatchetAndAtomicAuth()throws Exception {
        try(Pair pair=connect(pin(B),pin(A),0,0,true)) {
            assertArrayEquals(pair.a.sessionId(),pair.b.sessionId());
            byte[] text="Salut — VORTEX 独立".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            byte[] first=pair.a.seal(text), reverse=pair.b.seal(text);
            rejected(()->pair.a.open(first)); // reflection/wrong direction
            byte[] modified=first.clone();modified[modified.length-1]^=1;
            rejected(()->pair.b.open(modified)); // not advancing RX after bad tag
            assertArrayEquals(text,pair.b.open(first));
            assertArrayEquals(text,pair.a.open(reverse));
            rejected(()->pair.b.open(first));
            byte[] next=pair.a.seal(text);
            assertFalse(java.util.Arrays.equals(first,next));
            assertArrayEquals(text,pair.b.open(next));
            for(int i=0;i<128;i++) {
                byte[] raw=new byte[1+i*31];RNG.nextBytes(raw);
                assertArrayEquals(raw,pair.b.open(pair.a.seal(raw)));
                assertArrayEquals(raw,pair.a.open(pair.b.seal(raw)));
            }
            byte[] max=new byte[PrivateSession.MAX_TEXT];RNG.nextBytes(max);
            assertArrayEquals(max,pair.b.open(pair.a.seal(max)));
            rejected(()->pair.a.seal(new byte[0]));
            rejected(()->pair.a.seal(new byte[PrivateSession.MAX_TEXT+1]));
            byte[] later=pair.a.seal(text);
            try(Pair fresh=connect(pin(B),pin(A),0,0,true)){
                assertFalse(java.util.Arrays.equals(pair.a.sessionId(),fresh.a.sessionId()));
                rejected(()->fresh.b.open(later)); // old session replay
                assertArrayEquals(text,fresh.b.open(fresh.a.seal(text)));
            }
        }
    }
    @Test public void wrongPinsAndAllSixHandshakeRecordsTampered()throws Exception {
        connect(pin(C),pin(A),0,0,false);
        connect(pin(B),pin(C),0,0,false);
        for(int i=1;i<=3;i++)connect(pin(B),pin(A),i,0,false);
        for(int i=1;i<=3;i++)connect(pin(B),pin(A),0,i,false);
    }
    @Test public void boundedRecordsCountersAndClose()throws Exception {
        try(Pair pair=connect(pin(B),pin(A),0,0,true)){
            for(int i=0;i<PrivateSession.MAX_MESSAGES;i++)assertArrayEquals(new byte[]{1},pair.b.open(pair.a.seal(new byte[]{1})));
            rejected(()->pair.a.seal(new byte[]{1}));
            pair.b.close();rejected(()->pair.b.seal(new byte[]{1}));
        }
        rejected(()->PrivateSession.readRecord(new DataInputStream(new ByteArrayInputStream(new byte[]{0,0,64,1}))));
        rejected(()->PrivateSession.writeRecord(new DataOutputStream(new ByteArrayOutputStream()),new byte[16385]));
    }
    @Test public void actualWireMessagesOnSameTcpConnection() throws Exception {
        ExecutorService workers=Executors.newSingleThreadExecutor();
        byte[] sent="Private message without a PSK".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] reply="Răspuns privat".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try(ServerSocket listener=new ServerSocket(0,1,InetAddress.getLoopbackAddress());
            Socket client=new Socket(InetAddress.getLoopbackAddress(),listener.getLocalPort());
            Socket server=listener.accept()){
            client.setSoTimeout(5000);server.setSoTimeout(5000);
            Future<byte[]> remote=workers.submit(()->{
                DataInputStream in=new DataInputStream(server.getInputStream());
                DataOutputStream out=new DataOutputStream(server.getOutputStream());
                try(PrivateSession session=handshake(false,B,pin(A),in,out)){
                    byte[] received=session.open(PrivateSession.readRecord(in));
                    PrivateSession.writeRecord(out,session.seal(reply));
                    return received;
                }
            });
            DataInputStream in=new DataInputStream(client.getInputStream());
            DataOutputStream out=new DataOutputStream(client.getOutputStream());
            try(PrivateSession session=handshake(true,A,pin(B),in,out)){
                PrivateSession.writeRecord(out,session.seal(sent));
                assertArrayEquals(reply,session.open(PrivateSession.readRecord(in)));
                assertArrayEquals(sent,remote.get(8,TimeUnit.SECONDS));
            }
        }finally{workers.shutdownNow();}
    }

    @Test public void privateAddressOnly()throws Exception {
        for(String ip:new String[]{"10.0.0.1","172.16.0.1","172.31.0.1","192.168.0.1","169.254.1.2"})
            assertEquals(ip,PrivateLanAddress.parse(ip).getHostAddress());
        for(String ip:new String[]{"127.0.0.1","8.8.8.8","172.32.0.1","192.168.1.256","01.2.3.4","localhost","::1","192.168.1.1:99","192.168.1.1 "})
            rejected(()->PrivateLanAddress.parse(ip));
    }
}
