package com.chemscanner.omniscient.transport;
import java.util.Arrays;

public final class BleReceiptTests {
    private static int checks;
    private static void test(boolean ok) { checks++; if (!ok) throw new AssertionError("check "+checks); }
    private static String hex(byte[] data) {
        StringBuilder s=new StringBuilder(); for(byte b:data) s.append(String.format("%02x",b&255)); return s.toString();
    }
    public static void main(String[] args) {
        byte[] key=new byte[32]; for(int i=0;i<32;i++) key[i]=(byte)i;
        String envelope="envelope-țară";
        byte[] receipt=BleDeliveryReceipt.create(key,envelope);
        test(hex(receipt).equals("014d9bccce977edba3075b06a04822d535"));
        test(receipt.length<=20);
        test(BleDeliveryReceipt.matches(receipt,BleDeliveryReceipt.create(key,envelope)));
        test(!BleDeliveryReceipt.matches(receipt,BleDeliveryReceipt.create(key,envelope+"x")));
        byte[] wrong=key.clone(); wrong[0]^=1;
        test(!BleDeliveryReceipt.matches(receipt,BleDeliveryReceipt.create(wrong,envelope)));
        test(!BleDeliveryReceipt.matches(receipt,new byte[]{0}));
        test(!BleDeliveryReceipt.matches(receipt,null));
        for(int i=0;i<receipt.length;i++) {
            byte[] tampered=receipt.clone(); tampered[i]^=1;
            test(!BleDeliveryReceipt.matches(receipt,tampered));
        }
        BleDeliveryReceipt.Slot slot=new BleDeliveryReceipt.Slot(), other=new BleDeliveryReceipt.Slot();
        long first=slot.begin(), second=slot.begin(), peer=other.begin();
        test(!slot.complete(first,receipt)); test(Arrays.equals(slot.read(),new byte[]{0}));
        test(!slot.complete(second,null)); test(slot.complete(second,receipt));
        test(BleDeliveryReceipt.matches(receipt,slot.read())); test(Arrays.equals(other.read(),new byte[]{0}));
        byte[] returned=slot.read(); returned[1]^=1; test(BleDeliveryReceipt.matches(receipt,slot.read()));
        byte[] copied=receipt.clone(); test(other.complete(peer,copied)); copied[1]^=1;
        test(BleDeliveryReceipt.matches(receipt,other.read())); slot.begin();
        test(Arrays.equals(slot.read(),new byte[]{0})); test(!slot.complete(second,receipt));
        byte[] oversized=new byte[GattFragmentCodec.MAX_MESSAGE+1];
        for(String invalid:new String[]{null,"",new String(oversized,java.nio.charset.StandardCharsets.US_ASCII)}) {
            try { BleDeliveryReceipt.create(key,invalid); test(false); } catch(IllegalArgumentException ex) { test(true); }
        }
        try { BleDeliveryReceipt.create(new byte[31],envelope); test(false); } catch(IllegalArgumentException ex) { test(true); }
        // Independent expected mapping for every configured transport combination.
        ExplicitTransportRouter.Route[] routes={ExplicitTransportRouter.Route.LOCAL_MESH,
            ExplicitTransportRouter.Route.OPTICAL,ExplicitTransportRouter.Route.SATELLITE,
            ExplicitTransportRouter.Route.CONFLICT,ExplicitTransportRouter.Route.ONION,
            ExplicitTransportRouter.Route.CONFLICT,ExplicitTransportRouter.Route.CONFLICT,
            ExplicitTransportRouter.Route.CONFLICT};
        for(int mask=0;mask<8;mask++) {
            boolean optical=(mask&1)!=0,satellite=(mask&2)!=0,onion=(mask&4)!=0;
            test(ExplicitTransportRouter.select(optical,satellite,onion)==routes[mask]);
            test(ExplicitTransportRouter.mediaAllowed(true,optical,satellite,onion)==(mask==0));
            test(!ExplicitTransportRouter.mediaAllowed(false,optical,satellite,onion));
        }
        System.out.println("BLE receipt/router: "+checks+" checks PASS");
    }
}
