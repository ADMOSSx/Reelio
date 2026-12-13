package com.admoss.reelio.ui

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.admoss.reelio.data.Episode
import com.admoss.reelio.data.HistoryEntry
import com.admoss.reelio.data.Media
import com.admoss.reelio.data.VM
import com.admoss.reelio.share.HotspotInfo
import com.admoss.reelio.share.Joined
import com.admoss.reelio.share.LocalHotspot
import com.admoss.reelio.share.Net
import com.admoss.reelio.share.Perms
import com.admoss.reelio.share.SharePayload
import com.admoss.reelio.share.ShareException
import com.admoss.reelio.share.WifiJoin
import com.admoss.reelio.share.ReceiveSession
import com.admoss.reelio.share.SendSession
import com.admoss.reelio.share.ShareBundle
import com.admoss.reelio.share.ShareProgress
import android.net.Network
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCodeScanner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/** يسيب الشاشة شغالة ويمنع الواي فاي من النوم أثناء النقل */
@Composable
fun KeepAwake(active: Boolean = true) {
    val ctx = LocalContext.current
    DisposableEffect(active) {
        if (!active) return@DisposableEffect onDispose { }
        val act = ctx as? Activity
        act?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "reelio:share")
        try { wl.acquire(4 * 60 * 60 * 1000L) } catch (e: Exception) { }
        @Suppress("DEPRECATION")
        val wfl = try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val mode = if (Build.VERSION.SDK_INT >= 29) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF
            wm.createWifiLock(mode, "reelio:share").also { it.acquire() }
        } catch (e: Exception) {
            null
        }
        onDispose {
            act?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            try { if (wl.isHeld) wl.release() } catch (e: Exception) { }
            try { if (wfl != null && wfl.isHeld) wfl.release() } catch (e: Exception) { }
        }
    }
}

private fun speedText(bps: Long): String =
    if (bps <= 0) "" else String.format(Locale.US, "%.1f MB/s", bps / 1048576.0)

@Composable
private fun ProgressBlock(p: ShareProgress) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (p.status.isNotEmpty()) Text(p.status, fontWeight = FontWeight.SemiBold)
        if (p.total > 0 && p.done > 0) {
            LinearProgressIndicator(
                progress = { (p.done.toFloat() / p.total).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(6.dp), color = Green1
            )
            Text("${fmtSize(p.done)} / ${fmtSize(p.total)}   ${speedText(p.speed)}", color = TextDim, fontSize = 12.sp)
            if (p.file.isNotEmpty()) Text(p.file, color = TextDim, fontSize = 11.sp, maxLines = 1)
        }
        p.error?.let { Text(it, color = Color(0xFFFF6B6B), fontWeight = FontWeight.SemiBold) }
        p.detail?.let { Text(it, color = TextDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
    }
}

/** مشاركة عمل واحد من صفحة تفاصيله: اختيار الحلقات (للمسلسلات) ثم الإرسال */
@Composable
fun ShareSendDialog(vm: VM, media: Media, eps: List<Episode>, onClose: () -> Unit) {
    val base = remember(media.folderUri) { File(Uri.parse(media.folderUri ?: "").path ?: "") }
    val selected = remember { mutableStateListOf<Long>().apply { addAll(eps.map { it.id }) } }
    var started by remember { mutableStateOf(!media.isSeries) }

    if (!started) {
        val seasons = remember(eps) { eps.groupBy { it.season }.toSortedMap().entries.toList() }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("اختار الحلقات اللي هتتشارك") },
            text = {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    seasons.forEach { (s, list) ->
                        item(key = "s$s") {
                            val all = list.all { selected.contains(it.id) }
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (all) selected.removeAll(list.map { it.id }.toSet())
                                    else list.forEach { if (!selected.contains(it.id)) selected.add(it.id) }
                                }.padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = all, onCheckedChange = null)
                                Text("  الموسم $s (${list.size})", fontWeight = FontWeight.Bold)
                            }
                        }
                        items(list, key = { it.id }) { e ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (selected.contains(e.id)) selected.remove(e.id) else selected.add(e.id)
                                }.padding(start = 24.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = selected.contains(e.id), onCheckedChange = null)
                                Text("  ${e.number}. ${e.name}", maxLines = 1)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(enabled = selected.isNotEmpty(), onClick = { started = true }) { Text("ابدأ المشاركة") } },
            dismissButton = { TextButton(onClick = onClose) { Text("إلغاء") } }
        )
    } else {
        val bundle = remember { ShareBundle(listOf(Net.buildShareItem(media, base, eps.filter { selected.contains(it.id) }))) }
        SendPanel(vm, bundle, onClose)
    }
}

