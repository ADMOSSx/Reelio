package com.admoss.reelio.ui

import com.admoss.reelio.S

import com.admoss.reelio.R

import android.content.Context
import android.net.Uri
import android.net.wifi.WifiManager
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.draw.scale
import com.admoss.reelio.data.Storage
import com.admoss.reelio.share.DirectGroup
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.admoss.reelio.data.Media
import com.admoss.reelio.data.VM
import com.admoss.reelio.share.Net
import com.admoss.reelio.share.ShareBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
private fun BigAction(
    title: String, subtitle: String, icon: ImageVector, brush: Brush, tint: Color,
    modifier: Modifier, onClick: () -> Unit
) {
    val inf = rememberInfiniteTransition(label = "pulse")
    val pulse by inf.animateFloat(
        initialValue = 0.9f, targetValue = 1.2f,
        animationSpec = infiniteRepeatable(tween(1900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "p"
    )
    Box(
        modifier.aspectRatio(0.95f).clip(RoundedCornerShape(28.dp)).background(brush)
            .clickable(onClick = onClick).padding(18.dp)
    ) {
        Box(
            Modifier.size(130.dp).align(Alignment.TopEnd).offset(x = 36.dp, y = (-36).dp).scale(pulse)
                .background(Color.White.copy(alpha = 0.10f), CircleShape)
        )
        Box(
            Modifier.size(70.dp).align(Alignment.BottomEnd).offset(x = 20.dp, y = 24.dp).scale(2.1f - pulse)
                .background(Color.White.copy(alpha = 0.08f), CircleShape)
        )
        Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(54.dp).background(Color.White.copy(alpha = 0.22f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(30.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(title, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = tint)
            Text(subtitle, fontSize = 12.sp, color = tint.copy(alpha = 0.8f))
        }
    }
}

@Composable
private fun InfoCard(icon: ImageVector, value: String, label: String, modifier: Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(22.dp)).background(Surface2).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(40.dp).background(Green1.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Green1)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(value, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(label, color = TextDim, fontSize = 11.sp)
        }
    }
}

@Composable
private fun StatusChip(text: String, ok: Boolean) {
    Row(
        Modifier.clip(RoundedCornerShape(14.dp)).background(Surface2).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(8.dp).background(if (ok) Green1 else Color(0xFFFFB454), CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 12.sp)
    }
}

/** تبويب «المشاركة» في الشريط السفلي */
@Composable
fun ShareScreen(vm: VM, onSend: () -> Unit, onReceive: () -> Unit) {
    val history by vm.history.collectAsStateWithLifecycle()
    val all by vm.all.collectAsStateWithLifecycle()
    val lib by vm.library.collectAsStateWithLifecycle()
    val free = remember(lib, history.size) { lib?.let { File(it).usableSpace } }
    val sendBrush = Brush.linearGradient(listOf(Green1, Green2))
    val recvBrush = Brush.linearGradient(listOf(Color(0xFF1F9E7A), Color(0xFF0E5445)))
    val ctx = LocalContext.current
    val device = remember { Net.deviceName(ctx) }
    val wifiOn = remember {
        try { (ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled } catch (e: Exception) { false }
    }
    val fast = remember { DirectGroup(ctx).supported() }
    val storageOk = remember { Storage.granted(ctx) }

    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(S(R.string.k196), fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Text(S(R.string.k197), color = TextDim, fontSize = 13.sp)
            }
        }
        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusChip(device, true)
                StatusChip(if (wifiOn) S(R.string.k198) else S(R.string.k199), wifiOn)
                StatusChip(if (fast) S(R.string.k200) else S(R.string.k201), fast)
                StatusChip(if (storageOk) S(R.string.k202) else S(R.string.k203), storageOk)
            }
            Spacer(Modifier.height(10.dp))
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigAction(S(R.string.k204), S(R.string.k205), Icons.Default.CloudUpload, sendBrush, Color.Black, Modifier.weight(1f), onSend)
                BigAction(S(R.string.k115), S(R.string.k206), Icons.Default.CloudDownload, recvBrush, Color.White, Modifier.weight(1f), onReceive)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                InfoCard(Icons.Default.Storage, free?.let { fmtSize(it) } ?: "—", S(R.string.k207), Modifier.weight(1f))
                InfoCard(Icons.Default.VideoLibrary, "${all.size}", S(R.string.k208), Modifier.weight(1f))
            }
        }
        item {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(24.dp))
                    .background(Surface1).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(S(R.string.k209), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                listOf(
                    S(R.string.k210),
                    S(R.string.k211),
                    S(R.string.k212)
                ).forEachIndexed { i, t ->
                    Row(verticalAlignment = Alignment.Top) {
                        Box(Modifier.size(24.dp).background(Green1, CircleShape), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(t, fontSize = 13.sp, color = Color(0xFFD1D8D4))
                    }
                }
                Text(S(R.string.k213), color = TextDim, fontSize = 11.sp)
            }
        }
        item { SectionTitle(S(R.string.k214)) }
        if (history.isEmpty()) {
            item { Text(S(R.string.k215), color = TextDim, modifier = Modifier.padding(horizontal = 16.dp)) }
        } else {
            items(history) { h ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp))
                        .background(Surface1).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.size(40.dp).background(if (h.send) Green1.copy(alpha = 0.18f) else Color(0xFF1F9E7A).copy(alpha = 0.25f), CircleShape), contentAlignment = Alignment.Center) {
                        Icon(if (h.send) Icons.Default.CloudUpload else Icons.Default.CloudDownload, null, tint = Green1)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(h.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(
                            (if (h.send) S(R.string.k216) else S(R.string.k217)) + " • " + fmtSize(h.bytes) + " • " +
                                DateUtils.getRelativeTimeSpanString(h.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS),
                            color = TextDim, fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

/** اختيار الأعمال اللي هتتبعت (فيلم أو مسلسل كامل) */
@Composable
fun SendPickerScreen(vm: VM, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val all by vm.all.collectAsStateWithLifecycle()
    val items = remember(all) { all.filter { it.folderUri?.startsWith("file:") == true } }
    val skipped = all.size - items.size
    val selected = remember { mutableStateListOf<Long>() }
    var bundle by remember { mutableStateOf<ShareBundle?>(null) }
    var busy by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val shown = remember(items, query) {
        if (query.isBlank()) items else items.filter { it.title.contains(query.trim(), ignoreCase = true) }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            Column(Modifier.weight(1f)) {
                Text(S(R.string.k218), fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(if (selected.isEmpty()) S(R.string.k219) else S(R.string.k220, selected.size), color = TextDim, fontSize = 12.sp)
            }
        }
        OutlinedTextField(
            query, { query = it }, singleLine = true, placeholder = { Text(S(R.string.k221)) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
        )
        if (skipped > 0) {
            Text(
                S(R.string.k222, skipped),
                color = TextDim, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        if (items.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(S(R.string.k223), color = TextDim, textAlign = TextAlign.Center)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = 10.dp)
            ) {
                items(shown, key = { it.id }) { m ->
                    val on = selected.contains(m.id)
                    val toggle = { if (on) selected.remove(m.id) else selected.add(m.id); Unit }
                    Box {
                        MediaCard(m, Modifier.then(if (on) Modifier.border(2.dp, Green1, RoundedCornerShape(20.dp)).padding(2.dp) else Modifier)) { toggle() }
                        if (on) {
                            Box(
                                Modifier.align(Alignment.TopStart).padding(8.dp).size(24.dp).background(Green1, CircleShape),
                                contentAlignment = Alignment.Center
                            ) { Icon(Icons.Default.Check, null, tint = Color.Black, modifier = Modifier.size(16.dp)) }
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().background(Surface1).navigationBarsPadding().padding(12.dp)) {
            GreenButton(
                if (busy) S(R.string.k224) else if (selected.isEmpty()) S(R.string.k225) else S(R.string.k226, selected.size),
                Modifier.fillMaxWidth()
            ) {
                if (selected.isEmpty() || busy) return@GreenButton
                busy = true
                scope.launch {
                    val b = withContext(Dispatchers.IO) {
                        ShareBundle(
                            selected.mapNotNull { id -> items.firstOrNull { it.id == id } }.map { m ->
                                Net.buildShareItem(m, File(Uri.parse(m.folderUri ?: "").path ?: ""), vm.episodesOnce(m.id))
                            }
                        )
                    }
                    busy = false
                    if (b.fileCount == 0) Toast.makeText(ctx, S(R.string.k227), Toast.LENGTH_LONG).show() else bundle = b
                }
            }
        }
    }
    bundle?.let { SendPanel(vm, it) { bundle = null } }
}
