package com.chemscanner.omniscient.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
import com.chemscanner.omniscient.marrow.services.ShadowMeshService
import com.chemscanner.omniscient.security.ContactTrust
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class ContactTrustActivity : ComponentActivity() {
    @Inject lateinit var mesh: ShadowMeshService
    private lateinit var root: LinearLayout
    private val scanner = registerForActivityResult(ScanContract()) { result ->
        result.contents?.let { confirm(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        setContentView(ScrollView(this).apply { addView(root) })
        render()
    }

    private fun line(value: String) {
        root.addView(TextView(this).apply { text = value; textSize = 16f; setPadding(0,8,0,8) })
    }

    private fun action(label: String, click: () -> Unit) {
        root.addView(Button(this).apply { text = label; setOnClickListener { click() } })
    }

    private fun change(block: () -> ContactTrust) {
        runCatching { block() }.onFailure {
            Toast.makeText(this, "Trust change rejected. Existing state retained or unavailable.", Toast.LENGTH_LONG).show()
        }
        render()
    }

    private fun render() {
        root.removeAllViews()
        line("VORTEX · Identity and verified contacts")
        val own = runCatching { mesh.identityCard() }.getOrNull()
        if (own == null) line("Local identity unavailable") else {
            line("Your public identity fingerprint (SHA-256):")
            line(ContactTrust.parseCard(own).chunked(8).joinToString(" "))
            runCatching { BarcodeEncoder().encodeBitmap(own, BarcodeFormat.QR_CODE, 600, 600) }
                .onSuccess { bitmap ->
                    root.addView(ImageView(this).apply {
                        setImageBitmap(bitmap); adjustViewBounds = true; maxHeight = 600
                        contentDescription = "Public identity QR"
                    })
                }.onFailure { line("QR unavailable; compare the fingerprint manually.") }
        }
        line("Verify in person or through an independently authenticated channel. A QR alone does not prove who owns a key.")
        val trust = runCatching { mesh.contactTrust() }.getOrNull()
        if (trust == null) {
            line("Trust storage unavailable. Incoming signed packets are rejected until storage is restored.")
            return
        }
        line(if (trust.strict()) "Incoming: verified keys only" else "Incoming: compatibility mode · unknown signed keys accepted")
        action(if (trust.strict()) "Allow unknown signed peers" else "Accept only verified peers") {
            val enable = !trust.strict()
            AlertDialog.Builder(this).setTitle("Change incoming trust policy?")
                .setMessage(if (enable) "Unpinned senders will be rejected across all transports. Outgoing group encryption is unchanged."
                    else "Unknown signed senders with the group key will be accepted again.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply") { _, _ -> change { mesh.setVerifiedOnly(enable) } }.show()
        }
        action("Scan contact QR") {
            scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setPrompt("Scan public VORTEX identity").setBeepEnabled(false).setOrientationLocked(false))
        }
        action("Enter contact fingerprint") {
            val field = EditText(this).apply { hint = "VXID1:… or 64 lowercase hex characters"; isSingleLine = true }
            AlertDialog.Builder(this).setTitle("Contact fingerprint").setView(field)
                .setNegativeButton("Cancel", null).setPositiveButton("Review") { _, _ ->
                    val value = field.text.toString().trim()
                    confirm(if (value.startsWith(ContactTrust.PREFIX)) value else ContactTrust.PREFIX + value)
                }.show()
        }
        line("Pinned contacts: ${trust.contacts().size}")
        for ((id, fp) in trust.contacts()) {
            line("$id\n${fp.chunked(8).joinToString(" ")}")
            action("Private LAN chat · ${id.take(10)}") {
                startActivity(Intent(this, PrivateChatActivity::class.java).putExtra("peer", id))
            }
            action("Remove pin · ${id.take(10)}") {
                AlertDialog.Builder(this).setTitle("Remove verified contact?")
                    .setMessage("In compatibility mode, this key can still send as an unknown peer. In verified-only mode, it will be rejected.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Remove") { _, _ -> change { mesh.removeContact(id) } }.show()
            }
        }
        line("Pinning controls incoming signed identities. Group members still share the encryption key; this is not individual end-to-end encryption.")
    }

    private fun confirm(card: String) {
        val fp = runCatching { ContactTrust.parseCard(card) }.getOrNull()
        if (fp == null || card == runCatching { mesh.identityCard() }.getOrNull()) {
            Toast.makeText(this, "Invalid or own identity card", Toast.LENGTH_LONG).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Verify this contact")
            .setMessage("Compare ALL 64 characters with the contact through a trusted channel:\n\n" +
                fp.chunked(8).joinToString(" ") + "\n\nOnly confirm if they match.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("I compared and verified") { _, _ -> change { mesh.pinContact(card) } }.show()
    }
}

