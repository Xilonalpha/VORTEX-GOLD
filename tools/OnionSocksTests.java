import com.chemscanner.omniscient.transport.OnionSocksTransport;
import com.chemscanner.omniscient.security.WireGuard;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.*;

public class OnionSocksTests {
    static int checks;
    static String HOST="a".repeat(56)+".onion"; // syntactic fixture, NOT a valid live Tor onion
    static String PAYLOAD="{\"type\":\"vortex-ce-v2\",\"payload\":\"fixture\"}";
    static void check(boolean b) { if (!b) throw new AssertionError("SOCKS check "+(checks+1)); checks++; }
    static void reject(Runnable r) { try {r.run(); throw new AssertionError("accepted invalid hostname");} catch(IllegalArgumentException ex) {checks++;} }
    static void exercise(int response, boolean readFrame) throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try(ServerSocket server = new ServerSocket(0,1,InetAddress.getByAddress(new byte[]{127,0,0,1}))) {
            server.setSoTimeout(3000);
            Future<Boolean> f=worker.submit(()->{
                try(Socket peer=server.accept()) {
                    peer.setSoTimeout(3000);
                    DataInputStream in=new DataInputStream(peer.getInputStream());
                    DataOutputStream out=new DataOutputStream(peer.getOutputStream());
                    byte[] greeting=new byte[3]; in.readFully(greeting);
                    if(!Arrays.equals(greeting,new byte[]{5,1,0})) return false;
                    if(response==1) { out.write(new byte[]{5,2}); out.flush(); return in.read()==-1; }
                    out.write(new byte[]{5,0}); out.flush();
                    byte[] header=new byte[4]; in.readFully(header);
                    if(!Arrays.equals(header,new byte[]{5,1,0,3}))return false;
                    int n=in.readUnsignedByte(); byte[] host=new byte[n]; in.readFully(host);
                    if(!HOST.equals(new String(host,StandardCharsets.US_ASCII))||in.readUnsignedShort()!=9992)return false;
                    if(response==2){out.write(new byte[]{5,4,0,1,0,0,0,0,0,0});out.flush();return in.read()==-1;}
                    if(response==3){out.write(new byte[]{5,0,0,9});out.flush();return in.read()==-1;}
                    if(response==4){out.write(new byte[]{5,0,0,3,3,'a','b','c',0,0});}
                    else if(response==5){out.write(new byte[]{5,0,0,4});out.write(new byte[16]);out.writeShort(0);}
                    else out.write(new byte[]{5,0,0,1,0,0,0,0,0,0});
                    out.flush();
                    if(!readFrame)return in.read()==-1;
                    if(!in.readUTF().equals("MESH_MSG")) return false;
                    byte[] body=WireGuard.readField(in,1,WireGuard.MAX_FRAME);
                    return PAYLOAD.equals(new String(body,StandardCharsets.UTF_8));
                }
            });
            boolean ok=false;
            try(Socket client=new Socket()) {
                OnionSocksTransport.connect(client,server.getLocalPort(),HOST,2000);
                if(readFrame)OnionSocksTransport.writeMeshFrame(client,PAYLOAD);
                ok=true;
            } catch(IOException expected) { }
            check(ok==(response==0||response==4||response==5));
            check(f.get(4,TimeUnit.SECONDS));
        } finally {worker.shutdownNow();}
    }
    public static void main(String[] args)throws Exception{
        check(OnionSocksTransport.normalizeOnion(HOST.toUpperCase()).equals(HOST));
        reject(()->OnionSocksTransport.normalizeOnion("example.org"));
        reject(()->OnionSocksTransport.normalizeOnion("x.onion"));
        reject(()->OnionSocksTransport.normalizeOnion("http://"+HOST));
        reject(()->OnionSocksTransport.normalizeOnion(HOST+":1234"));
        reject(()->OnionSocksTransport.normalizeOnion("0".repeat(56)+".onion"));
        for(int i=0;i<6;i++)exercise(i,i==0||i==4||i==5);
        exercise(0,false);
        System.out.println("Onion SOCKS5 loopback checks passed: "+checks);
    }
}
