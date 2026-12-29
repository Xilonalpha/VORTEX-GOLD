import com.chemscanner.omniscient.optical.OpticalFrames;
import java.util.*;
import java.util.zip.CRC32;
import java.nio.charset.StandardCharsets;

public class OpticalTests {
    static int checks;
    static void check(boolean yes) { if (!yes) throw new AssertionError("check " + (checks+1)); checks++; }
    static void rejects(Runnable r) { try { r.run(); } catch(IllegalArgumentException ex) { checks++; return; } throw new AssertionError("accepted invalid"); }
    static String transfer(String payload) { return transfer(payload, false); }
    static String transfer(String payload, boolean legacy) {
        List<String> frames = legacy ? OpticalFrames.encodeLegacy(payload) : OpticalFrames.encode(payload);
        Collections.shuffle(frames, new Random(7));
        OpticalFrames.Receiver r = new OpticalFrames.Receiver();
        String result = null;
        for (String page : frames) {
            String x = r.accept(page, 10);
            if (x != null) result = x;
            check(r.accept(page, 10) == null);
        }
        check(r.received() == frames.size());
        return result;
    }
    public static void main(String[] args) {
        check("Salut".equals(transfer("Salut")));
        String pq = "{\"type\":\"vortex-ce-v2\",\"payload\":\"" + "ABCdef0123+/".repeat(1200) + "\"}";
        check(pq.equals(transfer(pq)));
        String unicode = "Salut România 🌍".repeat(400);
        check(unicode.equals(transfer(unicode)));
        String max = "Z".repeat(OpticalFrames.MAX_BYTES);
        check(max.equals(transfer(max)));
        check(max.equals(transfer(max, true)));
        check(pq.equals(transfer(pq, true)));
        check(OpticalFrames.encode(pq).get(0).startsWith("VXOPT2|"));
        check(OpticalFrames.encodeLegacy(pq).get(0).startsWith("VXOPT1|"));
        OpticalFrames.Receiver mixed = new OpticalFrames.Receiver();
        mixed.accept(OpticalFrames.encode(pq).get(0), 0);
        rejects(() -> mixed.accept(OpticalFrames.encodeLegacy(pq).get(0), 1));
        rejects(() -> OpticalFrames.encode(""));
        rejects(() -> OpticalFrames.encode(max+"X"));
        List<String> f = OpticalFrames.encode(pq);
        OpticalFrames.Receiver r = new OpticalFrames.Receiver();
        check(r.accept(f.get(0), 0) == null);
        check(r.accept(f.get(0), 1) == null && r.received() == 1);
        rejects(() -> r.accept(f.get(1).replaceFirst("\\|[a-f0-9]{8}\\|", "|00000000|"), 1));
        rejects(() -> r.accept(OpticalFrames.encode("other").get(0), 1));
        check(r.accept(f.get(1), OpticalFrames.TIMEOUT_MS) == null && r.received() == 1);
        r.reset();
        String[] parts = f.get(0).split("\\|", -1);
        byte[] chunk = Base64.getUrlDecoder().decode(parts[6]); chunk[0] ^= 1;
        CRC32 crc = new CRC32(); crc.update(chunk);
        parts[5] = String.format("%08x", crc.getValue()); parts[6] = Base64.getUrlEncoder().withoutPadding().encodeToString(chunk);
        ArrayList<String> forged = new ArrayList<>(f); forged.set(0, String.join("|", parts));
        for (int i=0;i<forged.size()-1;i++) check(r.accept(forged.get(i), 1)==null);
        rejects(() -> r.accept(forged.get(forged.size()-1), 1));
        check(r.received()==0);
        rejects(() -> r.accept("VXOPT1|"+"A".repeat(2000), 1));
        rejects(() -> r.accept(f.get(0).replace("|0|", "|99999|"), 1));
        System.out.println("Optical framing checks passed: "+checks);
    }
}
