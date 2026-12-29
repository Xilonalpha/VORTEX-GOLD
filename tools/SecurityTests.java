import com.chemscanner.omniscient.security.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;
public class SecurityTests {
    static int passes;
    static void check(String name, boolean ok) { if(!ok) throw new AssertionError(name); System.out.println("PASS "+name); passes++; }
    static boolean reject(byte[] frame) { try { WireGuard.readField(new DataInputStream(new ByteArrayInputStream(frame)),1,128); return false; } catch(IOException e){return true;} }
    static String enc(byte[] b) {return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    static String sign(PrivateKey key, String payload) throws Exception {
        byte[] b=payload.getBytes(StandardCharsets.UTF_8); Signature sig=Signature.getInstance("SHA256withECDSA");
        sig.initSign(key);sig.update(b);return "VG1."+enc(b)+"."+enc(sig.sign());
    }
    public static void main(String[] args) throws Exception {
        check("root generation/format",WireGuard.validSecret(WireGuard.randomSecret()));
        check("short secret rejected",!WireGuard.validSecret("1234"));
        check("noncanonical base64 rejected",!WireGuard.validSecret("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB"));
        check("random key independent",!WireGuard.randomSecret().equals(WireGuard.randomSecret()));
        check("valid frame", Arrays.equals(new byte[]{1,2}, WireGuard.readField(new DataInputStream(new ByteArrayInputStream(WireGuard.fields(new byte[]{1,2}))),1,128)));
        check("negative length",reject(new byte[]{-1,-1,-1,-1}));
        check("oversize length",reject(new byte[]{127,-1,-1,-1}));
        check("truncated payload",reject(new byte[]{0,0,0,4,1}));
        check("zero length",reject(new byte[]{0,0,0,0}));
        check("ambiguous concat separated",!Arrays.equals(WireGuard.fields(new byte[]{1},new byte[]{2,3}),WireGuard.fields(new byte[]{1,2},new byte[]{3})));
        try{WireGuard.fields(new byte[WireGuard.MAX_FRAME]);throw new AssertionError();}catch(IOException e){check("aggregate size bound",true);}
        try{WireGuard.readLimited(new ByteArrayInputStream(new byte[17]),16);throw new AssertionError();}catch(IOException e){check("stream cap",true);}
        check("stream exact cap",WireGuard.readLimited(new ByteArrayInputStream(new byte[16]),16).length==16);
        check("safe filename","picture.png".equals(WireGuard.safeFilename("picture.png")));
        for(String invalid:new String[]{"../secret","/tmp/x","a\\b","..","a|b"}){try{WireGuard.safeFilename(invalid);throw new AssertionError(invalid);}catch(IllegalArgumentException e){check("filename rejection "+invalid,true);}}
        var replay = new WireGuard.ReplayCache(2); long now=1000000;
        check("first packet",replay.accept("one",now));check("duplicate rejected",!replay.accept("one",now));
        check("second packet",replay.accept("two",now));check("cache refuses saturation",!replay.accept("three",now));
        check("cache expiry",replay.accept("three",now+2*WireGuard.WINDOW_MS+1));
        check("stale timestamp",!WireGuard.fresh(now-300001,now));check("future timestamp",!WireGuard.fresh(now+300001,now));
        check("boundary timestamp",WireGuard.fresh(now+300000,now));
        byte[] root=WireGuard.secret(WireGuard.randomSecret());
        byte[] k=WireGuard.derive(root,new byte[]{1,2});check("KDF deterministic",Arrays.equals(k,WireGuard.derive(root,new byte[]{1,2})));
        check("KDF domain separation",!Arrays.equals(k,WireGuard.derive(root,new byte[]{1,3})));
        byte[] nonce=new byte[12],aad={1,2},plain={9,8};new SecureRandom().nextBytes(nonce);Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(k,"AES"),new GCMParameterSpec(128,nonce));c.updateAAD(aad);byte[] ct=c.doFinal(plain);
        c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(k,"AES"),new GCMParameterSpec(128,nonce));c.updateAAD(aad);check("AES-GCM roundtrip",Arrays.equals(plain,c.doFinal(ct)));
        c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(k,"AES"),new GCMParameterSpec(128,nonce));c.updateAAD(new byte[]{0,2});
        try{c.doFinal(ct);throw new AssertionError();}catch(AEADBadTagException e){check("changed AAD rejected",true);}
        var gen=KeyPairGenerator.getInstance("EC");gen.initialize(256);var pair=gen.generateKeyPair();var other=gen.generateKeyPair();String issuer=Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());
        String token=sign(pair.getPrivate(),"VORTEX-GOLD-CE|customer01|2000");
        check("signed license",SignedLicense.verify(token,issuer,1000));check("expired license",!SignedLicense.verify(token,issuer,2000));
        check("wrong signer",!SignedLicense.verify(token,Base64.getEncoder().encodeToString(other.getPublic().getEncoded()),1000));
        check("modified claims",!SignedLicense.verify(token.replace(token.split("\\.")[1],enc("VORTEX-GOLD-CE|customer01|9999".getBytes())),issuer,1000));
        check("missing public key",!SignedLicense.verify(token,"",1000));check("legacy magic code refused",!SignedLicense.verify("legacy",issuer,1000));
        check("wrong product",!SignedLicense.verify(sign(pair.getPrivate(),"OTHER|customer01|2000"),issuer,1000));
        System.out.println("TOTAL "+passes+" PASS");
    }
}
