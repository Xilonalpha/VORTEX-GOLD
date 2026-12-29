import com.chemscanner.omniscient.security.WireGuard;
import java.io.*;
import java.net.*;
import java.util.Arrays;
import java.util.concurrent.*;
public class TransportTests {
 public static void main(String[] args) throws Exception {
  ExecutorService pool=Executors.newSingleThreadExecutor();
  try (ServerSocket server=new ServerSocket(0,8,InetAddress.getLoopbackAddress())) {
   server.setSoTimeout(3000);
   Future<byte[]> f=pool.submit(()->{try(Socket peer=server.accept()){peer.setSoTimeout(3000);DataInputStream in=new DataInputStream(peer.getInputStream());if(!in.readUTF().equals("MESH_MSG"))throw new IOException();return WireGuard.readField(in,1,WireGuard.MAX_FRAME);}});
   byte[] sent={0,42,99};
   try(Socket client=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort())){DataOutputStream out=new DataOutputStream(client.getOutputStream());out.writeUTF("MESH_MSG");out.write(WireGuard.fields(sent));out.flush();}
   if(!Arrays.equals(sent,f.get(4,TimeUnit.SECONDS)))throw new AssertionError();
   System.out.println("PASS TCP loopback type and length framing");
  } finally {pool.shutdownNow();}
  try(DatagramSocket receiver=new DatagramSocket(0,InetAddress.getLoopbackAddress());DatagramSocket sender=new DatagramSocket()){
   receiver.setSoTimeout(3000);byte[] b="V_HELLO:1234ABCD".getBytes(java.nio.charset.StandardCharsets.UTF_8);
   sender.send(new DatagramPacket(b,b.length,InetAddress.getLoopbackAddress(),receiver.getLocalPort()));
   DatagramPacket packet=new DatagramPacket(new byte[64],64);receiver.receive(packet);
   if(!Arrays.equals(b,Arrays.copyOf(packet.getData(),packet.getLength())))throw new AssertionError();
   System.out.println("PASS UDP loopback beacon transport");
  }
  System.out.println("TOTAL 2 PASS");
 }
}
