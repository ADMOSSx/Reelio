package com.admoss.reelio.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.Uri
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.admoss.reelio.data.Episode
import com.admoss.reelio.data.Media
import com.admoss.reelio.data.Storage
import com.admoss.reelio.data.VM
import java.io.File

private fun subtitle(m: Media): String {
    val g = m.genres.split(",").map { it.trim() }.firstOrNull { it.isNotEmpty() }
    return g ?: if (m.isSeries) "مسلسل" else "فيلم"
}

@Composable
fun MediaCard(m: Media, modifier: Modifier = Modifier, showProgress: Boolean = false, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(18.dp))) {
            PosterImage(m, Modifier.fillMaxSize())
            if (showProgress) {
                LinearProgressIndicator(
                    progress = { m.progress },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                    color = Green1, trackColor = Color.Black.copy(alpha = 0.5f)
                )
            }
        }
        Text(m.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        Text(subtitle(m), color = TextDim, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
fun HomeScreen(vm: VM, onOpen: (Long) -> Unit, onPlay: (Long) -> Unit, onAdd: () -> Unit, onSettings: () -> Unit) {
    val all by vm.all.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    var genre by remember { mutableStateOf<String?>(null) }
    val genres = remember(all) {
        all.flatMap { m -> m.genres.split(",").map { it.trim() }.filter { it.isNotEmpty() } }.distinct()
    }
    val shown = remember(all, genre) {
        val g = genre
        if (g == null) all else all.filter { m -> m.genres.split(",").map { it.trim() }.contains(g) }
    }

    val heroList = remember(all) { all.take(5) }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Reelio", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = Green1, modifier = Modifier.weight(1f))
                IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, null, tint = TextDim) }
            }
        }
        if (all.isEmpty()) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(top = 120.dp, start = 32.dp, end = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(Icons.Default.Movie, null, tint = Green1, modifier = Modifier.size(64.dp))
                    Text("مفيش حاجة هنا لسه", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("ضيف أول فيلم أو مسلسل من ملفات تليفونك", color = TextDim, textAlign = TextAlign.Center)
                    GreenButton("إضافة", icon = Icons.Default.Add, onClick = onAdd)
                }
            }
        } else {
            item { Hero(heroList, onOpen, onPlay) }
            if (genres.isNotEmpty()) {
                item {
                    Column {
                        SectionTitle("التصنيفات")
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item { Chip("الكل", genre == null) { genre = null } }
                            items(genres) { g -> Chip(g, genre == g) { genre = g } }
                        }
                    }
                }
            }
            if (recent.isNotEmpty()) {
                item {
                    Column {
                        SectionTitle("استكمل المشاهدة")
                        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(recent, key = { it.id }) { m ->
                                MediaCard(m, Modifier.width(120.dp), showProgress = true) { onOpen(m.id) }
                            }
                        }
                    }
                }
            }
            item {
                Column {
                    SectionTitle("المضاف حديثاً")
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(shown, key = { it.id }) { m -> MediaCard(m, Modifier.width(120.dp)) { onOpen(m.id) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Hero(list: List<Media>, onOpen: (Long) -> Unit, onPlay: (Long) -> Unit) {
    val pager = rememberPagerState { list.size }
    Column {
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxWidth().height(430.dp),
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp
        ) { i ->
            val m = list[i]
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(28.dp)).clickable { onOpen(m.id) }) {
                PosterImage(m, Modifier.fillMaxSize())
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.88f)), startY = 450f)
                    )
                )
                Column(
                    Modifier.align(Alignment.BottomCenter).padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    if (m.rating.isNotBlank()) Text("★ ${m.rating}", color = Green1, fontWeight = FontWeight.Bold)
                    Text(m.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, textAlign = TextAlign.Center)
                    Text(if (m.isSeries) "مسلسل" else "فيلم", color = TextDim, fontSize = 13.sp)
                    Spacer(Modifier.height(12.dp))
                    GreenButton("شاهد الآن", icon = Icons.Default.PlayArrow) { onPlay(m.id) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Center) {
            repeat(list.size) { i ->
                val sel = pager.currentPage == i
                val bg: Brush = if (sel) GreenBrush else SolidColor(Surface2)
                Box(Modifier.padding(3.dp).size(width = if (sel) 18.dp else 6.dp, height = 6.dp).clip(CircleShape).background(bg))
            }
        }
    }
}

