import com.chemscanner.omniscient.security.*;
import java.util.*;
public class ChunkTests {
 static int n;
 static void ok(boolean b,String label){if(!b)throw new AssertionError(label);System.out.println("PASS "+label);n++;}
 public static void main(String[] args){
  var c=new ChunkAssembler(2,100);
  String s="X_0123456789abcdef0123456789abcdef", id="FILE_12345678-1234-1234-1234-123456789abc";
  byte[] first=new byte[1024], last={7,8};Arrays.fill(first,(byte)3);
  ok(c.add(s,"A",id,"a.bin",1,2,last,0)==null,"out-of-order accepted incomplete");
  ok(c.add(s,"A",id,"a.bin",1,2,last,1)==null&&c.pending()==1,"identical duplicate ignored");
  var result=c.add(s,"A",id,"a.bin",0,2,first,2);
  ok(result.length==1026&&result[0]==3&&result[1024]==7&&c.pending()==0,"ordered reconstruction");
  c.add(s,"A",id,"a.bin",0,2,first,3);
  ok(c.add(s,"B",id,"a.bin",1,2,last,4)==null&&c.pending()==2,"group route isolation");
  ok(c.add(s,"C",id,"a.bin",0,2,first,5)==null&&c.pending()==2,"bounded concurrent assemblies");
  c.expire(104);ok(c.pending()==0,"monotonic TTL eviction");
  c.add(s,"A",id,"a.bin",0,2,first,110);
  byte[] other=first.clone();other[0]=4;
  ok(c.add(s,"A",id,"a.bin",0,2,other,111)==null&&c.pending()==0,"conflicting duplicate invalidates assembly");
  c.add(s,"A",id,"a.bin",0,2,first,112);
  ok(c.add(s,"A",id,"b.bin",1,2,last,113)==null&&c.pending()==0,"metadata mismatch invalidates assembly");
  ok(c.add(s,"A",id,"../x",0,1,last,114)==null&&c.pending()==0,"unsafe filename rejected");
  ok(c.add(s,"A",id,"a.bin",0,4097,first,115)==null,"oversize fragment count rejected");
  ok(c.add(s,"A",id,"a.bin",0,2,last,116)==null&&c.pending()==0,"short nonterminal chunk rejected");
  ok(c.add("spoof","A",id,"a.bin",0,1,last,117)==null,"invalid sender rejected");
  c.add(s,"A",id,"a.bin",0,2,first,118);c.clear();ok(c.pending()==0,"clear");
  System.out.println("ChunkTests: "+n+" passed");
 }
}
