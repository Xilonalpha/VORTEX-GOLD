package com.chemscanner.omniscient.marrow.services

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Ikev2VpnProfile
import android.net.VpnManager
import android.net.VpnProfileState
import android.os.Build
import androidx.annotation.RequiresApi
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/** Platform-managed real IKEv2/IPsec VPN, independent of the legacy experimental PQ relay.
 * Requires an operator-provided IKEv2 EAP credentials and trusted server CA. */
object PlatformVpnController {
    data class Status(val description: String, val connected: Boolean = false)
    fun supported(context: Context): Boolean = Build.VERSION.SDK_INT >= 30 &&
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_IPSEC_TUNNELS)

    @RequiresApi(30)
    private fun manager(context: Context): VpnManager = context.getSystemService(VpnManager::class.java)
        ?: throw IllegalStateException("VpnManager unavailable")

    @RequiresApi(30)
    fun provision(context: Context, server: String, identity: String, user: String, password: String, caPem: String): Intent? {
        check(supported(context))
        require(server.isNotBlank() && server.length <= 253 && !server.any { it.isWhitespace() || it == '/' })
        require(identity.isNotBlank() && identity.length <= 253 && user.isNotBlank() && user.length <= 253)
        require(password.isNotBlank() && password.length <= 1024 && caPem.length in 1..65536)
        val ca = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(caPem.toByteArray(Charsets.UTF_8))) as X509Certificate
        ca.checkValidity()
        require(ca.basicConstraints >= 0) { "A trusted CA certificate is required" }
        val profile = Ikev2VpnProfile.Builder(server, identity)
            .setAuthUsernamePassword(user, password, ca)
            .setBypassable(false)
            .build()
        return manager(context).provisionVpnProfile(profile)
    }

    @Suppress("DEPRECATION")
    @RequiresApi(30)
    fun start(context: Context) {
        if (Build.VERSION.SDK_INT >= 33) manager(context).startProvisionedVpnProfileSession()
        else manager(context).startProvisionedVpnProfile()
    }

    @RequiresApi(30)
    fun stop(context: Context) { manager(context).stopProvisionedVpnProfile() }

    @RequiresApi(30)
    fun delete(context: Context) { manager(context).deleteProvisionedVpnProfile() }

    fun status(context: Context): Status {
        if (!supported(context)) return Status("IKEv2 not supported on this device")
        if (Build.VERSION.SDK_INT < 33) return Status("Android 11/12: verify connection in system VPN settings")
        return try {
            when (manager(context).provisionedVpnProfileState?.state) {
                VpnProfileState.STATE_CONNECTED -> Status("Android reports IKEv2 connected", true)
                VpnProfileState.STATE_CONNECTING -> Status("Android reports connecting")
                VpnProfileState.STATE_FAILED -> Status("Android reports VPN failed")
                else -> Status("IKEv2 disconnected or no profile")
            }
        } catch (_: Exception) { Status("Unable to read VPN status") }
    }
}
