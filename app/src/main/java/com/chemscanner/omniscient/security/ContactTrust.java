package com.chemscanner.omniscient.security;

import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import java.util.*;

/** Versioned fingerprint cards and immutable local trust policy. Cards are NOT signatures. */
public final class ContactTrust {
    public static final String PREFIX = "VXID1:";
    public static final int MAX_CONTACTS = 128;
    private static final String HEX = "[0-9a-f]{64}";
    private final boolean strict;
    private final SortedMap<String, String> pins;

    private ContactTrust(boolean strict, Map<String, String> pins) {
        this.strict = strict;
        this.pins = Collections.unmodifiableSortedMap(new TreeMap<>(pins));
    }
    public static ContactTrust empty() { return new ContactTrust(false, Collections.emptyMap()); }
    public static String fingerprint(byte[] pk) throws GeneralSecurityException {
        if (pk == null || pk.length != 2592) throw new IllegalArgumentException("Invalid Dilithium5 public key");
        StringBuilder out = new StringBuilder(64);
        for (byte b : MessageDigest.getInstance("SHA-256").digest(pk))
            out.append(String.format(Locale.ROOT, "%02x", b & 255));
        return out.toString();
    }
    public static String card(byte[] pk) throws GeneralSecurityException { return PREFIX + fingerprint(pk); }
    public static String parseCard(String card) {
        if (card == null || card.length() != PREFIX.length() + 64 || !card.startsWith(PREFIX))
            throw new IllegalArgumentException("Invalid contact card");
        String fp = card.substring(PREFIX.length());
        if (!fp.matches(HEX)) throw new IllegalArgumentException("Invalid fingerprint");
        return fp;
    }
    public static String nodeId(String fp) {
        if (fp == null || !fp.matches(HEX)) throw new IllegalArgumentException("Invalid fingerprint");
        return "X_" + fp.substring(0,32);
    }
    public boolean strict() { return strict; }
    public Map<String,String> contacts() { return pins; }
    public ContactTrust withStrict(boolean value) { return new ContactTrust(value, pins); }
    public ContactTrust pin(String card) {
        String fp = parseCard(card), id = nodeId(fp);
        String previous = pins.get(id);
        if (previous != null && !previous.equals(fp)) throw new IllegalArgumentException("Fingerprint conflict");
        if (previous != null) return this;
        if (pins.size() >= MAX_CONTACTS) throw new IllegalArgumentException("Contact limit");
        Map<String,String> next = new TreeMap<>(pins);
        next.put(id, fp);
        return new ContactTrust(strict, next);
    }
    public ContactTrust remove(String id) {
        Map<String,String> next = new TreeMap<>(pins);
        next.remove(id);
        return new ContactTrust(strict, next);
    }
    /** Call ONLY after cryptographic signature verification; unknown keys allowed solely in compatibility mode. */
    public boolean allows(String id, byte[] signedPublicKey) throws GeneralSecurityException {
        String fp = fingerprint(signedPublicKey);
        if (!nodeId(fp).equals(id)) return false;
        String pin = pins.get(id);
        return pin == null ? !strict : pin.equals(fp);
    }
    public String encode() {
        StringBuilder out = new StringBuilder(strict ? "VXTRUST1:1" : "VXTRUST1:0");
        for (String value : pins.values()) out.append('\n').append(PREFIX).append(value);
        return out.toString();
    }
    public static ContactTrust decode(String value) {
        if (value == null || value.length() > 10 + MAX_CONTACTS * 71) throw new IllegalArgumentException("Trust store size");
        String[] parts = value.split("\n", -1);
        if (!parts[0].equals("VXTRUST1:0") && !parts[0].equals("VXTRUST1:1"))
            throw new IllegalArgumentException("Trust store version");
        ContactTrust result = empty().withStrict(parts[0].endsWith("1"));
        for (int i = 1; i < parts.length; i++) {
            int before = result.pins.size();
            result = result.pin(parts[i]);
            if (result.pins.size() == before) throw new IllegalArgumentException("Duplicate fingerprint");
        }
        if (!result.encode().equals(value)) throw new IllegalArgumentException("Noncanonical trust store");
        return result;
    }
}
