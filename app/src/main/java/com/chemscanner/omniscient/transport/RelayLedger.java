package com.chemscanner.omniscient.transport;

import com.chemscanner.omniscient.security.RelayPacket;
import java.util.*;

/** Bounded packet journal. Persist the entire staged state before publishing any success. */
public final class RelayLedger {
    public static final int MAX=64, MAX_CARD=16, MAX_DATA=32, MAX_TX=24;
    public static final long RETRY=30000L;
    public static final class Entry {
        public final RelayPacket packet;
        public final String text;
        public final int attempts;
        public final long next;
        public final boolean delivered;
        public Entry(RelayPacket packet,String text,int attempts,long next,boolean delivered){
            if(attempts<0||attempts>MAX_TX||text.length()>RelayPacket.MAX_TEXT)throw new IllegalArgumentException("entry");
            this.packet=packet;this.text=text;this.attempts=attempts;this.next=next;this.delivered=delivered;
        }
        Entry sent(long now){return new Entry(packet,text,attempts+1,now+RETRY,delivered);}
        Entry done(){return new Entry(packet,text,attempts,next,true);}
    }
    public interface Save { void save(List<Entry> records)throws Exception; }
    private List<Entry> records;
    private final Save save;
    public RelayLedger(List<Entry> restored,Save save){
        if(restored.size()>MAX)throw new IllegalArgumentException("quota");
        this.records=new ArrayList<>(restored);this.save=save;
    }
    private List<Entry> live(long now){
        List<Entry> l=new ArrayList<>();for(Entry e:records)if(RelayPacket.fresh(e.packet.created,now))l.add(e);return l;
    }
    private void commit(List<Entry> l)throws Exception{save.save(Collections.unmodifiableList(l));records=new ArrayList<>(l);}
    public synchronized List<Entry> entries(long now){return Collections.unmodifiableList(live(now));}
    public synchronized RelayPacket card(String peer,long now){
        return live(now).stream().map(e->e.packet).filter(p->p.kind==RelayPacket.CARD&&p.from.equals(peer))
            .max(Comparator.comparingLong(p->p.created)).orElse(null);
    }
    public synchronized boolean contains(RelayPacket p,long now)throws Exception{
        for(Entry e:live(now))if(e.packet.id().equals(p.id()))return true;return false;
    }
    /** For a local delivery, DATA and its signed ACK enter one durable transaction. */
    public synchronized boolean admit(RelayPacket p,String text,RelayPacket ack,long now)throws Exception{
        List<Entry> l=live(now);
        if(!RelayPacket.fresh(p.created,now))return false;
        for(Entry e:l)if(e.packet.id().equals(p.id()))return true;
        if(ack!=null&&(!ack.acknowledges(p)||!RelayPacket.fresh(ack.created,now)))return false;
        if(p.kind==RelayPacket.CARD){
            RelayPacket old=card(p.from,now);
            if(old!=null&&old.created>=p.created)return true;
            l.removeIf(e->e.packet.kind==RelayPacket.CARD&&e.packet.from.equals(p.from));
            if(l.stream().filter(e->e.packet.kind==RelayPacket.CARD).count()>=MAX_CARD)return false;
        }
        if(p.kind==RelayPacket.DATA&&l.stream().filter(e->e.packet.kind==RelayPacket.DATA).count()>=MAX_DATA)return false;
        if(l.size()+(ack==null?1:2)>MAX)return false;
        boolean delivered=ack!=null;
        if(p.kind==RelayPacket.DATA){
            for(Entry e:l)if(e.packet.acknowledges(p))delivered=true;
        }
        if(p.kind==RelayPacket.ACK){
            for(int i=0;i<l.size();i++)if(p.acknowledges(l.get(i).packet))l.set(i,l.get(i).done());
        }
        l.add(new Entry(p,text,0,now,delivered));
        if(ack!=null)l.add(new Entry(ack,"",0,now,false));
        commit(l);return true;
    }
    /** Fair oldest-next selection, persist transmission debit before radio attempt.
     * A group transport receipt does not delete a record or mark it delivered. */
    public synchronized RelayPacket next(long now)throws Exception{
        List<Entry> l=live(now);int best=-1;
        for(int i=0;i<l.size();i++){
            Entry e=l.get(i);
            if(e.delivered||e.attempts>=MAX_TX||e.next>now)continue;
            if(best<0||e.next<l.get(best).next)best=i;
        }
        if(best<0)return null;Entry e=l.get(best);l.set(best,e.sent(now));commit(l);return e.packet;
    }
}
