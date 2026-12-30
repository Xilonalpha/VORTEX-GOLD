package com.chemscanner.omniscient.transport

import android.content.Context
import android.util.Base64
import com.chemscanner.omniscient.security.*
import org.bouncycastle.pqc.crypto.mlkem.*
import org.json.JSONArray
import org.json.JSONObject

/** Keystore-sealed local journal. Relay nodes store ciphertext only; endpoint text is sealed at rest. */
class RelayLocalStore(context:Context,secret:String,now:Long){
    private val storage=SecretStore(context)
    val room=RelayPacket.room(secret)
    private val marker=Base64.encodeToString(room,Base64.NO_WRAP)
    private fun encode(b:ByteArray)=Base64.encodeToString(b,Base64.NO_WRAP)
    private fun decode(s:String)=Base64.decode(s,Base64.NO_WRAP)
    val key:MLKEMPrivateKeyParameters
    init{
        val saved=storage.getStrict("r075_endpoint_kem")
        key=if(saved!=null)MLKEMPrivateKeyParameters(MLKEMParameters.ml_kem_1024,decode(saved))
        else (IndividualRatchet.generate().getPrivate() as MLKEMPrivateKeyParameters).also{
            storage.put("r075_endpoint_kem",encode(it.encoded))
        }
    }
    private fun restore(now:Long):List<RelayLedger.Entry>{
        val saved=storage.getStrict("r075_local_journal")?:return emptyList()
        val obj=JSONObject(saved)
        if(obj.getString("room")!=marker)return emptyList()
        val rows=obj.getJSONArray("records")
        require(rows.length()<=RelayLedger.MAX)
        return (0 until rows.length()).mapNotNull{ index->
            val row=rows.getJSONObject(index)
            if(!RelayPacket.fresh(row.getLong("created"),now))null
            else {
                val packet=RelayPacket.parse(decode(row.getString("packet")),room,now)
                require(packet.created==row.getLong("created"))
                RelayLedger.Entry(packet,row.getString("text"),row.getInt("attempts"),row.getLong("next"),row.getBoolean("delivered"))
            }
        }
    }
    val ledger=RelayLedger(restore(now)){ records ->
        val rows=JSONArray()
        for(e in records)rows.put(JSONObject().put("created",e.packet.created).put("packet",encode(e.packet.encoded()))
            .put("text",e.text).put("attempts",e.attempts).put("next",e.next).put("delivered",e.delivered))
        storage.put("r075_local_journal",JSONObject().put("room",marker).put("records",rows).toString())
    }
    fun matches(secret:String)=java.security.MessageDigest.isEqual(room,RelayPacket.room(secret))
}
