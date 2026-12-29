package com.chemscanner.omniscient.transport;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.concurrent.*;
import java.util.Arrays;

public final class WifiDirectWireTests {
    private static int checks;
    private static void ok(boolean b) { checks++;if(!b)throw new AssertionError("check "+checks); }
    private static void malformed(byte[] bytes) throws Exception {
        try { WifiDirectWire.read(new DataInputStream(new ByteArrayInputStream(bytes)));ok(false); }
        catch(IOException expected) {ok(true);}
    }
    private static byte[] header(int kind,int length,byte[] body)throws Exception {
        ByteArrayOutputStream b=new ByteArrayOutputStream();DataOutputStream d=new DataOutputStream(b);
        d.writeByte(kind);d.writeInt(length);d.write(body);return b.toByteArray();
    }
    public static void main(String[] args)throws Exception {
        byte[] root=new byte[32];new SecureRandom().nextBytes(root);byte[] wrong=root.clone();wrong[0]^=1;
        String text="encrypted envelope test 🌍";byte[] data=text.getBytes(StandardCharsets.UTF_8);
        byte[] ack=WifiDirectWire.receipt(root,text);
        ok(WifiDirectWire.matches(ack,WifiDirectWire.receipt(root,text)));
        ok(!WifiDirectWire.matches(ack,WifiDirectWire.receipt(wrong,text)));
        ok(!WifiDirectWire.matches(ack,WifiDirectWire.receipt(root,text+"!")));
        for(int kind:new int[]{0,3,255})malformed(header(kind,1,new byte[]{1}));
        for(int len:new int[]{-1,0,WifiDirectWire.MAX_ENVELOPE+1})malformed(header(1,len,new byte[0]));
        malformed(header(1,2,new byte[]{1}));malformed(header(2,31,new byte[31]));malformed(header(2,33,new byte[33]));
        ok(WifiDirectWire.sameSubnet(InetAddress.getByName("192.168.49.1"),InetAddress.getByName("192.168.49.42"),24));
        ok(!WifiDirectWire.sameSubnet(InetAddress.getByName("192.168.49.1"),InetAddress.getByName("192.168.50.42"),24));
        ok(!WifiDirectWire.sameSubnet(InetAddress.getByName("192.168.49.1"),InetAddress.getByName("192.168.49.1"),24));
        ok(!WifiDirectWire.sameSubnet(InetAddress.getByName("192.168.49.1"),InetAddress.getByName("127.0.0.1"),24));
        ExecutorService worker=Executors.newSingleThreadExecutor();
        try {
            for(boolean valid:new boolean[]{true,false}) {
                try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress())) {
                    Future<Boolean> owner=worker.submit(()->{
                        try(Socket socket=server.accept()) {
                            socket.setSoTimeout(2000);
                            var in=new DataInputStream(socket.getInputStream());var out=new DataOutputStream(socket.getOutputStream());
                            WifiDirectWire.handshake(in,out,root,true,new SecureRandom());
                            var frame=WifiDirectWire.read(in);if(frame.kind!=1||!Arrays.equals(frame.body,data))return false;
                            WifiDirectWire.write(out,2,WifiDirectWire.receipt(root,text));
                            WifiDirectWire.write(out,1,data);
                            return WifiDirectWire.matches(ack,WifiDirectWire.read(in).body);
                        } catch(Exception e){return false;}
                    });
                    boolean client=false;
                    try(Socket socket=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort())) {
                        socket.setSoTimeout(2000);
                        var in=new DataInputStream(socket.getInputStream());var out=new DataOutputStream(socket.getOutputStream());
                        WifiDirectWire.handshake(in,out,valid?root:wrong,false,new SecureRandom());
                        WifiDirectWire.write(out,1,data);
                        var response=WifiDirectWire.read(in);
                        var reverse=WifiDirectWire.read(in);
                        client=response.kind==2&&WifiDirectWire.matches(ack,response.body)&&reverse.kind==1&&Arrays.equals(reverse.body,data);
                        WifiDirectWire.write(out,2,ack);
                    } catch(Exception expected){client=false;}
                    ok(client==valid);ok(owner.get(5,TimeUnit.SECONDS)==valid);
                }
            }
        }finally{worker.shutdownNow();}
        System.out.println("Wi-Fi Direct wire: "+checks+" checks PASS");
    }
}
