package com.admoss.reelio.ui

import android.util.Base64
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.admoss.reelio.data.VM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

private const val UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

private fun download(u: String): ByteArray? = try {
    if (u.startsWith("data:")) {
        Base64.decode(u.substringAfter("base64,"), Base64.DEFAULT)
    } else {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.setRequestProperty("User-Agent", UA)
        c.inputStream.use { it.readBytes() }
    }
} catch (e: Exception) {
    null
}

@Composable
fun PosterPicker(vm: VM, mediaId: Long, onDone: () -> Unit) {
    val flow = remember(mediaId) { vm.media(mediaId) }
    val m by flow.collectAsStateWithLifecycle(null)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val webRef = remember { arrayOfNulls<WebView>(1) }
    var candidate by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            val bytes = withContext(Dispatchers.IO) {
                try { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } } catch (e: Exception) { null }
            }
            val ok = bytes != null && vm.setPosterBytes(mediaId, bytes)
            busy = false
            if (ok) onDone() else Toast.makeText(ctx, "الصورة دي مش شغالة، جرب غيرها", Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler {
        val w = webRef[0]
        if (w != null && w.canGoBack()) w.goBack() else onDone()
    }
    DisposableEffect(Unit) { onDispose { webRef[0]?.destroy() } }

    val title = m?.title
    if (title == null) {
        Box(Modifier.fillMaxSize())
        return
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                Text("بوستر: $title", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = { gallery.launch("image/*") }) { Text("من المعرض") }
            }
            Text(
                "افتح الصورة اللي عاجباك الأول، وبعدين اضغط عليها ضغطة طويلة واختار \"استخدم\".",
                color = TextDim, fontSize = 12.sp,
                modifier = Modifier.fillMaxWidth().background(Surface1).padding(10.dp)
            )
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { c ->
                    WebView(c).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.userAgentString = UA
                        webViewClient = WebViewClient()
                        setOnLongClickListener {
                            val r = hitTestResult
                            val ex = r.extra
                            if ((r.type == WebView.HitTestResult.IMAGE_TYPE ||
                                        r.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) && ex != null
                            ) {
                                candidate = ex
                                true
                            } else false
                        }
                        loadUrl("https://www.google.com/search?tbm=isch&q=" + URLEncoder.encode("$title poster", "UTF-8"))
                        webRef[0] = this
                    }
                }
            )
        }
        if (busy) {
            Box(Modifier.fillMaxSize().background(Bg.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Green1)
            }
        }
    }

    candidate?.let { url ->
        AlertDialog(
            onDismissRequest = { candidate = null },
            title = { Text("استخدم الصورة كبوستر؟") },
            confirmButton = {
                TextButton(onClick = {
                    candidate = null
                    busy = true
                    scope.launch {
                        val bytes = withContext(Dispatchers.IO) { download(url) }
                        val ok = bytes != null && vm.setPosterBytes(mediaId, bytes)
                        busy = false
                        if (ok) onDone()
                        else Toast.makeText(ctx, "معرفتش أنزل الصورة، افتحها الأول أو جرب غيرها", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("استخدم") }
            },
            dismissButton = { TextButton(onClick = { candidate = null }) { Text("إلغاء") } }
        )
    }
}
