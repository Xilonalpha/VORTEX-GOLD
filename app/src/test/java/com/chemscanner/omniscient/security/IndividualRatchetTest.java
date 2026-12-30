package com.chemscanner.omniscient.security;
import org.junit.Test;
import static org.junit.Assert.*;
import org.bouncycastle.pqc.crypto.mlkem.*;
import java.util.*;

public class IndividualRatchetTest {
    @Test public void actualKemAndChainOutOfOrderTamperReplayRekey() throws Exception {
        var b=IndividualRatchet.generate();
        var c=IndividualRatchet.generate();
        var send=new IndividualRatchet.Sender("alice","bob",((MLKEMPublicKeyParameters)b.getPublic()).getEncoded());
        var recv=new IndividualRatchet.Receiver("bob",(MLKEMPrivateKeyParameters)b.getPrivate());
        var wrong=new IndividualRatchet.Receiver("bob",(MLKEMPrivateKeyParameters)c.getPrivate());
        byte[][] data=new byte[20][], packets=new byte[20][];
        for(int i=0;i<20;i++){data[i]=("message "+i).getBytes();packets[i]=send.seal(data[i]);}
        try{wrong.open("alice",packets[0],100);fail();}catch(Exception expected){}
        byte[] tamper=packets[5].clone();tamper[tamper.length-1]^=1;
        try{recv.open("alice",tamper,100);fail();}catch(Exception expected){}
        try{recv.open("mallory",packets[5],100);fail();}catch(Exception expected){}
        for(int i=19;i>=0;i--)assertArrayEquals(data[i],recv.open("alice",packets[i],100));
        try{recv.open("alice",packets[5],101);fail();}catch(Exception expected){}
        assertFalse(Arrays.equals(Arrays.copyOfRange(packets[0],4,1572),Arrays.copyOfRange(packets[16],4,1572)));
        send.clear();recv.clear();
    }
}
