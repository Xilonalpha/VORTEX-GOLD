package com.chemscanner.omniscient.transport;
import com.chemscanner.omniscient.security.PqEnvelope;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.junit.Test;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.*;
import static org.junit.Assert.*;

public class WifiDirectPqIntegrationTest {
    private static String seal(byte[] message,byte[] key,long now,SecureRandom rng)throws Exception {
        var identity=PqEnvelope.newIdentity(rng);
        byte[] raw=PqEnvelope.seal(message,key,(DilithiumPublicKeyParameters)identity.getPublic(),
                (DilithiumPrivateKeyParameters)identity.getPrivate(),now,rng);
        return "{\"type\":\"vortex-ce-v2\",\"payload\":\""+Base64.getEncoder().encodeToString(raw)+"\"}";
    }
    private static byte[] open(String envelope,byte[] key,long now)throws Exception {
        byte[] raw=Base64.getDecoder().decode(envelope.substring(envelope.indexOf("\"payload\":\"")+11,envelope.length()-2));
        return PqEnvelope.verify(raw,now).open(key);
    }
    @Test public void actualPqDuplexAndAuthenticatedReceipts()throws Exception {
        SecureRandom rng=new SecureRandom(); byte[] key=new byte[32];rng.nextBytes(key);
        long now=System.currentTimeMillis();
        byte[] fromClient="G_MSG|GLOBAL|Salut România 🌍".getBytes(StandardCharsets.UTF_8);
        byte[] fromOwner="G_MSG|GLOBAL|Ciao XilonDev".getBytes(StandardCharsets.UTF_8);
        String clientEnvelope=seal(fromClient,key,now,rng),ownerEnvelope=seal(fromOwner,key,now,rng);
        ExecutorService worker=Executors.newSingleThreadExecutor();
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            Future<?> owner=worker.submit(()->{
                try(Socket socket=server.accept()){
                    socket.setSoTimeout(5000);
                    var in=new DataInputStream(socket.getInputStream());var out=new DataOutputStream(socket.getOutputStream());
                    WifiDirectWire.handshake(in,out,key,true,new SecureRandom());
                    var frame=WifiDirectWire.read(in);assertEquals(WifiDirectWire.ENVELOPE,frame.kind);
                    String received=new String(frame.body,StandardCharsets.UTF_8);
                    assertArrayEquals(fromClient,open(received,key,now));
                    WifiDirectWire.write(out,WifiDirectWire.RECEIPT,WifiDirectWire.receipt(key,received));
                    WifiDirectWire.write(out,WifiDirectWire.ENVELOPE,ownerEnvelope.getBytes(StandardCharsets.UTF_8));
                    var receipt=WifiDirectWire.read(in);assertEquals(WifiDirectWire.RECEIPT,receipt.kind);
                    assertTrue(WifiDirectWire.matches(WifiDirectWire.receipt(key,ownerEnvelope),receipt.body));
                    return null;
                }
            });
            try(Socket socket=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort())){
                socket.setSoTimeout(5000);
                var in=new DataInputStream(socket.getInputStream()); var out=new DataOutputStream(socket.getOutputStream());
                WifiDirectWire.handshake(in,out,key,false,new SecureRandom());
                WifiDirectWire.write(out,WifiDirectWire.ENVELOPE,clientEnvelope.getBytes(StandardCharsets.UTF_8));
                var receipt=WifiDirectWire.read(in);assertEquals(WifiDirectWire.RECEIPT,receipt.kind);
                assertTrue(WifiDirectWire.matches(WifiDirectWire.receipt(key,clientEnvelope),receipt.body));
                var frame=WifiDirectWire.read(in);assertEquals(WifiDirectWire.ENVELOPE,frame.kind);
                String received=new String(frame.body,StandardCharsets.UTF_8);
                assertArrayEquals(fromOwner,open(received,key,now));
                WifiDirectWire.write(out,WifiDirectWire.RECEIPT,WifiDirectWire.receipt(key,received));
            }
            owner.get(7,TimeUnit.SECONDS);
        }finally{worker.shutdownNow();}
    }
}
