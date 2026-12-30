package com.chemscanner.omniscient.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities as NC
import android.net.NetworkRequest
import android.os.Build
import android.os.ext.SdkExtensions

/** Capability detection only: never requests privileged modem access. */
object NtnNetwork {
    data class Candidate(val network: Network, val kind:NtnPolicy.Kind, val unmetered:Boolean,
                         val notRoaming:Boolean, val upKbps:Int)
    fun manager(context:Context)=context.getSystemService(ConnectivityManager::class.java)
    fun constraintKnown()=Build.VERSION.SDK_INT>=36 ||
        (Build.VERSION.SDK_INT>=34 && runCatching{SdkExtensions.getExtensionVersion(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)>=16}.getOrDefault(false))
    fun classify(network:Network,c:NC):Candidate {
        val known=constraintKnown()
        val kind=NtnPolicy.classify(c.hasCapability(NC.NET_CAPABILITY_INTERNET) && c.hasCapability(NC.NET_CAPABILITY_NOT_VPN) && !c.hasCapability(NC.NET_CAPABILITY_CAPTIVE_PORTAL),
            Build.VERSION.SDK_INT>=35 && c.hasTransport(NC.TRANSPORT_SATELLITE),
            c.hasTransport(NC.TRANSPORT_CELLULAR),known,
            known && !c.hasCapability(NC.NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED),
            c.hasCapability(NC.NET_CAPABILITY_VALIDATED))
        return Candidate(network,kind,c.hasCapability(NC.NET_CAPABILITY_NOT_METERED),
            c.hasCapability(NC.NET_CAPABILITY_NOT_ROAMING),c.linkUpstreamBandwidthKbps)
    }
    fun snapshot(context:Context):List<Candidate> = runCatching {
        val cm=manager(context) ?: return@runCatching emptyList<Candidate>()
        cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let{classify(n,it)} }
    }.getOrDefault(emptyList())
    fun selected(context:Context,satellite:Boolean,allowCharged:Boolean):Candidate? =
        snapshot(context).filter { NtnPolicy.allowed(it.kind,satellite,it.unmetered,it.notRoaming,allowCharged) }
            .sortedWith(compareBy<Candidate>{if(it.kind==NtnPolicy.Kind.SATELLITE)0 else 1}
                .thenBy{if(it.unmetered && it.notRoaming)0 else 1}).firstOrNull()
    fun request():NetworkRequest=NetworkRequest.Builder().addCapability(NC.NET_CAPABILITY_INTERNET).apply{
        if(constraintKnown())removeCapability(NC.NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED)
    }.build()
    fun diagnostic(context:Context):String {
        val feature=context.packageManager.hasSystemFeature("android.hardware.telephony.satellite")
        val list=snapshot(context)
        return "Satellite hardware flag: "+(if(feature)"present" else "not advertised")+
            " | satellite IP: "+list.count{it.kind==NtnPolicy.Kind.SATELLITE}+
            " | constrained cellular (not proof of NTN): "+list.count{it.kind==NtnPolicy.Kind.CONSTRAINED_CELLULAR}
    }
}
