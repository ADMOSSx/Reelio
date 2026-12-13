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
import com.admoss.reelio.share.Net
import com.admoss.reelio.share.ReceiveSession
import com.admoss.reelio.share.SendSession
import com.admoss.reelio.share.ShareBundle
import com.admoss.reelio.share.ShareProgress
import kotlinx.coroutines.Dispatchers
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

/** شاشة الإرسال: العنوان والكود وشريط التقدم */
@Composable
fun SendPanel(vm: VM, bundle: ShareBundle, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val code = remember { Net.newCode() }
    val session = remember { SendSession(bundle, code) }
    var port by remember { mutableIntStateOf(0) }
    var prog by remember { mutableStateOf(ShareProgress("بيجهز...", needPeer = true)) }
    val addrs = remember { Net.localAddresses() }
    val wifi = remember { Net.wifiInfo(ctx) }
    KeepAwake()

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
    DisposableEffect(Unit) { onDispose { session.close() } }

    AlertDialog(
        onDismissRequest = {},
        title = { Text("مشاركة: ${bundle.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (prog.needPeer && port > 0) {
                    Text("على التليفون التاني: «المشاركة» ثم «استقبال» واكتب:", fontSize = 13.sp)
                    if (addrs.isEmpty()) Text("مفيش شبكة. وصّل التليفونين بنفس الواي فاي أو شغّل هوت سبوت.", color = TextDim)
                    addrs.forEach { Text("$it:$port", fontFamily = FontFamily.Monospace, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Green1) }
                    Text("الكود:", fontSize = 13.sp)
                    Text(code.chunked(5).joinToString("  "), fontFamily = FontFamily.Monospace, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("لازم التليفونين على نفس الشبكة (واي فاي، أو هوت سبوت من واحد فيهم).", color = TextDim, fontSize = 11.sp)
                }
                ProgressBlock(prog)
                Text("${bundle.fileCount} ملف • ${fmtSize(bundle.totalBytes)}", color = TextDim, fontSize = 12.sp)
                wifi?.let { Text(it, color = TextDim, fontSize = 11.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(if (prog.finished || prog.error != null) "تم" else "إلغاء") }
        }
    )
}

/** استقبال من تليفون تاني: عنوان + كود */
@Composable
fun ShareReceiveDialog(vm: VM, onClose: () -> Unit, onDone: (List<Long>) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var addr by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }
    var prog by remember { mutableStateOf<ShareProgress?>(null) }
    val ref = remember { arrayOfNulls<ReceiveSession>(1) }
    val wifi = remember { Net.wifiInfo(ctx) }
    KeepAwake(running)
    DisposableEffect(Unit) { onDispose { ref[0]?.close() } }

    AlertDialog(
        onDismissRequest = { if (!running) onClose() },
        title = { Text("استقبال من تليفون تاني") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!running) {
                    OutlinedTextField(
                        addr, { addr = it.trim() }, label = { Text("العنوان (مثلاً 192.168.1.5:40123)") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        code, { code = it.uppercase() }, label = { Text("الكود") },
                        singleLine = true
                    )
                    Text("افتح «إرسال» على التليفون التاني واكتب العنوان والكود اللي ظاهرين عنده.", color = TextDim, fontSize = 12.sp)
                    wifi?.let { Text(it, color = TextDim, fontSize = 11.sp) }
                }
                prog?.let { ProgressBlock(it) }
            }
        },
        confirmButton = {
            if (!running) {
                TextButton(onClick = {
                    val host = addr.substringBeforeLast(':', "")
                    val port = addr.substringAfterLast(':', "").toIntOrNull()
                    val root = vm.libRoot()
                    when {
                        root == null -> Toast.makeText(ctx, "اعمل مكتبة Reelio الأول", Toast.LENGTH_LONG).show()
                        host.isEmpty() || port == null -> Toast.makeText(ctx, "اكتب العنوان بالشكل ده 192.168.1.5:40123", Toast.LENGTH_LONG).show()
                        code.filter { it.isLetterOrDigit() }.length < 10 -> Toast.makeText(ctx, "الكود 10 حروف وأرقام", Toast.LENGTH_LONG).show()
                        else -> {
                            running = true
                            prog = ShareProgress("بيتوصل...")
                            val s = ReceiveSession(ctx, root, host, port, code)
                            ref[0] = s
                            scope.launch {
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
                            }
                        }
                    }
                }) { Text("استقبال") }
            }
        },
        dismissButton = {
            TextButton(onClick = { ref[0]?.close(); onClose() }) { Text(if (running) "إلغاء" else "إغلاق") }
        }
    )
}
