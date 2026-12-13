package com.admoss.reelio.share

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.net.wifi.SoftApConfiguration
import android.net.wifi.WifiConfiguration
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** المحتوى اللي بيتحط في الـ QR: بيانات الهوت سبوت (اختياري) + المنفذ + الكود */
class SharePayload(
    val ssid: String?,
    val pass: String?,
    val wpa3: Boolean,
    val ip: String?,
    val port: Int,
    val code: String
) {
    fun encode(): String {
        val b = Uri.Builder().scheme("reelio").authority("s")
        if (ssid != null) b.appendQueryParameter("n", ssid)
        if (pass != null) b.appendQueryParameter("w", pass)
        if (wpa3) b.appendQueryParameter("k", "3")
        if (!ip.isNullOrEmpty()) b.appendQueryParameter("i", ip)
        b.appendQueryParameter("p", port.toString())
        b.appendQueryParameter("c", code)
        return b.build().toString()
    }

    companion object {
        fun parse(text: String): SharePayload? {
            val u = try { Uri.parse(text.trim()) } catch (e: Exception) { return null }
            if (u.scheme != "reelio" || u.host != "s") return null
            val port = u.getQueryParameter("p")?.toIntOrNull() ?: return null
            val code = u.getQueryParameter("c") ?: return null
            return SharePayload(
                u.getQueryParameter("n"), u.getQueryParameter("w"), u.getQueryParameter("k") == "3",
                u.getQueryParameter("i"), port, code
            )
        }
    }
}

object Perms {
    fun wifiPermissions(): Array<String> =
        if (Build.VERSION.SDK_INT >= 33) arrayOf(Manifest.permission.NEARBY_WIFI_DEVICES)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)

    fun wifiGranted(ctx: Context): Boolean =
        wifiPermissions().all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }

    /** أندرويد 12 وأقل بيطلب إن خدمة الموقع تكون شغالة عشان الهوت سبوت */
    fun locationOk(ctx: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 33) true
        else LocationManagerCompat.isLocationEnabled(ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager)
    } catch (e: Exception) {
        true
    }
}

class HotspotInfo(val ssid: String, val pass: String, val wpa3: Boolean)

/** هوت سبوت محلي مؤقت من غير نت (LocalOnlyHotspot): بيتقفل لما نخلص */
class LocalHotspot(private val ctx: Context) {
    private var reservation: WifiManager.LocalOnlyHotspotReservation? = null

    fun stop() {
        try { reservation?.close() } catch (e: Exception) { }
        reservation = null
    }

    @Suppress("DEPRECATION")
    private fun credentials(res: WifiManager.LocalOnlyHotspotReservation): HotspotInfo? {
        if (Build.VERSION.SDK_INT >= 30) {
            val c = res.softApConfiguration
            val ssid = c.ssid ?: return null
            val pass = c.passphrase ?: return null
            return HotspotInfo(ssid.trim('"'), pass, c.securityType == SoftApConfiguration.SECURITY_TYPE_WPA3_SAE)
        }
        val c = res.wifiConfiguration ?: return null
        val ssid = c.SSID?.trim('"') ?: return null
        val pass = c.preSharedKey?.trim('"') ?: return null
        return HotspotInfo(ssid, pass, false)
    }

    private fun reasonText(r: Int) = when (r) {
        1 -> "مفيش قناة واي فاي متاحة للهوت سبوت"
        3 -> "التليفون مش قادر يشغّل الهوت سبوت دلوقتي (فيه وضع تاني شغال)"
        4 -> "الهوت سبوت ممنوع على التليفون ده"
        else -> "معرفتش أشغّل الهوت سبوت"
    }

    @SuppressLint("MissingPermission")
    suspend fun start(): HotspotInfo = suspendCancellableCoroutine { cont ->
        if (Build.VERSION.SDK_INT < 26) {
            cont.resumeWithException(ShareException("الهوت سبوت المباشر محتاج أندرويد 8 أو أحدث"))
            return@suspendCancellableCoroutine
        }
        stop()
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        try {
            wm.startLocalOnlyHotspot(object : WifiManager.LocalOnlyHotspotCallback() {
                override fun onStarted(res: WifiManager.LocalOnlyHotspotReservation) {
                    if (!cont.isActive) {
                        try { res.close() } catch (e: Exception) { }
                        return
                    }
                    reservation = res
                    val info = credentials(res)
                    if (info == null) {
                        stop()
                        cont.resumeWithException(ShareException("معرفتش أقرا بيانات الهوت سبوت"))
                    } else {
                        cont.resume(info)
                    }
                }

                override fun onFailed(reason: Int) {
                    if (cont.isActive) cont.resumeWithException(ShareException(reasonText(reason)))
                }
            }, Handler(Looper.getMainLooper()))
        } catch (e: SecurityException) {
            cont.resumeWithException(ShareException("مفيش صلاحية لتشغيل الهوت سبوت"))
        } catch (e: IllegalStateException) {
            cont.resumeWithException(ShareException("اقفل الهوت سبوت أو التيذرينج العادي وجرب تاني"))
        }
        cont.invokeOnCancellation { stop() }
    }
}

