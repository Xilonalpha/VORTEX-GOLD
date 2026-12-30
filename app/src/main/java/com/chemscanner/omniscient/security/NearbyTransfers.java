package com.chemscanner.omniscient.security;
import java.util.*;
import java.util.Base64;

/** Bounded, ordered reassembly with exact length and SHA-256 integrity. Commit final chunk only via caller sink. */
public final class NearbyTransfers {
    public static final int CHUNK=8192, MAX=WireGuard.MAX_FILE;
    public interface Sink { boolean save(String kind,String name,byte[] data) throws Exception; }
    private static final class State {
        final String meta; final byte[] bytes; int next; long last;
        State(String meta,int size,long now){this.meta=meta;bytes=new byte[size];last=now;}
    }
    private final Map<String,State> active=new HashMap<>();
    private final LinkedHashMap<String,Long> done=new LinkedHashMap<>();
    public synchronized void clear(){active.clear();done.clear();}
    public static int count(int size){if(size<1||size>MAX)throw new IllegalArgumentException("size");return (size+CHUNK-1)/CHUNK;}
    public static String chunk(String target,String id,String kind,String name,byte[] data,int index,String hash){
        int total=count(data.length);
        if(index<0||index>=total)throw new IllegalArgumentException("index");
        return "N5_CHUNK|"+target+"|"+id+"|"+kind+"|"+WireGuard.safeFilename(name)+"|"+index+"|"+total+"|"+data.length+"|"+hash+"|"+
          Base64.getEncoder().encodeToString(Arrays.copyOfRange(data,index*CHUNK,Math.min(data.length,(index+1)*CHUNK)));
    }
    public synchronized boolean accept(String sender,String msg,long now,Sink sink) throws Exception {
        active.entrySet().removeIf(e->now-e.getValue().last>600000);
        done.entrySet().removeIf(e->now-e.getValue()>600000);
        String[] p=msg.split("\\|",-1);
        if(p.length!=10||!p[0].equals("N5_CHUNK")||!p[2].matches("[a-f0-9-]{36}")||
          !(p[3].equals("FILE")||p[3].equals("VOICE"))||!p[8].matches("[a-f0-9]{64}"))return false;
        String name=WireGuard.safeFilename(p[4]);
        int i=Integer.parseInt(p[5]),total=Integer.parseInt(p[6]),size=Integer.parseInt(p[7]);
        if(total!=count(size)||i<0||i>=total||p[9].length()>11000)return false;
        byte[] data=Base64.getDecoder().decode(p[9]);
        if(data.length!=Math.min(CHUNK,size-i*CHUNK))return false;
        String key=sender+":"+p[2],meta=String.join("|",p[1],p[3],name,p[6],p[7],p[8]);
        // Completed duplicate recognition is performed on exact authenticated batch at service level.
        if(done.containsKey(key))return false;
        State s=active.get(key);
        if(s==null){if(i!=0||active.size()>=4)return false;s=new State(meta,size,now);active.put(key,s);}
        if(!s.meta.equals(meta)||i!=s.next)return false;
        System.arraycopy(data,0,s.bytes,i*CHUNK,data.length);s.last=now;
        if(i==total-1){
            if(!NearbyReceipt.id(s.bytes).equals(p[8])){active.remove(key);return false;}
            if(!sink.save(p[3],name,s.bytes)){active.remove(key);return false;}
            active.remove(key); if(done.size()>=128)done.remove(done.keySet().iterator().next());done.put(key,now);
        } else s.next++;
        return true;
    }
}
