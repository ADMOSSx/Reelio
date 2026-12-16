package com.admoss.reelio.ui

import com.admoss.reelio.S

import com.admoss.reelio.R

import com.admoss.reelio.Dir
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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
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
        Dir {
            Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Color.White) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            if (finished) S(R.string.k228) else if (failed) S(R.string.k229) else if (sending) S(R.string.k230) else S(R.string.k231),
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
                            StatTile(S(R.string.k232), speedText(prog.avg), Modifier.weight(1f))
                            StatTile(S(R.string.k233), "${items.size}", Modifier.weight(1f))
                            StatTile(S(R.string.k234), fmtTime(secs * 1000), Modifier.weight(1f))
                        } else {
                            StatTile(S(R.string.k128), speedText(prog.speed), Modifier.weight(1f))
                            StatTile(S(R.string.k232), speedText(prog.avg), Modifier.weight(1f))
                            StatTile(S(R.string.k235), if (prog.eta < 0) "—" else fmtTime(prog.eta * 1000), Modifier.weight(1f))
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
                                    Text(S(R.string.k236, t.files, fmtSize(t.bytes)), color = TextDim, fontSize = 12.sp)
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
                        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(S(R.string.k237)) }
                    } else {
                        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(S(R.string.k238)) }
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
        Dir {
            Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Color.White) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(72.dp).background(Green1.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.PhoneAndroid, null, tint = Green1, modifier = Modifier.size(38.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(offer.device, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                        Text(S(R.string.k239, titems.size), color = TextDim)
                        Spacer(Modifier.height(8.dp))
                        Pill(S(R.string.k240, offer.pin), accent = true)
                        Text(S(R.string.k241), color = TextDim, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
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
                                    Text((if (t.series) S(R.string.k119) else S(R.string.k118)) + S(R.string.k242, t.files, fmtSize(t.bytes)), color = TextDim, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        S(R.string.k243, fmtSize(offer.totalBytes), fmtSize(offer.freeBytes)),
                        color = TextDim, fontSize = 12.sp, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    GreenButton(S(R.string.k244), Modifier.fillMaxWidth(), onClick = onAccept)
                    TextButton(onClick = onDecline, modifier = Modifier.fillMaxWidth()) { Text(S(R.string.k245)) }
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
            title = { Text(S(R.string.k246)) },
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
                                Text(S(R.string.k247, s, list.size), fontWeight = FontWeight.Bold)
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
            confirmButton = { TextButton(enabled = selected.isNotEmpty(), onClick = { started = true }) { Text(S(R.string.k248)) } },
            dismissButton = { TextButton(onClick = onClose) { Text(S(R.string.k008)) } }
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
    var prog by remember { mutableStateOf(ShareProgress(S(R.string.k224), needPeer = true)) }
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
    var setupBusy by remember { mutableStateOf(false) }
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
            prog = ShareProgress(error = S(R.string.k249), detail = "${e.javaClass.simpleName}: ${e.message}")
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
        setupBusy = false
        if (mode == SendMode.LAN) {
            hotspot.stop()
            direct.stop()
            val ip = Net.localAddresses().firstOrNull()
            if (ip == null) setupMsg = S(R.string.k250)
            else payload = SharePayload(null, null, false, ip, port, code)
            return@LaunchedEffect
        }
        if (!Perms.wifiGranted(ctx)) {
            setupMsg = S(R.string.k251)
            if (!asked) {
                asked = true
                permLauncher.launch(Perms.wifiPermissions())
            }
            return@LaunchedEffect
        }
        if (!Perms.locationOk(ctx)) {
            setupMsg = S(R.string.k252)
            return@LaunchedEffect
        }
        val before = Net.localAddresses().toSet()
        if (mode == SendMode.FAST) {
            hotspot.stop()
            setupMsg = S(R.string.k253)
            setupBusy = true
            try {
                val d = withTimeoutOrNull(20000) { direct.start() } ?: throw ShareException(S(R.string.k254))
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
                setupBusy = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                setupBusy = false
                note = S(R.string.k255, e.message)
                direct.stop()
                mode = if (Build.VERSION.SDK_INT >= 26) SendMode.HOTSPOT else SendMode.LAN
            }
            return@LaunchedEffect
        }
        direct.stop()
        setupMsg = S(R.string.k256)
        setupBusy = true
        try {
            val hs = withTimeoutOrNull(20000) { hotspot.start() } ?: throw ShareException(S(R.string.k257))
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
            setupBusy = false
        } catch (e: ShareException) {
            setupBusy = false
            setupMsg = e.message
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            setupBusy = false
            setupMsg = S(R.string.k258, e.message)
        }
    }
    DisposableEffect(Unit) { onDispose { session.close(); hotspot.stop(); direct.stop() } }

    if (prog.peer != null) {
        TransferView(true, titems, prog, onClose)
    } else {
        PairingScreen(
            title = bundle.title, fileCount = bundle.fileCount, bytes = bundle.totalBytes, items = titems,
            fastOk = fastOk, mode = mode, onMode = { mode = it },
            payload = payload, info = info, band = band, setupMsg = setupMsg, busy = setupBusy, note = note,
            prog = prog, code = code, port = port,
            onRetry = { asked = false; permTick++ }, onClose = onClose
        )
    }
}

@Composable
private fun ModeCard(icon: ImageVector, title: String, sub: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.clip(shape)
            .background(if (selected) Brush.linearGradient(listOf(Green1.copy(alpha = 0.28f), Green2.copy(alpha = 0.10f))) else Brush.linearGradient(listOf(Surface1, Surface1)))
            .border(1.dp, if (selected) Green1 else Color.White.copy(alpha = 0.08f), shape)
            .clickable(onClick = onClick).padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, null, tint = if (selected) Green1 else TextDim)
        Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
        Text(sub, color = TextDim, fontSize = 10.sp)
    }
}

@Composable
private fun CopyRow(label: String, value: String) {
    val clip = LocalClipboardManager.current
    val ctx = LocalContext.current
    Row(
        Modifier.fillMaxWidth().clickable {
            clip.setText(AnnotatedString(value))
            Toast.makeText(ctx, S(R.string.k259), Toast.LENGTH_SHORT).show()
        }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextDim, fontSize = 11.sp)
            Text(value, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
        Icon(Icons.Default.ContentCopy, null, tint = TextDim, modifier = Modifier.size(18.dp))
    }
}

/** شاشة التجهيز: الأعمال، وضع الاتصال، QR كبير، وبيانات يدوية قابلة للنسخ */
@Composable
private fun PairingScreen(
    title: String, fileCount: Int, bytes: Long, items: List<TItem>,
    fastOk: Boolean, mode: SendMode, onMode: (SendMode) -> Unit,
    payload: SharePayload?, info: HotspotInfo?, band: String?, setupMsg: String?, busy: Boolean, note: String?,
    prog: ShareProgress, code: String, port: Int, onRetry: () -> Unit, onClose: () -> Unit
) {
    var showManual by remember { mutableStateOf(false) }
    val errorText = if (payload != null) null else (prog.error ?: if (!busy) setupMsg else null)
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Dir {
            Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Color.White) {
                GlowBackground(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onClose) { Icon(Icons.Default.Close, null) }
                            Column(Modifier.weight(1f)) {
                                Text(S(R.string.k165), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                                Text(
                                    S(R.string.k260, title, fileCount, fmtSize(bytes)), color = TextDim, fontSize = 12.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items.take(8).forEach { ItemThumb(it, 52, 76) }
                                if (items.size > 8) Pill("+${items.size - 8}")
                            }
                            Stepper(listOf(S(R.string.k261), S(R.string.k262), S(R.string.k263)), if (payload != null) 1 else 0)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (fastOk) ModeCard(Icons.Default.Bolt, S(R.string.k264), "5 GHz", mode == SendMode.FAST, Modifier.weight(1f)) { onMode(SendMode.FAST) }
                                if (Build.VERSION.SDK_INT >= 26) ModeCard(Icons.Default.WifiTethering, S(R.string.k265), S(R.string.k266), mode == SendMode.HOTSPOT, Modifier.weight(1f)) { onMode(SendMode.HOTSPOT) }
                                ModeCard(Icons.Default.Wifi, S(R.string.k267), S(R.string.k268), mode == SendMode.LAN, Modifier.weight(1f)) { onMode(SendMode.LAN) }
                            }
                            note?.let {
                                GlassCard(Modifier.fillMaxWidth()) { Text(it, color = Amber, fontSize = 12.sp) }
                            }
                            GlassCard(Modifier.fillMaxWidth(), accent = payload != null) {
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    when {
                                        payload != null -> {
                                            QrFrame { QrCode(payload.encode(), 230.dp) }
                                            Text(S(R.string.k269), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                            Text(
                                                S(R.string.k270),
                                                color = TextDim, fontSize = 12.sp, textAlign = TextAlign.Center
                                            )
                                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Pill(S(R.string.k271), accent = true)
                                                Pill(
                                                    when (mode) {
                                                        SendMode.FAST -> S(R.string.k272) + (band?.let { " • $it" } ?: " • 5 GHz")
                                                        SendMode.HOTSPOT -> S(R.string.k273)
                                                        SendMode.LAN -> S(R.string.k274)
                                                    }
                                                )
                                                Pill(S(R.string.k275))
                                            }
                                        }
                                        errorText != null -> {
                                            Icon(Icons.Default.Warning, null, tint = Amber, modifier = Modifier.size(40.dp))
                                            Text(errorText, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                                            prog.detail?.let { Text(it, color = TextDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
                                            GreenButton(S(R.string.k276), Modifier.fillMaxWidth(), Icons.Default.Refresh, onRetry)
                                        }
                                        else -> {
                                            PulseRings(Modifier.size(160.dp)) {
                                                Box(
                                                    Modifier.size(64.dp).background(Brush.linearGradient(listOf(Green1, Green2)), CircleShape),
                                                    contentAlignment = Alignment.Center
                                                ) { Icon(Icons.Default.Bolt, null, tint = Color.Black, modifier = Modifier.size(32.dp)) }
                                            }
                                            Text(setupMsg ?: S(R.string.k277), color = TextDim, textAlign = TextAlign.Center)
                                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = Green1)
                                        }
                                    }
                                }
                            }
                            if (payload != null) {
                                GlassCard(Modifier.fillMaxWidth(), onClick = { showManual = !showManual }) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconBubble(Icons.Default.Keyboard, Cyan, 40.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(S(R.string.k278), fontWeight = FontWeight.Bold)
                                            Text(S(R.string.k279), color = TextDim, fontSize = 11.sp)
                                        }
                                        Icon(if (showManual) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = TextDim)
                                    }
                                    if (showManual) {
                                        Spacer(Modifier.height(8.dp))
                                        info?.let {
                                            CopyRow(S(R.string.k280), it.ssid)
                                            CopyRow(S(R.string.k281), it.pass)
                                        }
                                        payload.ip?.let { CopyRow(S(R.string.k282), "$it:$port") }
                                        CopyRow(S(R.string.k283), code.chunked(5).joinToString("  "))
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(S(R.string.k284)) }
                    }
                }
            }
        }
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
            Toast.makeText(ctx, S(R.string.k285), Toast.LENGTH_LONG).show()
            return
        }
        running = true
        doneIds = null
        rxItems = emptyList()
        prog = ShareProgress(S(R.string.k277))
        jobRef[0] = scope.launch {
            try {
                var host = p.ip
                var net: Network? = null
                if (p.ssid != null) {
                    prog = ShareProgress(S(R.string.k286))
                    val j = WifiJoin.join(ctx, p.ssid, p.pass ?: "", p.wpa3)
                    joinedRef[0] = j
                    net = j.network
                    host = j.gateway ?: p.ip
                }
                if (host.isNullOrEmpty()) throw ShareException(S(R.string.k287))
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
                    prog = last.copy(status = S(R.string.k288), finished = false, error = null)
                    val ids = vm.finishReceive(r)
                    if (ids.isNotEmpty()) {
                        vm.addHistory(HistoryEntry(false, r.title, r.bytes, System.currentTimeMillis()))
                        doneIds = ids
                        prog = last.copy(status = S(R.string.k289), done = last.total, finished = true, error = null)
                    } else {
                        prog = last.copy(finished = false, error = S(R.string.k290))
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
                prog = ShareProgress(error = S(R.string.k291), detail = "${e.javaClass.simpleName}: ${e.message}")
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
                if (p == null) Toast.makeText(ctx, S(R.string.k292), Toast.LENGTH_LONG).show() else begin(p)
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
            actionLabel = if (doneIds != null) S(R.string.k293) else null,
            onAction = { doneIds?.let(onDone) }
        )
    } else if (offerUi == null) {
        ReceiveHome(
            running = running, prog = prog, manual = manual, onManual = { manual = !manual },
            addr = addr, onAddr = { addr = it.trim() }, code = code, onCode = { code = it.uppercase() },
            wifi = wifi,
            onScan = {
                if (Build.VERSION.SDK_INT >= 23 && !Perms.wifiGranted(ctx)) permLauncher.launch(Perms.wifiPermissions())
                scanning = true
            },
            onStartManual = {
                val host = addr.substringBeforeLast(':', "")
                val port = addr.substringAfterLast(':', "").toIntOrNull()
                when {
                    host.isEmpty() || port == null -> Toast.makeText(ctx, S(R.string.k294), Toast.LENGTH_LONG).show()
                    code.filter { it.isLetterOrDigit() }.length < 10 -> Toast.makeText(ctx, S(R.string.k295), Toast.LENGTH_LONG).show()
                    else -> begin(SharePayload(null, null, false, host, port, code))
                }
            },
            onClose = { cleanup(); onClose() }
        )
    }
}