@Composable
fun LibraryScreen(vm: VM, favOnly: Boolean, onOpen: (Long) -> Unit) {
    val all by vm.all.collectAsStateWithLifecycle()
    var type by remember { mutableIntStateOf(0) }
    var sort by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    val list = remember(all, type, sort, favOnly) {
        val f = all.filter { (!favOnly || it.favorite) && (type == 0 || (type == 1 && !it.isSeries) || (type == 2 && it.isSeries)) }
        when (sort) {
            1 -> f.sortedBy { it.title.lowercase() }
            2 -> f.sortedByDescending { it.rating.toFloatOrNull() ?: 0f }
            else -> f
        }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (favOnly) "المفضلة" else "قائمة المشاهدة", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.AutoMirrored.Filled.Sort, null, tint = Green1) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("الأحدث") }, onClick = { sort = 0; menu = false })
                    DropdownMenuItem(text = { Text("الاسم") }, onClick = { sort = 1; menu = false })
                    DropdownMenuItem(text = { Text("التقييم") }, onClick = { sort = 2; menu = false })
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("الكل", type == 0) { type = 0 }
            Chip("أفلام", type == 1) { type = 1 }
            Chip("مسلسلات", type == 2) { type = 2 }
        }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("مفيش حاجة هنا", color = TextDim) }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(vertical = 14.dp)
            ) {
                items(list, key = { it.id }) { m -> MediaCard(m) { onOpen(m.id) } }
            }
        }
    }
}

private fun infoLine(m: Media, eps: List<Episode>): String =
    if (m.isSeries) "${eps.map { it.season }.distinct().size} مواسم • ${eps.size} حلقة"
    else eps.firstOrNull()?.let { e ->
        listOfNotNull(
            if (e.durationMs > 0) "${e.durationMs / 60000} دقيقة" else null,
            if (e.height > 0) "${e.height}p" else null
        ).joinToString(" • ")
    } ?: ""

@Composable
private fun ActionItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, null, tint = tint)
        Text(label, fontSize = 11.sp, color = TextDim)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    if (value.isBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, color = TextDim, modifier = Modifier.width(90.dp))
        Text(value)
    }
}

