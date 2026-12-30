package com.chemscanner.omniscient.transport;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
/** Explicit local radios only; candidate availability is not delivery. */
public final class OmniRoutePlan {
    private OmniRoutePlan() {}
    public enum Link { WIFI_DIRECT, BLE, WIFI_AWARE }
    public static List<Link> candidates(boolean wifiAllowed, boolean wifiReady, boolean bleAllowed, boolean blePeer, boolean preferBle) {
        ArrayList<Link> r=new ArrayList<>(2);
        if(wifiAllowed&&wifiReady)r.add(Link.WIFI_DIRECT);
        if(bleAllowed&&blePeer)r.add(Link.BLE);
        if(preferBle&&r.size()==2)Collections.swap(r,0,1);
        return Collections.unmodifiableList(r);
    }
    public static List<Link> candidates(boolean wifiAllowed, boolean wifiReady, boolean bleAllowed, boolean blePeer, boolean preferBle, boolean awareAllowed, boolean awarePeer) {
        ArrayList<Link> r=new ArrayList<>(candidates(wifiAllowed,wifiReady,bleAllowed,blePeer,preferBle));
        if(awareAllowed&&awarePeer)r.add(Link.WIFI_AWARE);
        return Collections.unmodifiableList(r);
    }
    public static String nextPeer(List<String> discovered,String last) {
        ArrayList<String> ids=new ArrayList<>();
        for(String id:discovered)if(id!=null&&!id.isEmpty()&&!ids.contains(id))ids.add(id);
        if(ids.isEmpty())return null;
        Collections.sort(ids);
        return ids.get((ids.indexOf(last)+1)%ids.size());
    }
}
