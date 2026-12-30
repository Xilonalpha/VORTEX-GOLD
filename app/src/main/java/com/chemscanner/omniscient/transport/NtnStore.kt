package com.chemscanner.omniscient.transport

import android.content.Context
import com.chemscanner.omniscient.security.SecretStore
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Durable sealed outbox/inbox, no raw room secret saved here. */
class NtnStore(context:Context){
    private val storage=SecretStore(context)
    data class Entry(val id:String,val target:String,val fingerprint:String,val text:String,val created:Long)
    data class Received(val id:String,val sender:String,val target:String,val fingerprint:String,val text:String,val created:Long)
    private fun read(key:String)=JSONArray(storage.getStrict(key)?:"[]")
    private fun write(key:String,list:JSONArray)=storage.put(key,list.toString())
    private fun entries(key:String,now:Long):List<JSONObject>{
        val a=read(key)
        return (0 until a.length()).map{a.getJSONObject(it)}.filter{NtnPolicy.fresh(it.getLong("created"),now)}
    }
    private fun outbox(local:Boolean)=if(local)"omni_local_outbox_v1" else "ntn_outbox_v1"
    private fun queue(now:Long,local:Boolean=false)=entries(outbox(local),now)
    private fun inbox(now:Long)=entries("ntn_inbox_v1",now)
    private fun entry(o:JSONObject)=Entry(o.getString("id"),o.getString("target"),o.getString("fingerprint"),o.getString("text"),o.getLong("created"))
    @Synchronized fun enqueue(target:String,secret:String,text:String,now:Long,local:Boolean=false):Boolean{
        if(text.isBlank()||text.toByteArray(Charsets.UTF_8).size>NtnPolicy.MAX_TEXT||secret.length<16)return false
        val list=queue(now,local)
        if(list.size>=32)return false
        val record=JSONObject().put("id",UUID.randomUUID().toString()).put("target",target)
            .put("fingerprint",NtnWire.topic(target,secret)).put("text",text).put("created",now)
        write(outbox(local),JSONArray(list+record));return true
    }
    @Synchronized fun pending(target:String,secret:String,now:Long,local:Boolean=false):List<Entry>{
        if(secret.length<16)return emptyList()
        val fingerprint=NtnWire.topic(target,secret)
        return queue(now,local).map(::entry).filter{it.target==target&&it.fingerprint==fingerprint}
    }
    @Synchronized fun complete(id:String,now:Long,local:Boolean=false){
        write(outbox(local),JSONArray(queue(now,local).filter{it.getString("id")!=id}))
    }
    /** 0=conflict/full, 1=new durable admission, 2=already durably admitted. */
    @Synchronized fun accept(id:String,sender:String,target:String,secret:String,text:String,now:Long):Int{
        if(runCatching{UUID.fromString(id).toString()==id}.getOrDefault(false).not()||text.isBlank()||
            text.toByteArray(Charsets.UTF_8).size>NtnPolicy.MAX_TEXT||secret.length<16)return 0
        val fingerprint=NtnWire.topic(target,secret)
        val list=inbox(now)
        val old=list.firstOrNull{it.getString("id")==id&&it.getString("sender")==sender}
        if(old!=null)return if(old.getString("target")==target&&old.getString("fingerprint")==fingerprint&&old.getString("text")==text)2 else 0
        if(list.size>=128)return 0
        val record=JSONObject().put("id",id).put("sender",sender).put("target",target).put("fingerprint",fingerprint)
            .put("text",text).put("created",now)
        write("ntn_inbox_v1",JSONArray(list+record));return 1
    }
    @Synchronized fun received(now:Long):List<Received> = inbox(now).map{
        Received(it.getString("id"),it.getString("sender"),it.getString("target"),it.getString("fingerprint"),it.getString("text"),it.getLong("created"))
    }
}
