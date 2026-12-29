package com.chemscanner.omniscient.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.chemscanner.omniscient.marrow.services.LiFiService
import com.chemscanner.omniscient.optical.OpticalFrames
import com.chemscanner.omniscient.optical.OpticalQrCodec
import com.google.zxing.BarcodeFormat
import com.google.zxing.ResultPoint
import com.google.zxing.DecodeHintType
import com.journeyapps.barcodescanner.BarcodeCallback
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.BarcodeResult
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.journeyapps.barcodescanner.DefaultDecoderFactory
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@AndroidEntryPoint
class OpticalTransferActivity : ComponentActivity() {
    @Inject lateinit var optical: LiFiService
    private val receiver = OpticalFrames.Receiver()
    private val handler = Handler(Looper.getMainLooper())
    private var scanner: DecoratedBarcodeView? = null
    private var image: ImageView? = null
    private lateinit var status: TextView
    private var send: LiFiService.Transfer? = null
    private var page = 0
    private var automatic = true
    private var renderJob: Job? = null
    private var resumed = false
    private var received = false
    private var scanReceipt = false
    private var receipt: String? = null
    private var receiverGeneration = 0
    private var receiptButton: Button? = null
    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && resumed && !received) scanner?.resume()
        else if (!granted) status.text = "Camera permission denied"
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!resumed) return
            val transfer = send ?: return
            if (transfer.confirmed) {
                status.text = "Shared-key receipt verified"
                image?.setImageDrawable(null)
                return
            }
            if (!optical.isLinkActive.value || optical.outgoing.value !== transfer || SystemClock.elapsedRealtime() >= transfer.deadlineElapsed) {
                status.text = "Transfer expired or cancelled"
                image?.setImageDrawable(null)
                optical.clearOutgoing()
                return
            }
            if (renderJob?.isActive == true) {
                handler.postDelayed(this, 200)
                return
            }
            if (automatic) {
                page = (page + 1) % transfer.frames.size
                showPage()
            }
            val interval = ((OpticalFrames.TIMEOUT_MS - 20_000L) / transfer.frames.size).coerceIn(600L, 1300L)
            handler.postDelayed(this, interval)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (!optical.isLinkActive.value) { finish(); return }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(16, 24, 16, 24)
            setBackgroundColor(Color.BLACK)
        }
        status = TextView(this).apply { setTextColor(Color.WHITE); textSize = 17f; gravity = Gravity.CENTER }
        root.addView(status)
        fun button(label: String, action: () -> Unit): Button =
            Button(this).apply { text = label; setOnClickListener { action() }; root.addView(this) }

        scanReceipt = intent.getBooleanExtra("scanReceipt", false)
        val displayReceipt = intent.getStringExtra("displayReceipt")
        if (displayReceipt != null) {
            status.text = "Show this receipt to the sender's camera"
            image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.WHITE) }
            root.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
            image?.setImageBitmap(BarcodeEncoder().encodeBitmap(displayReceipt, BarcodeFormat.QR_CODE, 600, 600))
            button("Close receipt") { finish() }
        } else if (intent.getBooleanExtra("send", false)) {
            send = optical.outgoing.value
            if (send == null) { finish(); return }
            image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER; setBackgroundColor(Color.WHITE) }
            root.addView(image, LinearLayout.LayoutParams(-1, 0, 1f))
            button("Pause / resume auto pages") { automatic = !automatic; showPage() }
            button("Previous page") { automatic = false; page = (page + send!!.frames.size - 1) % send!!.frames.size; showPage() }
            button("Next page") { automatic = false; page = (page + 1) % send!!.frames.size; showPage() }
            button("Scan receipt from receiver") {
                if (optical.outgoing.value === send && send?.confirmed == false)
                    startActivity(android.content.Intent(this, OpticalTransferActivity::class.java).putExtra("scanReceipt", true))
            }
            button("Close / cancel transmission") { optical.clearOutgoing(); finish() }
        } else {
            if (!packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
                status.text = "No camera available on this device"
                button("Close") { finish() }
                setContentView(root)
                return
            }
            status.text = if (scanReceipt) "Scan shared-key receipt" else "Scan VORTEX optical pages (0 received)"
            scanner = DecoratedBarcodeView(this).apply {
                barcodeView.decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE), mapOf(DecodeHintType.TRY_HARDER to true), null, 0)
                setStatusText("Point camera toward the other phone")
                decodeContinuous(object : BarcodeCallback {
                    override fun barcodeResult(result: BarcodeResult) {
                        if (received || !resumed || !optical.isLinkActive.value) return
                        if (scanReceipt) {
                            if (optical.confirmReceipt(result.text)) {
                                received = true
                                status.text = "Receipt verified for the encrypted envelope"
                                scanner?.pause()
                            } else status.text = "Receipt invalid, expired or for another message"
                            return
                        }
                        try {
                            val envelope = receiver.accept(result.text, SystemClock.elapsedRealtime())
                            status.text = "Pages: ${receiver.received()}/${receiver.total()} · ${receiver.id()?.take(12)}"
                            if (envelope != null) {
                                received = true
                                status.text = "All pages reconstructed. Verifying PQ signature and shared key..."
                                scanner?.pause()
                                val transferId = receiver.id()
                                val generation = receiverGeneration
                                optical.receiveEnvelope(envelope) { verifiedReceipt ->
                                    runOnUiThread {
                                        if (!isDestroyed && received && receiver.id() == transferId && receiverGeneration == generation) {
                                            receipt = verifiedReceipt
                                            receiptButton?.isEnabled = verifiedReceipt != null
                                            status.text = if (verifiedReceipt != null) "Message authenticated and accepted into chat · ${transferId?.take(12)}"
                                                else "Message rejected (key, expiry, replay, invalid signature or busy mesh). Check key and retry with a new message."
                                        }
                                    }
                                }
                            }
                        } catch (_: IllegalArgumentException) {
                            status.text = "Invalid or different frame · ${receiver.received()}/${receiver.total()} (reset if changing sender)"
                        }
                    }
                    override fun possibleResultPoints(resultPoints: List<ResultPoint>) = Unit
                })
            }
            root.addView(scanner, LinearLayout.LayoutParams(-1, 0, 1f))
            if (!scanReceipt) receiptButton = button("Show receipt to sender") {
                receipt?.let { startActivity(android.content.Intent(this, OpticalTransferActivity::class.java).putExtra("displayReceipt", it)) }
            }.apply { isEnabled = false }
            button("Reset receiver") {
                receiverGeneration++; receiver.reset(); received = false; receipt = null; receiptButton?.isEnabled = false; status.text = "Ready to scan"
                if (resumed && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanner?.resume()
            }
            button("Close scanner") { finish() }
        }
        setContentView(root)
        if (scanner != null && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            cameraPermission.launch(Manifest.permission.CAMERA)
    }

    private fun showPage() {
        val transfer = send ?: return
        if (transfer.confirmed) { image?.setImageDrawable(null); status.text = "Shared-key receipt verified"; return }
        if (!optical.isLinkActive.value || optical.outgoing.value !== transfer || SystemClock.elapsedRealtime() >= transfer.deadlineElapsed) {
            image?.setImageDrawable(null); status.text = "Transfer expired or cancelled"; return
        }
        renderJob?.cancel()
        val requestedPage = page
        image?.setImageDrawable(null)
        status.text = "Preparing page ${requestedPage + 1}/${transfer.frames.size}"
        renderJob = lifecycleScope.launch {
            try {
                val bitmap = withContext(Dispatchers.Default) {
                    BarcodeEncoder().createBitmap(OpticalQrCodec.encode(transfer.frames[requestedPage]))
                }
                if (!resumed || requestedPage != page || optical.outgoing.value !== transfer ||
                    !optical.isLinkActive.value || transfer.confirmed ||
                    SystemClock.elapsedRealtime() >= transfer.deadlineElapsed) return@launch
                image?.setImageBitmap(bitmap)
                (image?.drawable as? BitmapDrawable)?.isFilterBitmap = false
                status.text = "Page ${requestedPage + 1}/${transfer.frames.size} · ${if (automatic) "auto" else "paused"} · awaiting receiver"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                image?.setImageDrawable(null)
                status.text = "QR generation failed — retry this page"
                automatic = false
            }
        }
    }
    override fun onResume() {
        super.onResume(); resumed = true
        if (scanner != null && !received && ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanner?.resume()
        if (send != null) { showPage(); handler.postDelayed(tick, 1300) }
    }
    override fun onPause() {
        resumed = false; renderJob?.cancel(); image?.takeIf { send != null }?.setImageDrawable(null); handler.removeCallbacks(tick); scanner?.pause(); super.onPause()
    }
    override fun onDestroy() {
        handler.removeCallbacks(tick)
        if (isFinishing && send != null) optical.clearOutgoing()
        super.onDestroy()
    }
}