@Composable
fun DetailsScreen(vm: VM, id: Long, onBack: () -> Unit, onPlay: (Long, Long) -> Unit, onPoster: (Long) -> Unit) {
    val mFlow = remember(id) { vm.media(id) }
    val eFlow = remember(id) { vm.episodes(id) }
    val m by mFlow.collectAsStateWithLifecycle(null)
    val eps by eFlow.collectAsStateWithLifecycle(emptyList())
    var tab by remember { mutableIntStateOf(0) }
    var edit by remember { mutableStateOf(false) }
    var del by remember { mutableStateOf(false) }
    var chooseSeason by remember { mutableStateOf(false) }
    var showShare by remember { mutableStateOf(false) }
    var browseSeason by remember { mutableStateOf<Int?>(null) }
    var notes by remember(m?.id) { mutableStateOf(m?.notes ?: "") }
    val open = remember { mutableStateMapOf<Int, Boolean>() }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val seasons = remember(eps) { eps.groupBy { it.season }.toSortedMap().entries.toList() }
    val media = m
    if (media == null) {
        Box(Modifier.fillMaxSize())
        return
    }

    val fileBased = media.folderUri?.startsWith("file:") == true
    // LazyColumn: بيرسم الحلقات الظاهرة بس، فالمسلسلات الطويلة تفضل سلسة
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Box(Modifier.fillMaxWidth().height(360.dp)) {
                PosterImage(media, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Bg), startY = 300f)))
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.statusBarsPadding().padding(8.dp).background(Color.Black.copy(alpha = 0.4f), CircleShape)
                ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                Column(Modifier.align(Alignment.BottomCenter).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(media.title, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text(infoLine(media, eps), color = TextDim, fontSize = 13.sp)
                    if (media.rating.isNotBlank()) Text("★ ${media.rating}", color = Green1, fontWeight = FontWeight.Bold)
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                ActionItem(if (media.favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "المفضلة",
                    if (media.favorite) Green1 else Color.White) { vm.toggleFav(media) }
                ActionItem(Icons.Default.Edit, "تعديل") { edit = true }
                ActionItem(Icons.Default.Image, "البوستر") { onPoster(media.id) }
                if (media.isSeries && media.folderUri != null) {
                    ActionItem(Icons.Default.Refresh, "تحديث") {
                        scope.launch {
                            val r = vm.rescan(media)
                            val msg = if (r == null) "معرفتش أقرا الفولدر" else "اتضاف ${r.first} حلقة، واتشال ${r.second}"
                            Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                }
                if (fileBased) ActionItem(Icons.Default.Share, "مشاركة") { showShare = true }
                if (fileBased && media.isSeries) ActionItem(Icons.Default.Add, "حلقات") { chooseSeason = true }
                ActionItem(Icons.Default.Delete, "حذف") { del = true }
            }
        }
        item {
            GreenButton(
                if (media.progress > 0f) "كمّل المشاهدة" else if (media.isSeries) "شغّل المسلسل" else "شغّل الفيلم",
                Modifier.fillMaxWidth().padding(16.dp), Icons.Default.PlayArrow
            ) {
                val t = eps.firstOrNull { !it.watched } ?: eps.firstOrNull()
                if (t != null) onPlay(media.id, t.id)
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                val tabs = buildList {
                    add(0 to "عن العمل")
                    if (media.isSeries) add(1 to "الحلقات")
                    add(2 to "ملاحظاتي")
                }
                tabs.forEach { (i, label) ->
                    Column(Modifier.clickable { tab = i }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, color = if (tab == i) Color.White else TextDim, fontWeight = FontWeight.SemiBold)
                        Box(Modifier.padding(top = 6.dp).width(36.dp).height(2.dp).background(if (tab == i) Green1 else Color.Transparent))
                    }
                }
            }
        }

        when (tab) {
            0 -> item {
                Column(Modifier.padding(16.dp)) {
                    val gs = media.genres.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                    if (gs.isNotEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            gs.forEach { Chip(it, false) {} }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    InfoRow("النوع", if (media.isSeries) "مسلسل" else "فيلم")
                    InfoRow("السنة", media.year)
                    InfoRow("التقييم", media.rating)
                    InfoRow("الجودة", eps.maxOfOrNull { it.height }?.takeIf { it > 0 }?.let { "${it}p" } ?: "")
                    InfoRow("الحجم", eps.sumOf { it.sizeBytes }.takeIf { it > 0 }?.let { fmtSize(it) } ?: "")
                }
            }
            1 -> seasons.forEach { (season, list) ->
                val expanded = open[season] ?: (season == seasons.first().key)
                item(key = "s$season") {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(14.dp))
                            .background(Surface2).clickable { open[season] = !expanded }.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الموسم $season", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("${list.size} حلقة", color = TextDim, fontSize = 12.sp)
                        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                    }
                }
                if (expanded) {
                    items(list, key = { it.id }) { e ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp))
                                .clickable { onPlay(media.id, e.id) }.padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${e.number}", color = Green1, fontWeight = FontWeight.Bold, modifier = Modifier.width(32.dp))
                            Column(Modifier.weight(1f)) {
                                Text(e.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (e.durationMs > 0) Text(fmtTime(e.durationMs), color = TextDim, fontSize = 12.sp)
                            }
                            if (e.watched) Icon(Icons.Default.Check, null, tint = Green1)
                            else if (e.positionMs > 0 && e.durationMs > 0)
                                Text("${e.positionMs * 100 / e.durationMs}%", color = TextDim, fontSize = 12.sp)
                        }
                    }
                }
            }
            else -> item {
                Column(Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = notes, onValueChange = { notes = it },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                        placeholder = { Text("اكتب ملاحظاتك هنا...") }
                    )
                    Spacer(Modifier.height(10.dp))
                    GreenButton("حفظ") { vm.update(media.copy(notes = notes)) }
                }
            }
        }
    }

    if (showShare) ShareSendDialog(vm, media, eps) { showShare = false }
    if (chooseSeason) {
        val dirSeasons = remember(media.folderUri) {
            File(Uri.parse(media.folderUri ?: "").path ?: "").listFiles()?.count { it.isDirectory } ?: 0
        }
        val top = maxOf(eps.maxOfOrNull { it.season } ?: 0, dirSeasons, 1) + 1
        AlertDialog(
            onDismissRequest = { chooseSeason = false },
            title = { Text("إضافة حلقات لأنهي موسم؟") },
            text = {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (s in 1..top) Chip("موسم $s", false) { chooseSeason = false; browseSeason = s }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { chooseSeason = false }) { Text("إلغاء") } }
        )
    }
    browseSeason?.let { s ->
        FileBrowser("اختار حلقات الموسم $s", BrowseMode.VIDEOS, Storage.defaultStart(), onDismiss = { browseSeason = null }) { files ->
            browseSeason = null
            if (!Storage.granted(ctx)) {
                Toast.makeText(ctx, "محتاج صلاحية الوصول لكل الملفات", Toast.LENGTH_LONG).show()
            } else {
                scope.launch {
                    val n = vm.addEpisodes(media, files, s)
                    Toast.makeText(ctx, if (n < 0) "مقدرتش أوصل لفولدر المسلسل" else "اتنقل $n ملف", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    if (edit) {
        var t by remember { mutableStateOf(media.title) }
        var y by remember { mutableStateOf(media.year) }
        var r by remember { mutableStateOf(media.rating) }
        var g by remember { mutableStateOf(media.genres) }
        AlertDialog(
            onDismissRequest = { edit = false },
            title = { Text("تعديل البيانات") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(t, { t = it }, label = { Text("الاسم") }, singleLine = true)
                    OutlinedTextField(y, { y = it }, label = { Text("السنة") }, singleLine = true)
                    OutlinedTextField(r, { r = it }, label = { Text("التقييم (مثلاً 8.4)") }, singleLine = true)
                    OutlinedTextField(g, { g = it }, label = { Text("التصنيفات (افصل بفاصلة)") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.update(media.copy(title = t.trim().ifEmpty { media.title }, year = y.trim(), rating = r.trim(), genres = g.trim()))
                    edit = false
                }) { Text("حفظ") }
            },
            dismissButton = { TextButton(onClick = { edit = false }) { Text("إلغاء") } }
        )
    }
    if (del) {
        AlertDialog(
            onDismissRequest = { del = false },
            title = { Text("حذف من المكتبة؟") },
            text = {
                Text(
                    if (fileBased) "«حذف مع الملفات» بيمسح فولدر العمل كله من تليفونك. «حذف من التطبيق» بيشيله من القائمة بس والملفات تفضل مكانها."
                    else "هيتشال من التطبيق بس، ملفات الفيديو هتفضل زي ما هي على تليفونك."
                )
            },
            confirmButton = {
                Row {
                    if (fileBased) TextButton(onClick = { del = false; vm.delete(media, true); onBack() }) { Text("حذف مع الملفات") }
                    TextButton(onClick = { del = false; vm.delete(media); onBack() }) { Text("حذف من التطبيق") }
                }
            },
            dismissButton = { TextButton(onClick = { del = false }) { Text("إلغاء") } }
        )
    }
}
