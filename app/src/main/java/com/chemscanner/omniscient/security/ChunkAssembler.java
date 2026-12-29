package com.chemscanner.omniscient.security;

import java.util.*;
import java.util.regex.Pattern;

/** Bounded, expiring, route-scoped fragment assembly. Caller uses monotonic milliseconds. */
public final class ChunkAssembler {
    public static final int CHUNK = 1024, MAX_CHUNKS = WireGuard.MAX_FILE / CHUNK;
    private static final Pattern ID = Pattern.compile("(FILE|VOICE)_[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
    private final int slots;
    private final long ttl;
    private final Map<String, Transfer> transfers = new HashMap<>();
    private static final class Transfer {
        final long created; final int total; final String name;
        final byte[][] chunks; int received, bytes;
        Transfer(long now,int total,String name){this.created=now;this.total=total;this.name=name;chunks=new byte[total][];}
    }
    public ChunkAssembler(int slots,long ttl) {
        if(slots<1||slots>16||ttl<1)throw new IllegalArgumentException();
        this.slots=slots;this.ttl=ttl;
    }
    public synchronized void expire(long now){transfers.values().removeIf(t->now-t.created>=ttl);}
    public synchronized int pending(){return transfers.size();}
    public synchronized void clear(){transfers.clear();}
    /** Null means incomplete or rejected; completed bytes are returned exactly once per assembly. */
    public synchronized byte[] add(String sender,String route,String id,String name,int index,int total,byte[] data,long now){
        expire(now);
        if(sender==null||!sender.matches("X_[0-9a-f]{32}")||route==null||route.length()>128||route.indexOf(0)>=0
            ||id==null||!ID.matcher(id).matches()||total<1||total>MAX_CHUNKS||index<0||index>=total
            ||data==null||data.length<1||data.length>CHUNK||(index<total-1&&data.length!=CHUNK))return null;
        try{WireGuard.safeFilename(name);}catch(IllegalArgumentException ex){return null;}
        String key=sender+String.valueOf((char)0)+route+String.valueOf((char)0)+id;
        Transfer t=transfers.get(key);
        if(t==null){if(transfers.size()>=slots)return null;t=new Transfer(now,total,name);transfers.put(key,t);}
        if(t.total!=total||!t.name.equals(name)){transfers.remove(key);return null;}
        if(t.chunks[index]!=null){
            if(!Arrays.equals(t.chunks[index],data)) transfers.remove(key);
            return null;
        }
        t.chunks[index]=data.clone();t.received++;t.bytes+=data.length;
        if(t.received!=total)return null;
        byte[] result=new byte[t.bytes];int offset=0;
        for(byte[] b:t.chunks){System.arraycopy(b,0,result,offset,b.length);offset+=b.length;}
        transfers.remove(key);return result;
    }
}
