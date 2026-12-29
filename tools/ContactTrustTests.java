package com.chemscanner.omniscient.security;

import java.util.*;

public final class ContactTrustTests {
    private static int checks;
    private static void check(boolean value) {
        checks++;
        if (!value) throw new AssertionError("Check " + checks);
    }
    private static void rejects(Runnable block) {
        boolean rejected = false;
        try { block.run(); } catch (IllegalArgumentException ex) { rejected = true; }
        check(rejected);
    }
    public static void main(String[] args) throws Exception {
        byte[] a = new byte[2592], b = new byte[2592];
        new Random(1).nextBytes(a); new Random(2).nextBytes(b);
        String ca = ContactTrust.card(a), cb = ContactTrust.card(b);
        String ia = WireGuard.nodeId(a), ib = WireGuard.nodeId(b);
        check(ca.length() == 70);
        check(ia.equals(ContactTrust.nodeId(ContactTrust.parseCard(ca))));
        check(ib.equals(ContactTrust.nodeId(ContactTrust.parseCard(cb))));
        check(ContactTrust.empty().allows(ia, a));
        check(!ContactTrust.empty().allows(ia, b));
        ContactTrust strict = ContactTrust.empty().withStrict(true);
        check(!strict.allows(ia, a));
        ContactTrust pinned = strict.pin(ca);
        check(pinned.allows(ia, a));
        check(!pinned.allows(ib, b));
        check(!pinned.allows(ia, b));
        check(pinned.pin(ca).contacts().size() == 1);
        check(pinned.withStrict(false).allows(ib, b));
        check(!pinned.remove(ia).allows(ia, a));
        String conflict = ca.substring(0, 38) + (ca.charAt(38) == '0' ? '1' : '0') + ca.substring(39);
        rejects(() -> pinned.pin(conflict));
        rejects(() -> pinned.pin(ca.toUpperCase(Locale.ROOT)));
        rejects(() -> pinned.pin(ca + " "));
        rejects(() -> pinned.pin("VXID2:" + ca.substring(6)));
        rejects(() -> pinned.pin("VXID1:" + "g".repeat(64)));
        rejects(() -> pinned.pin(null));
        rejects(() -> ContactTrust.decode("VXTRUST1:2"));
        rejects(() -> ContactTrust.decode(pinned.encode() + "\n" + ca));
        rejects(() -> ContactTrust.decode(pinned.encode() + "\n"));
        check(ContactTrust.decode(pinned.encode()).allows(ia, a));
        check(ContactTrust.decode(pinned.encode()).strict());
        check(ContactTrust.decode(ContactTrust.empty().encode()).encode().equals("VXTRUST1:0"));
        check(pinned.contacts().size() == 1 && strict.contacts().isEmpty());
        ContactTrust many = strict;
        for (int i=0;i<ContactTrust.MAX_CONTACTS;i++) {
            byte[] pk = new byte[2592]; new Random(100+i).nextBytes(pk);
            many = many.pin(ContactTrust.card(pk));
        }
        check(many.contacts().size() == 128);
        check(ContactTrust.decode(many.encode()).contacts().equals(many.contacts()));
        final ContactTrust full = many;
        rejects(() -> full.pin(ca));
        boolean immutable = false;
        try { pinned.contacts().clear(); } catch (UnsupportedOperationException ex) { immutable = true; }
        check(immutable);
        System.out.println("ContactTrust: " + checks + " checks PASS");
    }
}
