package com.admoss.reelio.ui

import android.app.Activity
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Network
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.PowerManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.admoss.reelio.data.Episode
import com.admoss.reelio.data.HistoryEntry
import com.admoss.reelio.data.Media
import com.admoss.reelio.data.VM
import com.admoss.reelio.share.DirectGroup
import com.admoss.reelio.share.HotspotInfo
import com.admoss.reelio.share.Joined
import com.admoss.reelio.share.LocalHotspot
import com.admoss.reelio.share.Net
import com.admoss.reelio.share.Offer
import com.admoss.reelio.share.Perms
import com.admoss.reelio.share.ReceiveSession
import com.admoss.reelio.share.SendSession
import com.admoss.reelio.share.ShareBundle
import com.admoss.reelio.share.ShareException
import com.admoss.reelio.share.SharePayload
import com.admoss.reelio.share.ShareProgress
import com.admoss.reelio.share.WifiJoin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
    if (bps <= 0) "—" else String.format(Locale.US, "%.1f MB/s", bps / 1048576.0)

private fun decodeThumb(b: ByteArray?): ImageBitmap? = try {
    if (b == null) null else BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()
} catch (e: Exception) {
    null
}

class TItem(val title: String, val series: Boolean, val bytes: Long, val files: Int, val thumb: ImageBitmap?)

private fun bundleItems(b: ShareBundle): List<TItem> =
    b.items.map { TItem(it.title, it.series, it.files.sumOf { f -> f.size }, it.files.size, decodeThumb(it.thumb)) }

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
        }
        p.error?.let { Text(it, color = Color(0xFFFF6B6B), fontWeight = FontWeight.SemiBold) }
        p.detail?.let { Text(it, color = TextDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
    }
}

@Composable
private fun Pill(text: String, accent: Boolean = false) {
    Box(
        Modifier.clip(RoundedCornerShape(14.dp)).background(if (accent) Green1.copy(alpha = 0.18f) else Surface2)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) { Text(text, fontSize = 12.sp, color = if (accent) Green1 else Color(0xFFD1D8D4), fontWeight = FontWeight.SemiBold) }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(Surface1).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        Text(label, color = TextDim, fontSize = 11.sp)
    }
}

@Composable
private fun ItemThumb(t: TItem, w: Int = 46, h: Int = 66) {
    Box(
        Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(10.dp)).background(Surface2),
        contentAlignment = Alignment.Center
    ) {
        if (t.thumb != null) Image(t.thumb, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(if (t.series) Icons.Default.Tv else Icons.Default.Movie, null, tint = Green1)
    }
}

