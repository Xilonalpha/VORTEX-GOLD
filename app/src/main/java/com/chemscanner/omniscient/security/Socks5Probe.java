package com.chemscanner.omniscient.security;
import java.io.*;
import java.net.*;
/** RFC 1928 no-auth greeting only. Positive result is SOCKS5 capability, NOT proof of Tor. */
public final class Socks5Probe {
    private Socks5Probe(){}
    public static boolean probe(int port,int timeout){
        if(port<1||port>65535||timeout<1||timeout>5000)return false;
        try(Socket s=new Socket()){
            s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(),port),timeout);
            s.setSoTimeout(timeout);
            s.getOutputStream().write(new byte[]{5,1,0});s.getOutputStream().flush();
            DataInputStream in=new DataInputStream(s.getInputStream());
            return in.readUnsignedByte()==5&&in.readUnsignedByte()==0;
        }catch(IOException e){return false;}
    }
}