/** شاشة الاستقبال: نبض متحرك + زرار مسح QR + إدخال يدوي */
@Composable
private fun ReceiveHome(
    running: Boolean, prog: ShareProgress?, manual: Boolean, onManual: () -> Unit,
    addr: String, onAddr: (String) -> Unit, code: String, onCode: (String) -> Unit,
    wifi: String?, onScan: () -> Unit, onStartManual: () -> Unit, onClose: () -> Unit
) {
    Dialog(onDismissRequest = { if (!running) onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Dir {
            Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Color.White) {
                GlowBackground(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = onClose) { Icon(Icons.Default.Close, null) }
                            Text(S(R.string.k115), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                        }
                        Column(
                            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            PulseRings(Modifier.size(220.dp)) {
                                Box(
                                    Modifier.size(84.dp).background(Brush.linearGradient(listOf(Green1, Green2)), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        if (running) Icons.Default.CloudDownload else Icons.Default.QrCodeScanner, null,
                                        tint = Color.Black, modifier = Modifier.size(42.dp)
                                    )
                                }
                            }
                            Text(if (running) S(R.string.k296) else S(R.string.k297), fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                            Text(
                                if (running) S(R.string.k298)
                                else S(R.string.k299),
                                color = TextDim, textAlign = TextAlign.Center, fontSize = 14.sp
                            )
                            if (!running) {
                                GreenButton(S(R.string.k300), Modifier.fillMaxWidth(), Icons.Default.QrCodeScanner, onScan)
                                GlassCard(Modifier.fillMaxWidth(), onClick = onManual) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconBubble(Icons.Default.Keyboard, Cyan, 40.dp)
                                        Spacer(Modifier.width(10.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(S(R.string.k301), fontWeight = FontWeight.Bold)
                                            Text(S(R.string.k302), color = TextDim, fontSize = 11.sp)
                                        }
                                        Icon(if (manual) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = TextDim)
                                    }
                                    if (manual) {
                                        Spacer(Modifier.height(10.dp))
                                        OutlinedTextField(
                                            addr, onAddr, label = { Text(S(R.string.k303)) },
                                            singleLine = true, modifier = Modifier.fillMaxWidth()
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        OutlinedTextField(code, onCode, label = { Text(S(R.string.k283)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                        Spacer(Modifier.height(10.dp))
                                        GreenButton(S(R.string.k304), Modifier.fillMaxWidth(), onClick = onStartManual)
                                    }
                                }
                            }
                            prog?.let { p ->
                                if (p.error != null) {
                                    GlassCard(Modifier.fillMaxWidth()) {
                                        Row(verticalAlignment = Alignment.Top) {
                                            Icon(Icons.Default.Warning, null, tint = Color(0xFFFF6B6B))
                                            Spacer(Modifier.width(10.dp))
                                            Column {
                                                Text(p.error, color = Color(0xFFFF6B6B), fontWeight = FontWeight.Bold)
                                                p.detail?.let { Text(it, color = TextDim, fontSize = 10.sp, fontFamily = FontFamily.Monospace) }
                                            }
                                        }
                                    }
                                } else if (running) {
                                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        if (p.status.isNotEmpty()) Text(p.status, color = TextDim, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Green1)
                                    }
                                }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Pill(S(R.string.k275), accent = true)
                                Pill(S(R.string.k271))
                                wifi?.let { Pill(it) }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        if (running) TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(S(R.string.k008)) }
                    }
                }
            }
        }
    }
}