/** شاشة النقل الكاملة: دايرة تقدم + السرعة + قايمة الأعمال */
@Composable
fun TransferView(
    sending: Boolean, items: List<TItem>, prog: ShareProgress, onClose: () -> Unit,
    actionLabel: String? = null, onAction: (() -> Unit)? = null
) {
    val finished = prog.finished
    val failed = prog.error != null
    val frac = if (prog.total > 0) (prog.done.toFloat() / prog.total).coerceIn(0f, 1f) else 0f
    val animFrac by animateFloatAsState(if (finished) 1f else frac, label = "progress")
    val speedNow by rememberUpdatedState(prog.speed)
    val samples = remember { mutableStateListOf<Float>() }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            samples.add(speedNow / 1048576f)
            if (samples.size > 40) samples.removeAt(0)
        }
    }
    val starts = remember(items) {
        var s = 0L
        items.map { val r = s; s += it.bytes; r }
    }
    val startedAt = remember { System.currentTimeMillis() }

    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Color.White) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (finished) "تم بنجاح" else if (failed) "فشل النقل" else if (sending) "بيبعت" else "بيستقبل",
                            fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f)
                        )
                        prog.peer?.let { Pill(it, accent = true) }
                        prog.pin?.let { Pill("PIN $it") }
                    }
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.size(170.dp)) {
                            val stroke = 14.dp.toPx()
                            val inset = stroke / 2
                            val sz = Size(size.width - stroke, size.height - stroke)
                            drawArc(Surface2, 0f, 360f, false, Offset(inset, inset), sz, style = Stroke(stroke, cap = StrokeCap.Round))
                            drawArc(
                                brush = Brush.sweepGradient(listOf(Green2, Green1, Green2)),
                                startAngle = -90f, sweepAngle = 360f * animFrac, useCenter = false,
                                topLeft = Offset(inset, inset), size = sz, style = Stroke(stroke, cap = StrokeCap.Round)
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (finished) Icon(Icons.Default.Check, null, tint = Green1, modifier = Modifier.size(52.dp))
                            else Text("${(animFrac * 100).toInt()}%", fontSize = 38.sp, fontWeight = FontWeight.ExtraBold)
                            Text("${fmtSize(prog.done)} / ${fmtSize(prog.total)}", color = TextDim, fontSize = 12.sp)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (failed) (prog.error ?: "") else prog.status,
                        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                        color = if (failed) Color(0xFFFF6B6B) else TextDim, fontSize = 13.sp
                    )
                    if (failed) prog.detail?.let {
                        Text(it, color = TextDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (finished) {
                            val secs = ((System.currentTimeMillis() - startedAt) / 1000).coerceAtLeast(1)
                            StatTile("المتوسط", speedText(prog.avg), Modifier.weight(1f))
                            StatTile("الأعمال", "${items.size}", Modifier.weight(1f))
                            StatTile("المدة", fmtTime(secs * 1000), Modifier.weight(1f))
                        } else {
                            StatTile("السرعة", speedText(prog.speed), Modifier.weight(1f))
                            StatTile("المتوسط", speedText(prog.avg), Modifier.weight(1f))
                            StatTile("المتبقي", if (prog.eta < 0) "—" else fmtTime(prog.eta * 1000), Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Canvas(Modifier.fillMaxWidth().height(44.dp)) {
                        if (samples.size >= 2) {
                            val mx = (samples.maxOrNull() ?: 1f).coerceAtLeast(1f)
                            val path = Path()
                            samples.forEachIndexed { i, v ->
                                val x = size.width * i / 39f
                                val y = size.height * (1f - v / mx)
                                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(path, Green1, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(items) { i, t ->
                            val f = if (t.bytes <= 0) 1f else ((prog.done - starts[i]).toFloat() / t.bytes).coerceIn(0f, 1f)
                            val done = finished || f >= 1f
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ItemThumb(t)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(t.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${t.files} ملف • ${fmtSize(t.bytes)}", color = TextDim, fontSize = 12.sp)
                                    LinearProgressIndicator(
                                        progress = { if (done) 1f else f }, color = Green1,
                                        modifier = Modifier.fillMaxWidth().height(4.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                if (done) Icon(Icons.Default.Check, null, tint = Green1)
                                else Text("${(f * 100).toInt()}%", color = TextDim, fontSize = 12.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (finished || failed) {
                        if (actionLabel != null && onAction != null) GreenButton(actionLabel, Modifier.fillMaxWidth(), onClick = onAction)
                        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("إغلاق") }
                    } else {
                        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("إلغاء النقل") }
                    }
                }
            }
        }
    }
}

/** شاشة موافقة المستقبل: مين بيبعت، وإيه الأعمال، وPIN */
@Composable
fun OfferScreen(offer: Offer, onAccept: () -> Unit, onDecline: () -> Unit) {
    val titems = remember(offer) {
        offer.items.map { TItem(it.title, it.series, it.bytes, it.files, decodeThumb(it.thumb)) }
    }
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Color.White) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(72.dp).background(Green1.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.PhoneAndroid, null, tint = Green1, modifier = Modifier.size(38.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(offer.device, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Text("عايز يبعتلك ${titems.size} عمل", color = TextDim)
                        Spacer(Modifier.height(8.dp))
                        Pill("رقم التحقق ${offer.pin}", accent = true)
                        Text("اتأكد إن نفس الرقم ظاهر على التليفون التاني.", color = TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(titems) { t ->
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Surface1).padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ItemThumb(t, 56, 80)
                                Spacer(Modifier.width(12.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(t.title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text((if (t.series) "مسلسل" else "فيلم") + " • ${t.files} ملف • ${fmtSize(t.bytes)}", color = TextDim, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "الإجمالي ${fmtSize(offer.totalBytes)} • المساحة الفاضية ${fmtSize(offer.freeBytes)}",
                        color = TextDim, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    GreenButton("قبول واستقبال", Modifier.fillMaxWidth(), onClick = onAccept)
                    TextButton(onClick = onDecline, modifier = Modifier.fillMaxWidth()) { Text("رفض") }
                }
            }
        }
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

private enum class SendMode { FAST, HOTSPOT, LAN }

/** الإرسال: QR أولاً، وبعد ما التليفون التاني يتوصل بتظهر شاشة النقل */
@Composable
fun SendPanel(vm: VM, bundle: ShareBundle, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val code = remember { Net.newCode() }
    val session = remember { SendSession(bundle, code, Net.deviceName(ctx)) }
    val hotspot = remember { LocalHotspot(ctx) }
    val direct = remember { DirectGroup(ctx) }
    val fastOk = remember { direct.supported() }
    var port by remember { mutableIntStateOf(0) }
    var prog by remember { mutableStateOf(ShareProgress("بيجهز...", needPeer = true)) }
    var mode by remember {
        mutableStateOf(
            when {
                fastOk -> SendMode.FAST
                Build.VERSION.SDK_INT >= 26 -> SendMode.HOTSPOT
                else -> SendMode.LAN
            }
        )
    }
    var payload by remember { mutableStateOf<SharePayload?>(null) }
    var info by remember { mutableStateOf<HotspotInfo?>(null) }
    var band by remember { mutableStateOf<String?>(null) }
    var setupMsg by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var permTick by remember { mutableIntStateOf(0) }
    var asked by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    val titems = remember(bundle) { bundleItems(bundle) }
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
        band = null
        setupMsg = null
        if (mode == SendMode.LAN) {
            hotspot.stop()
            direct.stop()
            val ip = Net.localAddresses().firstOrNull()
            if (ip == null) setupMsg = "مفيش شبكة واي فاي. وصّل بشبكة أو اختار وضع تاني."
            else payload = SharePayload(null, null, false, ip, port, code)
            return@LaunchedEffect
        }
        if (!Perms.wifiGranted(ctx)) {
            setupMsg = "محتاج صلاحية الأجهزة القريبة / الموقع عشان أشغّل الاتصال المباشر."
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
        val before = Net.localAddresses().toSet()
        if (mode == SendMode.FAST) {
            hotspot.stop()
            setupMsg = "بيجهز الاتصال السريع (5 GHz)..."
            try {
                val d = withTimeoutOrNull(20000) { direct.start() } ?: throw ShareException("الاتصال السريع اتأخر")
                var ip: String? = null
                repeat(15) {
                    if (ip == null) {
                        delay(300)
                        ip = (Net.localAddresses().toSet() - before).firstOrNull()
                    }
                }
                val f = direct.frequency()
                band = f?.let { if (it >= 4900) "5 GHz" else "2.4 GHz" }
                payload = SharePayload(d.ssid, d.pass, false, ip, port, code)
                setupMsg = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                note = "الاتصال السريع مش متاح (${e.message}). بنستخدم الهوت سبوت العادي."
                direct.stop()
                mode = if (Build.VERSION.SDK_INT >= 26) SendMode.HOTSPOT else SendMode.LAN
            }
            return@LaunchedEffect
        }
        direct.stop()
        setupMsg = "بيشغّل هوت سبوت Reelio..."
        try {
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
    DisposableEffect(Unit) { onDispose { session.close(); hotspot.stop(); direct.stop() } }

    if (prog.peer != null) {
        TransferView(true, titems, prog, onClose)
    } else {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("مشاركة: ${bundle.title}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (prog.needPeer) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (fastOk) Chip("سريع 5GHz", mode == SendMode.FAST) { mode = SendMode.FAST }
                            if (Build.VERSION.SDK_INT >= 26) Chip("عادي", mode == SendMode.HOTSPOT) { mode = SendMode.HOTSPOT }
                            Chip("نفس الشبكة", mode == SendMode.LAN) { mode = SendMode.LAN }
                        }
                        note?.let { Text(it, color = TextDim, fontSize = 11.sp) }
                        val p = payload
                        if (p != null) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { QrCode(p.encode()) }
                            Text("على التليفون التاني: «المشاركة» ← «استقبال» ← «مسح QR»", fontSize = 13.sp)
                            Text(
                                when (mode) {
                                    SendMode.FAST -> "اتصال مباشر من غير نت ولا راوتر" + (band?.let { " • $it" } ?: " • أسرع وضع (5 GHz)")
                                    SendMode.HOTSPOT -> "هوت سبوت مؤقت من غير نت ولا راوتر (غالباً 2.4 GHz، أبطأ)"
                                    SendMode.LAN -> "التليفونين لازم على نفس شبكة الواي فاي"
                                },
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
                            if (setupMsg != null && setupMsg!!.startsWith("بي")) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Green1)
                        }
                    }
                    ProgressBlock(prog)
                    Text("${bundle.fileCount} ملف • ${fmtSize(bundle.totalBytes)}", color = TextDim, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = onClose) { Text(if (prog.finished || prog.error != null) "تم" else "إلغاء") }
            }
        )
    }
}

private class OfferUi(val offer: Offer, val answer: CompletableDeferred<Boolean>)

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
    var offerUi by remember { mutableStateOf<OfferUi?>(null) }
    var rxItems by remember { mutableStateOf<List<TItem>>(emptyList()) }
    var doneIds by remember { mutableStateOf<List<Long>?>(null) }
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
        doneIds = null
        rxItems = emptyList()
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
                val s = ReceiveSession(ctx, root, host, p.port, p.code, net, Net.deviceName(ctx))
                sessionRef[0] = s
                val r = s.run({ prog = it }) { offer ->
                    val d = CompletableDeferred<Boolean>()
                    offerUi = OfferUi(offer, d)
                    val ok = d.await()
                    offerUi = null
                    if (ok) rxItems = offer.items.map { TItem(it.title, it.series, it.bytes, it.files, decodeThumb(it.thumb)) }
                    ok
                }
                if (r != null) {
                    val last = prog ?: ShareProgress()
                    prog = last.copy(status = "بيرتب الملفات في المكتبة...", finished = false, error = null)
                    val ids = vm.finishReceive(r)
                    if (ids.isNotEmpty()) {
                        vm.addHistory(HistoryEntry(false, r.title, r.bytes, System.currentTimeMillis()))
                        doneIds = ids
                        prog = last.copy(status = "تم الاستقبال", done = last.total, finished = true, error = null)
                    } else {
                        prog = last.copy(finished = false, error = "وصلت الملفات بس معرفتش أضيفها للمكتبة. جرب «فحص الفولدر» من الإعدادات.")
                    }
                }
                running = false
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

    offerUi?.let { ou ->
        OfferScreen(ou.offer, onAccept = { ou.answer.complete(true) }, onDecline = { ou.answer.complete(false) })
    }

    val showTransfer = rxItems.isNotEmpty() && (running || doneIds != null || prog?.error != null)
    if (showTransfer) {
        TransferView(
            sending = false, items = rxItems, prog = prog ?: ShareProgress(),
            onClose = { cleanup(); onClose() },
            actionLabel = if (doneIds != null) "فتح" else null,
            onAction = { doneIds?.let(onDone) }
        )
    } else if (offerUi == null) {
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
}
