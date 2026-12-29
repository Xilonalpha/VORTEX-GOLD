import com.chemscanner.omniscient.security.*;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import java.security.*;
import java.util.*;
public class PqTests {
 static int n;
 static void pass(String x){System.out.println("PASS "+x);n++;}
 static void fail(String name, Throwing x)throws Exception{try{x.run();throw new AssertionError(name);}catch(Exception e){pass(name);}}
 interface Throwing {void run()throws Exception;}
 public static void main(String[] args)throws Exception{
  var rng=new SecureRandom();var id=PqEnvelope.newIdentity(rng);var id2=PqEnvelope.newIdentity(rng);
  var root=WireGuard.secret(WireGuard.randomSecret());var now=System.currentTimeMillis();byte[] text="VORTEX GOLD test".getBytes();
  var pub=(DilithiumPublicKeyParameters)id.getPublic();var priv=(DilithiumPrivateKeyParameters)id.getPrivate();
  byte[] sealed=PqEnvelope.seal(text,root,pub,priv,now,rng);var parsed=PqEnvelope.verify(sealed,now);
  if(!Arrays.equals(text,parsed.open(root)))throw new AssertionError();pass("actual ML-KEM-1024 + Dilithium5 + AES-GCM roundtrip");
  if(!parsed.nodeId.equals(WireGuard.nodeId(pub.getEncoded())))throw new AssertionError();pass("fingerprint from authenticated signing key");
  byte[] another=PqEnvelope.seal(text,root,pub,priv,now,rng);
  if(Arrays.equals(sealed,another))throw new AssertionError();pass("independent nonce and KEM encapsulation");
  var signed2=PqEnvelope.seal(text,root,(DilithiumPublicKeyParameters)id2.getPublic(),(DilithiumPrivateKeyParameters)id2.getPrivate(),now,rng);
  if(PqEnvelope.verify(signed2,now).nodeId.equals(parsed.nodeId))throw new AssertionError();pass("distinct peer identities");
  fail("wrong group key",()->parsed.open(WireGuard.secret(WireGuard.randomSecret())));
  for(int off:new int[]{0,17,60,2700,sealed.length-1}){byte[] bad=sealed.clone();bad[off]^=1;fail("tamper offset "+off,()->PqEnvelope.verify(bad,now));}
  fail("truncated packet",()->PqEnvelope.verify(Arrays.copyOf(sealed,sealed.length-1),now));
  fail("trailing bytes",()->PqEnvelope.verify(Arrays.copyOf(sealed,sealed.length+1),now));
  fail("expired PQ frame",()->PqEnvelope.verify(sealed,now+WireGuard.WINDOW_MS+1));
  byte[] identity=PqEnvelope.encodeIdentity(id);
  var restored=PqEnvelope.restoreIdentity(identity);
  if(!Arrays.equals(pub.getEncoded(),((DilithiumPublicKeyParameters)restored.getPublic()).getEncoded()))throw new AssertionError();pass("identity roundtrip preserves fingerprint");
  byte[] restoredFrame=PqEnvelope.seal(text,root,(DilithiumPublicKeyParameters)restored.getPublic(),(DilithiumPrivateKeyParameters)restored.getPrivate(),now,rng);
  if(!Arrays.equals(PqEnvelope.verify(restoredFrame,now).open(root),text))throw new AssertionError();pass("restored key signs real envelope");
  var mixed=new org.bouncycastle.crypto.AsymmetricCipherKeyPair(id2.getPublic(),id.getPrivate());
  fail("mismatched identity pair",()->PqEnvelope.restoreIdentity(PqEnvelope.encodeIdentity(mixed)));
  fail("truncated stored identity",()->PqEnvelope.restoreIdentity(Arrays.copyOf(identity,identity.length-3)));
  fail("trailing stored identity",()->PqEnvelope.restoreIdentity(Arrays.copyOf(identity,identity.length+1)));
  System.out.println("TOTAL "+n+" PASS");
 }
}