class Joined(val network: Network?, val gateway: String?, val cleanup: () -> Unit)

/** المستقبل: يتوصل بهوت سبوت المُرسل (من غير نت) ويرجّع الشبكة وعنوان المُرسل */
object WifiJoin {
    suspend fun join(ctx: Context, ssid: String, pass: String, wpa3: Boolean): Joined =
        if (Build.VERSION.SDK_INT >= 29) joinModern(ctx.applicationContext, ssid, pass, wpa3)
        else joinLegacy(ctx.applicationContext, ssid, pass)

    private suspend fun joinModern(ctx: Context, ssid: String, pass: String, wpa3: Boolean): Joined =
        suspendCancellableCoroutine { cont ->
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val spec = WifiNetworkSpecifier.Builder().setSsid(ssid).apply {
                if (wpa3) setWpa3Passphrase(pass) else setWpa2Passphrase(pass)
            }.build()
            val req = NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(spec)
                .build()
            val handler = Handler(Looper.getMainLooper())
            var net: Network? = null
            var finished = false
            var cb: ConnectivityManager.NetworkCallback? = null

            fun finish(gw: String?) {
                if (finished) return
                finished = true
                cont.resume(Joined(net, gw) { try { cb?.let { cm.unregisterNetworkCallback(it) } } catch (e: Exception) { } })
            }

            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    net = network
                    handler.postDelayed({ finish(null) }, 6000)
                }

                override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                    val gw = lp.routes.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway?.hostAddress
                    if (gw != null) finish(gw)
                }

                override fun onUnavailable() {
                    if (!finished) {
                        finished = true
                        cont.resumeWithException(ShareException("معرفتش أتوصل بشبكة المُرسل. تأكد إنك وافقت على رسالة النظام."))
                    }
                }
            }
            cb = callback
            try {
                cm.requestNetwork(req, callback, 30000)
            } catch (e: SecurityException) {
                finished = true
                cont.resumeWithException(ShareException("مفيش صلاحية للتوصيل بالواي فاي. اسمح بصلاحية الموقع/الأجهزة القريبة."))
            }
            cont.invokeOnCancellation { try { cm.unregisterNetworkCallback(callback) } catch (e: Exception) { } }
        }

    @Suppress("DEPRECATION")
    private suspend fun joinLegacy(ctx: Context, ssid: String, pass: String): Joined = withContext(Dispatchers.IO) {
        val wm = ctx.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val conf = WifiConfiguration().apply {
            SSID = "\"$ssid\""
            preSharedKey = "\"$pass\""
            allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK)
        }
        val id = wm.addNetwork(conf)
        if (id == -1) throw ShareException("التليفون مارضيش يضيف شبكة المُرسل")
        wm.disconnect()
        wm.enableNetwork(id, true)
        wm.reconnect()
        var gw: String? = null
        var tries = 0
        while (tries < 60) {
            val info = wm.connectionInfo
            if (info != null && info.ssid == "\"$ssid\"" && info.ipAddress != 0) {
                val g = wm.dhcpInfo?.gateway ?: 0
                if (g != 0) {
                    gw = "${g and 0xff}.${(g shr 8) and 0xff}.${(g shr 16) and 0xff}.${(g shr 24) and 0xff}"
                    break
                }
            }
            delay(500)
            tries++
        }
        if (gw == null) {
            try { wm.removeNetwork(id) } catch (e: Exception) { }
            throw ShareException("معرفتش أتوصل بشبكة المُرسل")
        }
        Joined(null, gw) {
            try { wm.removeNetwork(id) } catch (e: Exception) { }
            try { wm.reconnect() } catch (e: Exception) { }
        }
    }
}
