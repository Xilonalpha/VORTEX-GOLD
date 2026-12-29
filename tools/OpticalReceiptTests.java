import com.chemscanner.omniscient.optical.OpticalReceipt;
import java.util.Arrays;

public class OpticalReceiptTests {
    static int checks;
    static void check(boolean b) { if (!b) throw new AssertionError("receipt check "+(checks+1)); checks++; }
    public static void main(String[] args) {
        byte[] key = new byte[32]; Arrays.fill(key,(byte)7);
        byte[] other = key.clone(); other[31] ^= 1;
        String p = "{\"type\":\"vortex-ce-v2\",\"payload\":\"first-envelope\"}";
        String receipt = OpticalReceipt.create(key,p);
        check(receipt.length()==94);
        check(OpticalReceipt.matches(receipt, OpticalReceipt.create(key,p)));
        check(!OpticalReceipt.matches(receipt, OpticalReceipt.create(other,p)));
        check(!OpticalReceipt.matches(receipt, OpticalReceipt.create(key,p+"x")));
        check(!OpticalReceipt.matches(receipt, receipt.substring(0,93)));
        check(!OpticalReceipt.matches(receipt, receipt.substring(0,93)+(receipt.charAt(93)=='A'?'B':'A')));
        check(!OpticalReceipt.matches(receipt, null));
        check(!OpticalReceipt.matches(null, receipt));
        check(!OpticalReceipt.matches(receipt, receipt.substring(0,93)+"é"));
        check(!OpticalReceipt.matches(receipt, "VXACK0"+receipt.substring(6)));
        check(OpticalReceipt.create(key,p).equals(receipt));
        try { OpticalReceipt.create(new byte[31],p); throw new AssertionError(); } catch (IllegalArgumentException ok) { checks++; }
        try { OpticalReceipt.create(key,""); throw new AssertionError(); } catch (IllegalArgumentException ok) { checks++; }
        System.out.println("Optical receipt checks passed: "+checks);
    }
}