private enum class SendMode { HOTSPOT, LAN }

/** شاشة الإرسال: QR (أوفلاين) + هوت سبوت مباشر أو نفس الشبكة */
@Composable
fun SendPanel(vm: VM, bundle: ShareBundle, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val code = remember { Net.newCode() }
    val session = remember { SendSession(bundle, code) }
    val hotspot = remember { LocalHotspot(ctx) }
    var port by remember { mutableIntStateOf(0) }
    var prog by remember { mutableStateOf(ShareProgress("بيجهز...", needPeer = true)) }
    var mode by remember { mutableStateOf(if (Build.VERSION.SDK_INT >= 26) SendMode.HOTSPOT else SendMode.LAN) }
    var payload by remember { mutableStateOf<SharePayload?>(null) }
    var info by remember { mutableStateOf<HotspotInfo?>(null) }
    var setupMsg by remember { mutableStateOf<String?>(null) }
    var permTick by remember { mutableIntStateOf(0) }
    var asked by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    val wifi = remember { Net.wifiInfo(ctx) }
    KeepAwake()
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permTick++ }

    LaunchedEffect(Unit) {
        try {
            port = withContext(Dispatchers.IO) { session.open() }
        } catch (e: Exception) {
            prog = ShareProgress(error = "معرفتش أفتح الاتصال", detail = "${e.javaClass.simpleName}: ${e.message}")
            return@LaunchedEffect
        }
        session.run { prog = it }
    }
    LaunchedEffect(prog.finished) {
        if (prog.finished) vm.addHistory(HistoryEntry(true, bundle.title, bundle.totalBytes, System.currentTimeMillis()))
    }
    LaunchedEffect(mode, port, permTick) {
        if (port == 0) return@LaunchedEffect
        payload = null
        info = null
        setupMsg = null
        if (mode == SendMode.LAN) {
            hotspot.stop()
            val ip = Net.localAddresses().firstOrNull()
            if (ip == null) setupMsg = "مفيش شبكة واي فاي. وصّل بشبكة أو اختار «هوت سبوت مباشر»."
            else payload = SharePayload(null, null, false, ip, port, code)
            return@LaunchedEffect
        }
        if (!Perms.wifiGranted(ctx)) {
            setupMsg = "محتاج صلاحية الأجهزة القريبة / الموقع عشان أشغّل الهوت سبوت."
            if (!asked) {
                asked = true
                permLauncher.launch(Perms.wifiPermissions())
            }
            return@LaunchedEffect
        }
        if (!Perms.locationOk(ctx)) {
            setupMsg = "فعّل خدمة الموقع (Location) من إعدادات التليفون وارجع."
            return@LaunchedEffect
        }
        setupMsg = "بيشغّل هوت سبوت Reelio..."
        try {
            val before = Net.localAddresses().toSet()
            val hs = withTimeoutOrNull(20000) { hotspot.start() } ?: throw ShareException("الهوت سبوت اتأخر. جرب تاني.")
            var ip: String? = null
            repeat(10) {
                if (ip == null) {
                    delay(300)
                    ip = (Net.localAddresses().toSet() - before).firstOrNull()
                }
            }
            info = hs
            payload = SharePayload(hs.ssid, hs.pass, hs.wpa3, ip, port, code)
            setupMsg = null
        } catch (e: ShareException) {
            setupMsg = e.message
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setupMsg = "معرفتش أشغّل الهوت سبوت: ${e.message}"
        }
    }
    DisposableEffect(Unit) { onDispose { session.close(); hotspot.stop() } }

    AlertDialog(
        onDismissRequest = {},
        title = { Text("مشاركة: ${bundle.title}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (prog.needPeer) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (Build.VERSION.SDK_INT >= 26) Chip("هوت سبوت مباشر", mode == SendMode.HOTSPOT) { mode = SendMode.HOTSPOT }
                        Chip("نفس الشبكة", mode == SendMode.LAN) { mode = SendMode.LAN }
                    }
                    val p = payload
                    if (p != null) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { QrCode(p.encode()) }
                        Text("على التليفون التاني: «المشاركة» ← «استقبال» ← «مسح QR»", fontSize = 13.sp)
                        Text(
                            if (mode == SendMode.HOTSPOT) "من غير نت ولا راوتر: التليفون التاني هيتوصل بالهوت سبوت تلقائي (وافق على رسالة النظام لو ظهرت)."
                            else "التليفونين لازم على نفس شبكة الواي فاي.",
                            color = TextDim, fontSize = 11.sp
                        )
                        TextButton(onClick = { showManual = !showManual }) { Text(if (showManual) "إخفاء البيانات اليدوية" else "بيانات يدوية") }
                        if (showManual) {
                            info?.let {
                                Text("الشبكة: ${it.ssid}", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                                Text("الباسورد: ${it.pass}", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            }
                            p.ip?.let { Text("$it:$port", fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Green1) }
                            Text("الكود: " + code.chunked(5).joinToString("  "), fontFamily = FontFamily.Monospace, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        setupMsg?.let { Text(it, color = TextDim) }
                        if (setupMsg != null && (setupMsg!!.startsWith("بيشغّل") )) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Green1)
                    }
                }
                ProgressBlock(prog)
                Text("${bundle.fileCount} ملف • ${fmtSize(bundle.totalBytes)}", color = TextDim, fontSize = 12.sp)
                if (mode == SendMode.LAN) wifi?.let { Text(it, color = TextDim, fontSize = 11.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(if (prog.finished || prog.error != null) "تم" else "إلغاء") }
        }
    )
}

/** استقبال: مسح QR (أوفلاين) أو إدخال العنوان والكود يدوي */
@Composable
fun ShareReceiveDialog(vm: VM, onClose: () -> Unit, onDone: (List<Long>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var addr by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var prog by remember { mutableStateOf<ShareProgress?>(null) }
    val sessionRef = remember { arrayOfNulls<ReceiveSession>(1) }
    val joinedRef = remember { arrayOfNulls<Joined>(1) }
    val jobRef = remember { arrayOfNulls<Job>(1) }
    val wifi = remember { Net.wifiInfo(ctx) }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }
    KeepAwake(running)

    fun cleanup() {
        jobRef[0]?.cancel()
        sessionRef[0]?.close()
        try { joinedRef[0]?.cleanup?.invoke() } catch (e: Exception) { }
        joinedRef[0] = null
    }
    DisposableEffect(Unit) { onDispose { cleanup() } }

    fun begin(p: SharePayload) {
        val root = vm.libRoot()
        if (root == null) {
            Toast.makeText(ctx, "اعمل مكتبة Reelio الأول", Toast.LENGTH_LONG).show()
            return
        }
        running = true
        prog = ShareProgress("بيجهز الاتصال...")
        jobRef[0] = scope.launch {
            try {
                var host = p.ip
                var net: Network? = null
                if (p.ssid != null) {
                    prog = ShareProgress("بيتوصل بشبكة المُرسل... (وافق على رسالة النظام لو ظهرت)")
                    val j = WifiJoin.join(ctx, p.ssid, p.pass ?: "", p.wpa3)
                    joinedRef[0] = j
                    net = j.network
                    host = j.gateway ?: p.ip
                }
                if (host.isNullOrEmpty()) throw ShareException("معرفتش أحدد عنوان المُرسل")
                val s = ReceiveSession(ctx, root, host, p.port, p.code, net)
                sessionRef[0] = s
                val r = s.run { prog = it }
                if (r != null) {
                    prog = ShareProgress("بيرتب الملفات في المكتبة...")
                    val ids = vm.finishReceive(r)
                    running = false
                    if (ids.isNotEmpty()) {
                        vm.addHistory(HistoryEntry(false, r.title, r.bytes, System.currentTimeMillis()))
                        onDone(ids)
                    } else {
                        prog = ShareProgress(error = "وصلت الملفات بس معرفتش أضيفها للمكتبة. جرب «فحص الفولدر» من الإعدادات.")
                    }
                } else {
                    running = false
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ShareException) {
                running = false
                prog = ShareProgress(error = e.message)
            } catch (e: Exception) {
                running = false
                prog = ShareProgress(error = "حصلت مشكلة", detail = "${e.javaClass.simpleName}: ${e.message}")
            } finally {
                try { joinedRef[0]?.cleanup?.invoke() } catch (e: Exception) { }
                joinedRef[0] = null
            }
        }
    }

    if (scanning) {
        QrScannerDialog(
            onResult = { text ->
                scanning = false
                val p = SharePayload.parse(text)
                if (p == null) Toast.makeText(ctx, "الكود ده مش من Reelio", Toast.LENGTH_LONG).show() else begin(p)
            },
            onDismiss = { scanning = false }
        )
    }

    AlertDialog(
        onDismissRequest = { if (!running) onClose() },
        title = { Text("استقبال من تليفون تاني") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!running) {
                    GreenButton("مسح QR", Modifier.fillMaxWidth(), Icons.Default.QrCodeScanner) {
                        if (Build.VERSION.SDK_INT >= 23 && !Perms.wifiGranted(ctx)) permLauncher.launch(Perms.wifiPermissions())
                        scanning = true
                    }
                    Text("افتح «إرسال» على التليفون التاني وامسح الـ QR. من غير نت ولا راوتر.", color = TextDim, fontSize = 12.sp)
                    TextButton(onClick = { manual = !manual }) { Text(if (manual) "إخفاء الإدخال اليدوي" else "إدخال يدوي (عنوان وكود)") }
                    if (manual) {
                        OutlinedTextField(addr, { addr = it.trim() }, label = { Text("العنوان (مثلاً 192.168.1.5:40123)") }, singleLine = true)
                        OutlinedTextField(code, { code = it.uppercase() }, label = { Text("الكود") }, singleLine = true)
                        GreenButton("استقبال", Modifier.fillMaxWidth()) {
                            val host = addr.substringBeforeLast(':', "")
                            val port = addr.substringAfterLast(':', "").toIntOrNull()
                            when {
                                host.isEmpty() || port == null -> Toast.makeText(ctx, "اكتب العنوان بالشكل ده 192.168.1.5:40123", Toast.LENGTH_LONG).show()
                                code.filter { it.isLetterOrDigit() }.length < 10 -> Toast.makeText(ctx, "الكود 10 حروف وأرقام", Toast.LENGTH_LONG).show()
                                else -> begin(SharePayload(null, null, false, host, port, code))
                            }
                        }
                    }
                    wifi?.let { Text(it, color = TextDim, fontSize = 11.sp) }
                }
                prog?.let { ProgressBlock(it) }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { cleanup(); onClose() }) { Text(if (running) "إلغاء" else "إغلاق") }
        }
    )
}
