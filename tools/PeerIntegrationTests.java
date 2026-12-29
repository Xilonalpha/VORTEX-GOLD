import com.chemscanner.omniscient.security.*;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import java.net.*;
import java.io.*;
import java.util.*;
import java.security.*;
import java.util.concurrent.*;
import java.nio.charset.StandardCharsets;

public class PeerIntegrationTests {
 static void check(boolean yes,String label){if(!yes)throw new AssertionError(label);System.out.println("PASS "+label);}
 public static void main(String[] args)throws Exception{
  var rng=new SecureRandom();var id=PqEnvelope.newIdentity(rng);
  var pub=(DilithiumPublicKeyParameters)id.getPublic();var priv=(DilithiumPrivateKeyParameters)id.getPrivate();
  byte[] root=WireGuard.secret(WireGuard.randomSecret()), source=new byte[9*1024+57];rng.nextBytes(source);
  var pool=Executors.newSingleThreadExecutor();
  try(var server=new ServerSocket(0,20,InetAddress.getLoopbackAddress())){
   server.setSoTimeout(10000);
   var rx=pool.submit(()->{
    var c=new ChunkAssembler(4,600000);var replay=new WireGuard.ReplayCache(64);
    byte[] complete=null;
    for(int count=0;count<11;count++){
     try(var s=server.accept()){
      s.setSoTimeout(5000);var input=new DataInputStream(s.getInputStream());
      if(!input.readUTF().equals("MESH_MSG"))throw new AssertionError("type");
      byte[] raw=Base64.getDecoder().decode(WireGuard.readField(input,1,WireGuard.MAX_FRAME));
      var verified=PqEnvelope.verify(raw,System.currentTimeMillis());
      String token=Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(verified.signedBytes()));
      if(!replay.accept(token,System.currentTimeMillis()))continue;
      var p=new String(verified.open(root),StandardCharsets.UTF_8).split("\\|",6);
      var next=c.add(verified.nodeId,"GRP_TEST",p[0],p[1],Integer.parseInt(p[2]),Integer.parseInt(p[3]),Base64.getDecoder().decode(p[5]),System.nanoTime()/1000000);
      if(next!=null)complete=next;
     }
    }
    return complete;
   });
   byte[] duplicate=null;
   for(int index=9;index>=0;index--){
    int start=index*1024;
    byte[] data=Arrays.copyOfRange(source,start,Math.min(start+1024,source.length));
    String plain="FILE_12345678-1234-1234-1234-123456789abc|test.bin|"+index+"|10|CHK|"+Base64.getEncoder().encodeToString(data);
    byte[] frame=PqEnvelope.seal(plain.getBytes(StandardCharsets.UTF_8),root,pub,priv,System.currentTimeMillis(),rng);
    if(index==9)duplicate=frame;
    send(server.getLocalPort(),frame);
   }
   send(server.getLocalPort(),duplicate);
   byte[] actual=rx.get(30,TimeUnit.SECONDS);
   check(Arrays.equals(source,actual),"two loopback TCP endpoints: signed encrypted out-of-order file with duplicate replay");
   check(Arrays.equals(MessageDigest.getInstance("SHA-256").digest(source),MessageDigest.getInstance("SHA-256").digest(actual)),"identical transfer SHA-256");
  }finally{pool.shutdownNow();}
 }
 static void send(int port,byte[] frame)throws Exception{
  try(var s=new Socket()){s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(),port),2000);
   var out=new DataOutputStream(s.getOutputStream());byte[] b=Base64.getEncoder().encode(frame);
   out.writeUTF("MESH_MSG");out.writeInt(b.length);out.write(b);out.flush();
  }
 }
}
