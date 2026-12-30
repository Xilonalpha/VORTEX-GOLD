package com.chemscanner.omniscient.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;

/** Group-secret authenticated receipt over the exact encrypted batch. Not individual non-repudiation. */
public final class NearbyReceipt {
    public static final int SIZE=16;
    private NearbyReceipt(){}
    public static byte[] digest(byte[] b) throws Exception {return MessageDigest.getInstance("SHA-256").digest(b);}
    public static byte[] tag(String secret,byte[] batch) throws Exception {
        byte[] key=WireGuard.derive(digest(secret.getBytes(StandardCharsets.UTF_8)),
                "VORTEX-R05-RECEIPT-KEY".getBytes(StandardCharsets.US_ASCII));
        return Arrays.copyOf(WireGuard.derive(key,digest(batch)),SIZE);
    }
    public static boolean matches(String secret,byte[] batch,byte[] receipt) throws Exception {
        return receipt!=null && receipt.length==SIZE && MessageDigest.isEqual(tag(secret,batch),receipt);
    }
    public static String id(byte[] batch) throws Exception{
        StringBuilder s=new StringBuilder();for(byte b:digest(batch))s.append(String.format(java.util.Locale.ROOT,"%02x",b&255));return s.toString();
    }
}
