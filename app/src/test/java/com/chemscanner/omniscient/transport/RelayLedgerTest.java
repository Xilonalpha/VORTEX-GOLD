package com.chemscanner.omniscient.transport;
import com.chemscanner.omniscient.security.*;
import org.bouncycastle.crypto.AsymmetricCipherKeyPair;
import org.bouncycastle.pqc.crypto.crystals.dilithium.*;
import org.bouncycastle.pqc.crypto.mlkem.*;
import org.junit.Test;
import java.security.SecureRandom;
import java.util.*;
import static org.junit.Assert.*;

public class RelayLedgerTest {
    static final long NOW=1800000000000L;
    static final String SECRET="test-only-strong-secret-example-A";
    static class Node{
        final DilithiumPublicKeyParameters pub;
        final DilithiumPrivateKeyParameters priv;
        final MLKEMPrivateKeyParameters kem;
        final RelayPacket card;
        Node(byte[] room)throws Exception{
            DilithiumKeyPairGenerator g=new DilithiumKeyPairGenerator();
            g.init(new DilithiumKeyGenerationParameters(new SecureRandom(),DilithiumParameters.dilithium5));
            AsymmetricCipherKeyPair pair=g.generateKeyPair();pub=(DilithiumPublicKeyParameters)pair.getPublic();priv=(DilithiumPrivateKeyParameters)pair.getPrivate();
            kem=(MLKEMPrivateKeyParameters)IndividualRatchet.generate().getPrivate();
            card=RelayPacket.card(room,NOW,pub,priv,kem.getPublicKey());
        }
    }
    @Test public void actualThreeNodeCiphertextAndSignedReceipt()throws Exception{
        byte[] room=RelayPacket.room(SECRET);Node a=new Node(room),b=new Node(room),c=new Node(room);
        RelayLedger lA=new RelayLedger(List.of(),x->{}),lB=new RelayLedger(List.of(),x->{}),lC=new RelayLedger(List.of(),x->{});
        assertTrue(lB.admit(c.card,"",null,NOW));assertTrue(lA.admit(lB.card(c.card.from,NOW),"",null,NOW));
        RelayPacket data=RelayPacket.data(room,NOW,a.pub,a.priv,lA.card(c.card.from,NOW),"hello from A".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(lA.admit(data,"hello from A",null,NOW));
        RelayPacket carry=RelayPacket.parse(data.encoded(),room,NOW);
        assertTrue(lB.admit(carry,"",null,NOW));
        assertTrue(lB.admit(carry,"",null,NOW));
        assertEquals(2,lB.entries(NOW).size());
        assertFalse(lA.entries(NOW).stream().filter(e->e.packet.kind==RelayPacket.DATA).findFirst().get().delivered);
        try{carry.open(b.card.from,b.kem);fail("relay decrypted");}catch(Exception expected){}
        try{carry.open(c.card.from,b.kem);fail("wrong KEM");}catch(Exception expected){}
        try{RelayPacket.ack(carry,NOW,b.pub,b.priv);fail("relay signed recipient receipt");}catch(Exception expected){}
        MLKEMPrivateKeyParameters restored=new MLKEMPrivateKeyParameters(MLKEMParameters.ml_kem_1024,c.kem.getEncoded());
        assertArrayEquals("hello from A".getBytes(java.nio.charset.StandardCharsets.UTF_8),carry.open(c.card.from,restored));
        RelayPacket ack=RelayPacket.ack(carry,NOW+1,c.pub,c.priv);
        assertTrue(lC.admit(carry,"hello from A",ack,NOW+1));
        assertEquals(2,lC.entries(NOW+1).size());
        assertTrue(ack.acknowledges(data));
        assertTrue(lB.admit(RelayPacket.parse(ack.encoded(),room,NOW+1),"",null,NOW+1));
        assertTrue(lA.admit(ack,"",null,NOW+1));
        assertTrue(lA.entries(NOW+1).stream().filter(e->e.packet.kind==RelayPacket.DATA).findFirst().get().delivered);
        assertTrue(lB.entries(NOW+1).stream().allMatch(e->e.text.isEmpty()));
    }
    @Test public void wrongRoomTamperExpiryAndUnrelatedReceipt()throws Exception{
        byte[] room=RelayPacket.room(SECRET);Node a=new Node(room),c=new Node(room);
        RelayPacket p=RelayPacket.data(room,NOW,a.pub,a.priv,c.card,new byte[512]);
        RelayPacket other=RelayPacket.data(room,NOW,a.pub,a.priv,c.card,new byte[512]);
        assertFalse(RelayPacket.ack(other,NOW,c.pub,c.priv).acknowledges(p));
        byte[] bad=p.encoded();bad[bad.length-1]^=1;
        try{RelayPacket.parse(bad,room,NOW);fail("tamper");}catch(Exception expected){}
        try{RelayPacket.parse(p.encoded(),RelayPacket.room("alternate-secret-0000"),NOW);fail("room");}catch(Exception expected){}
        try{RelayPacket.parse(p.encoded(),room,NOW+RelayPacket.TTL+1);fail("expired");}catch(Exception expected){}
        try{RelayPacket.data(room,NOW,a.pub,a.priv,c.card,new byte[513]);fail("oversize");}catch(Exception expected){}
    }
    @Test public void durableDebitRestoreAndAtomicFailure()throws Exception{
        byte[] room=RelayPacket.room(SECRET);Node a=new Node(room),c=new Node(room);
        RelayPacket p=RelayPacket.data(room,NOW,a.pub,a.priv,c.card,new byte[]{1});
        RelayPacket ack=RelayPacket.ack(p,NOW,c.pub,c.priv);
        RelayLedger fail=new RelayLedger(List.of(),x->{throw new java.io.IOException("disk");});
        try{fail.admit(p,"x",ack,NOW);fail("persist");}catch(java.io.IOException expected){}
        assertTrue(fail.entries(NOW).isEmpty());
        List<RelayLedger.Entry> saved=new ArrayList<>();
        RelayLedger ledger=new RelayLedger(List.of(),x->{saved.clear();saved.addAll(x);});
        assertTrue(ledger.admit(p,"",null,NOW));
        assertNotNull(ledger.next(NOW));assertEquals(1,saved.get(0).attempts);
        RelayLedger restored=new RelayLedger(saved,x->{});
        assertNull(restored.next(NOW));
        for(int i=1;i<RelayLedger.MAX_TX;i++)assertNotNull(restored.next(NOW+i*RelayLedger.RETRY));
        assertNull(restored.next(NOW+RelayLedger.MAX_TX*RelayLedger.RETRY));
        assertFalse(restored.entries(NOW).get(0).delivered);
        assertTrue(restored.entries(NOW+RelayPacket.TTL+1).isEmpty());
    }
}
