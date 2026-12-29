package com.chemscanner.omniscient.transport;

import java.util.Arrays;
import java.util.List;
import java.util.Random;

public final class GattFragmentTests {
    private static int checks;
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name); checks++;
    }
    private static byte[] bytes(int n) { byte[] b = new byte[n]; new Random(n).nextBytes(b); return b; }
    private static byte[] transfer(List<byte[]> f, int mtu, boolean reverse) {
        GattFragmentCodec.Receiver r = new GattFragmentCodec.Receiver();
        byte[] result = null;
        for (int i = 0; i < f.size(); i++) {
            byte[] x = f.get(reverse ? f.size() - 1 - i : i);
            check(x.length <= mtu - 3, "ATT write bound");
            byte[] v = r.accept("peer", x, mtu, i);
            if (i < f.size() - 1) check(v == null, "incomplete");
            else result = v;
        }
        return result;
    }
    private static void reject(Runnable r) {
        try { r.run(); } catch (IllegalArgumentException e) { checks++; return; }
        throw new AssertionError("invalid input accepted");
    }
    public static void main(String[] args) {
        for (int mtu : new int[]{23, 64, 247, 517})
            for (int n : new int[]{1, 8, 9, 512, 6500, 65536}) {
                byte[] p = bytes(n);
                List<byte[]> f = GattFragmentCodec.encode(p, mtu, 123);
                check(Arrays.equals(p, transfer(f, mtu, false)), "ordered roundtrip");
                check(Arrays.equals(p, transfer(f, mtu, true)), "reverse roundtrip");
            }
        reject(() -> GattFragmentCodec.encode(new byte[0], 23));
        reject(() -> GattFragmentCodec.encode(new byte[65537], 23));
        reject(() -> GattFragmentCodec.encode(bytes(10), 22));
        reject(() -> GattFragmentCodec.encode(bytes(10), 518));
        List<byte[]> f = GattFragmentCodec.encode(bytes(20), 23, 1);
        GattFragmentCodec.Receiver r = new GattFragmentCodec.Receiver();
        check(r.accept("a", f.get(0), 23, 0)==null, "partial");
        check(r.accept("a", f.get(0), 23, 1)==null, "duplicate");
        check(r.accept("b", f.get(1), 23, 2)==null, "peer separation");
        check(r.accept("a", f.get(1), 23, 3)==null, "partial two");
        check(Arrays.equals(bytes(20), r.accept("a", f.get(2), 23, 4)), "complete");
        for (byte[] x:f) check(r.accept("a",x,23,5)==null,"completed replay");
        r = new GattFragmentCodec.Receiver();
        r.accept("a",f.get(0),23,0);
        byte[] corrupt = f.get(0).clone(); corrupt[corrupt.length-1]^=1;
        check(r.accept("a",corrupt,23,1)==null,"conflicting duplicate");
        for(byte[] x:f) check(r.accept("a",x,23,2)==null,"quarantined transfer");
        r = new GattFragmentCodec.Receiver();
        r.accept("a",f.get(0),23,0);
        r.accept("a",f.get(1),23,60_001);
        check(r.accept("a",f.get(2),23,60_002)==null,"expiry");
        check(Arrays.equals(bytes(20),r.accept("a",f.get(0),23,60_003)),"fresh reassembly");
        r = new GattFragmentCodec.Receiver();
        for(int i=0;i<2;i++) r.accept("a",GattFragmentCodec.encode(bytes(20),23,i).get(0),23,0);
        List<byte[]> extra=GattFragmentCodec.encode(bytes(20),23,4);
        for(byte[] x:extra) check(r.accept("a",x,23,1)==null,"peer saturation");
        r.disconnect("a");
        for(int i=0;i<extra.size()-1;i++) r.accept("a",extra.get(i),23,2);
        check(Arrays.equals(bytes(20),r.accept("a",extra.get(extra.size()-1),23,2)),"disconnect releases");
        byte[] bad=f.get(0).clone();bad[0]=0;
        check(r.accept("b",bad,23,3)==null,"magic rejected");
        bad=f.get(0).clone();bad[10]=0;bad[11]=0;
        check(r.accept("b",bad,23,3)==null,"count rejected");
        check(r.accept("b",new byte[21],23,3)==null,"oversize frame");
        r = new GattFragmentCodec.Receiver();
        for (int i=0;i<8;i++) r.accept("peer"+i, f.get(0),23,0);
        for(byte[] x:f) check(r.accept("extra",x,23,1)==null,"global saturation");
        r.disconnect("peer0");
        for (int i=0;i<f.size()-1;i++) r.accept("extra",f.get(i),23,2);
        check(Arrays.equals(bytes(20),r.accept("extra",f.get(f.size()-1),23,2)),"global capacity released");
        r = new GattFragmentCodec.Receiver();
        for (int id=0;id<256;id++) {
            byte[] one=GattFragmentCodec.encode(bytes(1),23,id).get(0);
            check(Arrays.equals(bytes(1),r.accept("peer",one,23,0)),"completed window");
        }
        byte[] one=GattFragmentCodec.encode(bytes(1),23,256).get(0);
        check(r.accept("peer",one,23,1)==null,"completed cache saturation");
        check(Arrays.equals(bytes(1),r.accept("peer",one,23,60_001)),"completed cache expiry");
        System.out.println("GATT fragmentation checks passed: "+checks);
    }
}
