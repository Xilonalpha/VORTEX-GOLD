package com.chemscanner.omniscient.marrow.services

import android.content.Context
import com.chemscanner.omniscient.marrow.repository.GlobalKnowledgeRepository
import com.chemscanner.omniscient.security.Socks5Probe
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Original external Tor integration, now probes actual local SOCKS5 negotiation.
 * Does not start/stop another app or claim an onion circuit from a status broadcast. */
@Singleton
class TorManager @Inject constructor(@ApplicationContext private val context:Context,
    private val globalKnowledge:GlobalKnowledgeRepository){
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val _isTorReady=MutableStateFlow(false)
    val isTorReady=_isTorReady.asStateFlow()
    private val _detail=MutableStateFlow("Tor route not configured")
    val detail=_detail.asStateFlow()
    private var probe:Job?=null
    fun openTorApp():Boolean=runCatching{
        val intent=context.packageManager.getLaunchIntentForPackage("org.torproject.android") ?:return@runCatching false
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent);true
    }.getOrDefault(false)
    fun startTor(){
        probe?.cancel();_isTorReady.value=false
        probe=scope.launch{
            _detail.value="Checking local SOCKS5 proxy"
            val port=listOf(9050,9150).firstOrNull{Socks5Probe.probe(it,1000)}
            _detail.value=if(port==null)"Tor offline: open optional Orbot, connect, then Check Tor (no manual proxy address)" else
                "Local SOCKS5 responds on $port; Tor circuit/recipient not verified"
            globalKnowledge.logEvent("TOR_CORE",_detail.value,2)
            // Do not mark the Tor route active without an actual verified onion destination.
        }
    }
    fun stopTor(){probe?.cancel();_isTorReady.value=false;_detail.value="Tor route not configured"}
}
