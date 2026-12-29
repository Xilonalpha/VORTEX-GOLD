package com.chemscanner.omniscient.ui

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.chemscanner.omniscient.marrow.services.PrivateChatController
import com.chemscanner.omniscient.security.PrivateLanAddress
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect
import java.net.NetworkInterface
import java.util.Collections
import javax.inject.Inject

@AndroidEntryPoint
class PrivateChatActivity : ComponentActivity() {
    @Inject lateinit var chat: PrivateChatController
    private val token = Any()
    private lateinit var peer: String
    private lateinit var status: TextView
    private lateinit var transcript: TextView
    private lateinit var ip: EditText
    private lateinit var draft: EditText
    private lateinit var connect: Button
    private lateinit var listen: Button
    private lateinit var send: Button
    private lateinit var stop: Button
    private var pendingText: String? = null
    private var pendingWritten = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        peer = intent.getStringExtra("peer") ?: run { finish(); return }
        if (!peer.matches(Regex("X_[0-9a-f]{32}"))) { finish(); return }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        setContentView(ScrollView(this).apply { addView(root) })
        fun line(value: String) = TextView(this).apply {
            text = value; textSize = 16f; setPadding(0, 8, 0, 8); root.addView(this)
        }
        fun action(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label; setOnClickListener { onClick() }; root.addView(this)
        }
        line("Private LAN chat · experimental")
        line("Verified contact: $peer")
        line("Both devices must pin each other's complete fingerprint. On the same LAN or hotspot, one taps Listen and the other enters that device's local IPv4 and taps Connect.")
        val addresses = runCatching {
            Collections.list(NetworkInterface.getNetworkInterfaces()).flatMap { iface ->
                Collections.list(iface.inetAddresses).filter { PrivateLanAddress.allowed(it) }.mapNotNull { it.hostAddress }
            }.distinct().take(8).joinToString(", ")
        }.getOrDefault("")
        line(if (addresses.isBlank()) "Local IPv4 unavailable; check Android Wi-Fi settings."
        else "Candidate local IPv4: $addresses")
        ip = EditText(this).apply { hint = "Peer private IPv4 (e.g. 192.168.1.23)"; isSingleLine = true; isSaveEnabled = false; root.addView(this) }
        listen = action("Listen for this verified contact") { if (!chat.start(token, peer, null)) unavailable() }
        connect = action("Connect to this verified contact") { if (!chat.start(token, peer, ip.text.toString().trim())) unavailable() }
        stop = action("Disconnect") { chat.stop(token) }
        status = line("Not connected")
        line("New ephemeral ML-KEM keys each connection, mutual signatures and separate message-key chains. No group-key fallback. Text only; no offline delivery or read receipt. Idle timeout 120 seconds; reconnect explicitly.")
        transcript = line("")
        transcript.isSaveEnabled = false
        draft = EditText(this).apply {
            hint = "Private message"
            isSaveEnabled = false
            imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            root.addView(this)
        }
        send = action("Send private text") {
            val text = draft.text.toString()
            pendingWritten = chat.state.value.written
            pendingText = text
            if (!chat.send(token, text)) {
                pendingText = null
                Toast.makeText(this, "Not connected, busy, or message exceeds 8192 UTF-8 bytes", Toast.LENGTH_LONG).show()
            }
        }
        lifecycleScope.launch {
            chat.state.collect { state ->
                val idle = state.phase == PrivateChatController.Phase.IDLE
                listen.isEnabled = idle
                connect.isEnabled = idle
                ip.isEnabled = idle
                stop.isEnabled = !idle
                send.isEnabled = state.phase == PrivateChatController.Phase.CONNECTED && !state.busy
                status.text = state.detail
                transcript.text = state.lines.joinToString("\n\n")
                if (state.written > pendingWritten && pendingText != null) {
                    if (draft.text.toString() == pendingText) draft.text.clear()
                    pendingText = null
                } else if (idle) pendingText = null
            }
        }
    }

    private fun unavailable() {
        Toast.makeText(this, "Pin the contact, enable VORTEX mesh, and use a local IPv4. No automatic fallback.", Toast.LENGTH_LONG).show()
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing && ::peer.isInitialized) chat.attach(token)
    }

    override fun onPause() {
        chat.detach(token)
        pendingText = null
        if (::draft.isInitialized) draft.text.clear()
        if (::transcript.isInitialized) transcript.text = ""
        super.onPause()
    }
}
