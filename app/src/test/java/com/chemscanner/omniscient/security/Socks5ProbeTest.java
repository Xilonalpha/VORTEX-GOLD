package com.chemscanner.omniscient.security;
import org.junit.Test;
import java.net.*;
import java.io.*;
import static org.junit.Assert.*;
public class Socks5ProbeTest{
    @Test public void actualLocalGreeting()throws Exception{
        try(ServerSocket s=new ServerSocket(0,1,InetAddress.getLoopbackAddress())){
            Thread t=new Thread(()->{
                try(Socket c=s.accept()){
                    byte[] greeting=new byte[3];new DataInputStream(c.getInputStream()).readFully(greeting);
                    if(java.util.Arrays.equals(greeting,new byte[]{5,1,0})){c.getOutputStream().write(new byte[]{5,0});c.getOutputStream().flush();}
                }catch(IOException e){throw new RuntimeException(e);}
            });
            t.start();assertTrue(Socks5Probe.probe(s.getLocalPort(),1000));t.join(2000);assertFalse(t.isAlive());
        }
        assertFalse(Socks5Probe.probe(0,100));
    }
}
