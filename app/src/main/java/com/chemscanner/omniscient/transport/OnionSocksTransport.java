package com.chemscanner.omniscient.transport;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import com.chemscanner.omniscient.security.WireGuard;

/** SOCKS5 CONNECT with remote onion resolution. No direct or DNS fallback. */
public final class OnionSocksTransport {
    public static final int PEER_PORT = 9992;
    private OnionSocksTransport() {}
    public static String normalizeOnion(String input) {
        if (input == null) throw new IllegalArgumentException("Invalid onion host");
        String host = input.trim().toLowerCase(Locale.ROOT);
        if (!host.matches("[a-z2-7]{56}\\.onion")) throw new IllegalArgumentException("Expected v3 onion host");
        // Tor validates the address's cryptographic checksum/version.
        return host;
    }
    public static void connect(Socket socket, int proxyPort, String input, int timeoutMs) throws IOException {
        String host = normalizeOnion(input);
        if (proxyPort < 1 || proxyPort > 65535 || timeoutMs < 1 || timeoutMs > 30000) throw new IllegalArgumentException("Invalid proxy settings");
        socket.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}), proxyPort), timeoutMs);
        socket.setSoTimeout(timeoutMs);
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        DataInputStream in = new DataInputStream(socket.getInputStream());
        out.write(new byte[]{5,1,0}); out.flush();
        if (in.readUnsignedByte() != 5 || in.readUnsignedByte() != 0) throw new IOException("SOCKS5 no-auth unavailable");
        byte[] name = host.getBytes(StandardCharsets.US_ASCII);
        out.write(new byte[]{5,1,0,3}); out.writeByte(name.length); out.write(name); out.writeShort(PEER_PORT); out.flush();
        if (in.readUnsignedByte() != 5) throw new IOException("SOCKS5 response version");
        int status = in.readUnsignedByte();
        if (in.readUnsignedByte() != 0 || status != 0) throw new IOException("SOCKS5 CONNECT refused");
        int addressType = in.readUnsignedByte();
        int n;
        switch(addressType) { case 1: n=4; break; case 4: n=16; break; case 3: n=in.readUnsignedByte(); if(n==0) throw new IOException("Empty bound address"); break; default: throw new IOException("Invalid bound address"); }
        byte[] address = new byte[n]; in.readFully(address); in.readUnsignedShort();
    }
    public static void writeMeshFrame(Socket socket, String payload) throws IOException {
        byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 1 || bytes.length > WireGuard.MAX_FRAME) throw new IOException("Invalid frame size");
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        out.writeUTF("MESH_MSG"); out.writeInt(bytes.length); out.write(bytes); out.flush();
    }
}
