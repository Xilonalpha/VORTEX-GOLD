import com.chemscanner.omniscient.security.WireGuard;
import com.chemscanner.omniscient.security.OriginalOmegaCodec;
import com.chemscanner.omniscient.security.SignedLicense;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.bouncycastle.pqc.crypto.mlkem.*;
import java.io.*;
import java.net.*;
import java.security.*;
import java.util.*;

public final class OriginalRecoveryChecks {
    static int checks;
    static void check(boolean value) { if (!value) throw new AssertionError("check "+checks); checks++; }
    static void reject(byte[] input) throws Exception {
        try { WireGuard.readField(new DataInputStream(new ByteArrayInputStream(input)), 1, WireGuard.MAX_FRAME); throw new AssertionError("invalid input accepted"); }
        catch (IOException expected) { checks++; }
    }
    static byte[] size(int n) throws Exception { ByteArrayOutputStream b=new ByteArrayOutputStream(); new DataOutputStream(b).writeInt(n); return b.toByteArray(); }
    public static void main(String[] args) throws Exception {
        for(int n: new int[]{-1,0,Integer.MAX_VALUE,WireGuard.MAX_FRAME+1,42}) reject(size(n));
        byte[] payload=new byte[16384]; new SecureRandom().nextBytes(payload);
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getLoopbackAddress()); Socket client=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort()); Socket received=server.accept()) {
            DataOutputStream out=new DataOutputStream(client.getOutputStream());
            out.writeUTF("MESH_MSG"); out.writeInt(payload.length); out.write(payload); out.flush();
            DataInputStream in=new DataInputStream(received.getInputStream());
            check(in.readUTF().equals("MESH_MSG")); check(Arrays.equals(payload,WireGuard.readField(in,1,WireGuard.MAX_FRAME)));
        }
        check(WireGuard.safeFilename("photo.jpg").equals("photo.jpg"));
        for(String bad: new String[]{"../hidden","/etc/passwd","a/b","a..b"}) {
            try {WireGuard.safeFilename(bad); throw new AssertionError("unsafe filename accepted");} catch(IllegalArgumentException ex) {checks++;}
        }
        WireGuard.ReplayCache replay=new WireGuard.ReplayCache(2);
        check(replay.accept("one",0)); check(!replay.accept("one",1)); check(replay.accept("two",2));check(!replay.accept("three",3));check(replay.accept("three",600003));
        KeyPairGenerator ec=KeyPairGenerator.getInstance("EC"); ec.initialize(256); KeyPair issuer=ec.generateKeyPair();
        byte[] claims="VORTEX-GOLD-CE|TEST0001|1000".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        Signature sig=Signature.getInstance("SHA256withECDSA"); sig.initSign(issuer.getPrivate()); sig.update(claims);
        String token="VG1."+Base64.getUrlEncoder().withoutPadding().encodeToString(claims)+"."+Base64.getUrlEncoder().withoutPadding().encodeToString(sig.sign());
        String key=Base64.getEncoder().encodeToString(issuer.getPublic().getEncoded());
        check(SignedLicense.verify(token,key,999));check(!SignedLicense.verify(token,key,1000));check(!SignedLicense.verify(token,"",999));check(!SignedLicense.verify(token+"!",key,999));
        SecureRandom random=new SecureRandom(); DilithiumKeyPairGenerator d=new DilithiumKeyPairGenerator(); d.init(new DilithiumKeyGenerationParameters(random,DilithiumParameters.dilithium5));
        var pair=d.generateKeyPair(); var pk=(DilithiumPublicKeyParameters)pair.getPublic(); var sk=(DilithiumPrivateKeyParameters)pair.getPrivate();
        var copyPk=new DilithiumPublicKeyParameters(DilithiumParameters.dilithium5,pk.getEncoded());
        var copySk=new DilithiumPrivateKeyParameters(DilithiumParameters.dilithium5,sk.getEncoded(),copyPk);
        var signer=new DilithiumSigner(); signer.init(true,copySk); byte[] signed=signer.generateSignature(payload);
        check(signed.length==4627);check(copyPk.getEncoded().length==2592);check(WireGuard.nodeId(pk.getEncoded()).equals(WireGuard.nodeId(copyPk.getEncoded())));
        signer.init(false,copyPk);check(signer.verifySignature(payload,signed)); signed[0]^=1; check(!signer.verifySignature(payload,signed));
        MLKEMKeyPairGenerator kem=new MLKEMKeyPairGenerator(); kem.init(new MLKEMKeyGenerationParameters(random,MLKEMParameters.ml_kem_1024));
        var kp=kem.generateKeyPair(); var encapsulation=new MLKEMGenerator(random).generateEncapsulated((MLKEMPublicKeyParameters)kp.getPublic());
        check(encapsulation.getEncapsulation().length==1568);check(Arrays.equals(encapsulation.getSecret(),new MLKEMExtractor((MLKEMPrivateKeyParameters)kp.getPrivate()).extractSecret(encapsulation.getEncapsulation())));
        for(int i=0;i<32;i++) {
            byte[] entropy=new byte[32]; random.nextBytes(entropy);
            check(Arrays.equals(payload,OriginalOmegaCodec.shuffle(OriginalOmegaCodec.shuffle(payload,entropy,false),entropy,true)));
        }
        for(int n:new int[]{1,16,1024,8187,8192,65536}) {
            byte[] raw=new byte[n]; random.nextBytes(raw);
            byte[] padded=OriginalOmegaCodec.pad(raw,8192,random);
            check(padded.length==Math.max(8192,n+4));
            check(Arrays.equals(raw,OriginalOmegaCodec.unpad(padded)));
            check(!Arrays.equals(padded,OriginalOmegaCodec.pad(raw,8192,random)) || n+4>=8192);
        }
        for(byte[] malformed:new byte[][]{new byte[4],new byte[5],new byte[]{127,127,127,127,0}}) {
            try {OriginalOmegaCodec.unpad(malformed); throw new AssertionError("invalid padding accepted");} catch(IllegalArgumentException ex) {checks++;}
        }
        System.out.println("R03 checks passed: "+checks+" (JVM, actual BC 1.80; no Android runtime)");
    }
}
