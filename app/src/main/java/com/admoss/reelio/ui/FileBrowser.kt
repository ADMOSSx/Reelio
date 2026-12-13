package com.admoss.reelio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.admoss.reelio.data.Importer
import com.admoss.reelio.data.Storage
import java.io.File

enum class BrowseMode { DIR, VIDEOS }

/** متصفح ملفات بسيط جوه التطبيق: اختيار فولدر أو ملفات فيديو من أي مكان (بما فيه Download) */
@Composable
fun FileBrowser(title: String, mode: BrowseMode, start: File, onDismiss: () -> Unit, onPick: (List<File>) -> Unit) {
    val ctx = LocalContext.current
    var dir by remember { mutableStateOf(start) }
    val selected = remember { mutableStateListOf<File>() }
    val roots = remember { Storage.roots(ctx) }
    val entries = remember(dir) {
        val all = (dir.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }
        val dirs = all.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
        val files = if (mode == BrowseMode.VIDEOS)
            all.filter { it.isFile && Importer.isVideoName(it.name) }.sortedBy { it.name.lowercase() }
        else emptyList()
        dirs + files
    }
    val atRoot = roots.any { it.second.path == dir.path }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Color.White) {
                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, null) }
                        Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        roots.forEach { (label, f) -> Chip(label, false) { dir = f } }
                        Chip("Download", false) { dir = File(Storage.internal(), "Download") }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            enabled = !atRoot && dir.parentFile != null,
                            onClick = { dir.parentFile?.let { dir = it } }
                        ) { Icon(Icons.Default.ArrowUpward, null) }
                        Text(dir.path, color = TextDim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    if (entries.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text("الفولدر فاضي أو مفيش صلاحية", color = TextDim)
                        }
                    } else {
                        LazyColumn(Modifier.weight(1f)) {
                            items(entries, key = { it.path }) { f ->
                                val isDir = f.isDirectory
                                Row(
                                    Modifier.fillMaxWidth().clickable {
                                        if (isDir) dir = f
                                        else if (selected.contains(f)) selected.remove(f)
                                        else selected.add(f)
                                    }.padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(if (isDir) Icons.Default.Folder else Icons.Default.VideoFile, null, tint = if (isDir) Green1 else Color.White)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (!isDir) Text(fmtSize(f.length()), color = TextDim, fontSize = 12.sp)
                                    }
                                    if (!isDir) Checkbox(checked = selected.contains(f), onCheckedChange = null)
                                }
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth().background(Surface1).padding(12.dp)) {
                        if (mode == BrowseMode.DIR) {
                            GreenButton("اختار الفولدر ده", Modifier.fillMaxWidth()) { onPick(listOf(dir)) }
                        } else {
                            GreenButton(
                                if (selected.isEmpty()) "اختار فيديو واحد أو أكتر" else "إضافة ${selected.size}",
                                Modifier.fillMaxWidth()
                            ) { if (selected.isNotEmpty()) onPick(selected.toList()) }
                        }
                    }
                }
            }
        }
    }
}
