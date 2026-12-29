package com.chemscanner.omniscient.security;

import java.net.*;

/** Explicit literal IPv4 only: RFC1918 or link-local, no DNS, public IP or loopback. */
public final class PrivateLanAddress {
    private PrivateLanAddress() {}
    public static boolean allowed(InetAddress addr) {
        return addr instanceof Inet4Address && (addr.isSiteLocalAddress() || addr.isLinkLocalAddress());
    }
    public static InetAddress parse(String text) throws UnknownHostException {
        if(text==null||text.length()>15) throw new UnknownHostException("Private IPv4 required");
        String[] parts=text.split("\\.",-1);
        if(parts.length!=4) throw new UnknownHostException("Private IPv4 required");
        byte[] raw=new byte[4];
        for(int i=0;i<4;i++) {
            if(!parts[i].matches("0|[1-9][0-9]{0,2}"))throw new UnknownHostException("Private IPv4 required");
            int n=Integer.parseInt(parts[i]);if(n>255)throw new UnknownHostException("Private IPv4 required");
            raw[i]=(byte)n;
        }
        InetAddress addr=InetAddress.getByAddress(raw);
        if(!allowed(addr))throw new UnknownHostException("Private IPv4 required");
        return addr;
    }
}
