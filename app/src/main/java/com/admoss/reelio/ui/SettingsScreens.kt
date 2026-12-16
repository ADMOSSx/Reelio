package com.admoss.reelio.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sync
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
import com.admoss.reelio.AppLocale
import com.admoss.reelio.R
import com.admoss.reelio.S
import com.admoss.reelio.data.VM

private const val DEVELOPER = "ADMOSS"
private const val REPO_URL = "https://github.com/ADMOSSx/Reelio"

private fun openUrl(ctx: Context, url: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        Toast.makeText(ctx, S(R.string.cant_open_link), Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = TextDim, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp, top = 8.dp))
}

@Composable
private fun NavRow(icon: ImageVector, tint: Color, title: String, subtitle: String?, onClick: () -> Unit) {
    GlassCard(Modifier.fillMaxWidth(), onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBubble(icon, tint, 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Bold)
                if (subtitle != null) Text(subtitle, color = TextDim, fontSize = 12.sp)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextDim)
        }
    }
}

/** الإعدادات: اللغة، المكتبة، وحول التطبيق */
@Composable
fun SettingsScreen(vm: VM, onBack: () -> Unit, onAbout: () -> Unit, onScan: () -> Unit, onChangeLibrary: () -> Unit) {
    val ctx = LocalContext.current
    val lib by vm.library.collectAsStateWithLifecycle()
    val current = remember { AppLocale.mode(ctx) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
            Text(S(R.string.settings_title), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SectionLabel(S(R.string.language))
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Default.Language, Cyan, 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(S(R.string.language), fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(6.dp))
                listOf("system" to R.string.lang_system, "ar" to R.string.lang_arabic, "en" to R.string.lang_english).forEach { (code, label) ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable {
                            if (code != current) {
                                AppLocale.set(ctx, code)
                                (ctx as? Activity)?.recreate()
                            }
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = code == current, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        Text(S(label))
                    }
                }
            }
            SectionLabel(S(R.string.library))
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconBubble(Icons.Default.Folder, Green1, 42.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(S(R.string.library), fontWeight = FontWeight.Bold)
                        Text(lib ?: S(R.string.library_none), color = TextDim, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                GreenButton(S(R.string.scan_folder), Modifier.fillMaxWidth(), Icons.Default.Sync, onScan)
                TextButton(onClick = onChangeLibrary, modifier = Modifier.fillMaxWidth()) { Text(S(R.string.change_library)) }
            }
            SectionLabel(S(R.string.about_title))
            NavRow(Icons.Default.Info, Violet, S(R.string.about), S(R.string.about_sub), onAbout)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun versionText(ctx: Context): String {
    return try {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        @Suppress("DEPRECATION")
        val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toString() else info.versionCode.toString()
        S(R.string.version_fmt, info.versionName ?: "?", code)
    } catch (e: Exception) {
        "?"
    }
}

/** حول التطبيق: الإصدار، المبرمج، لينكات GitHub، والتراخيص */
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var showLicenses by remember { mutableStateOf(false) }
    val libs = remember {
        listOf(
            "Jetpack Compose & AndroidX", "Media3 / ExoPlayer", "Room", "CameraX", "Coil", "ZXing", "Kotlin & Coroutines"
        )
    }
    GlowBackground(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) }
                Text(S(R.string.about_title), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                PulseRings(Modifier.size(200.dp)) {
                    Box(
                        Modifier.size(92.dp).background(Brush.linearGradient(listOf(Green1, Green2)), CircleShape),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Default.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(52.dp)) }
                }
                Text("Reelio", fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, color = Green1)
                Text(S(R.string.tagline), color = TextDim, textAlign = TextAlign.Center)
                Box(Modifier.clip(RoundedCornerShape(14.dp)).background(Surface2).padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(versionText(ctx), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(6.dp))
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(Icons.Default.Person, Green1, 42.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(S(R.string.developer), color = TextDim, fontSize = 12.sp)
                            Text(DEVELOPER, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        }
                    }
                }
                NavRow(Icons.Default.Code, Cyan, S(R.string.github), REPO_URL.removePrefix("https://")) { openUrl(ctx, REPO_URL) }
                NavRow(Icons.Default.NewReleases, Amber, S(R.string.releases), S(R.string.releases_sub)) { openUrl(ctx, "$REPO_URL/releases") }
                NavRow(Icons.Default.BugReport, Violet, S(R.string.report), S(R.string.report_sub)) { openUrl(ctx, "$REPO_URL/issues") }
                GlassCard(Modifier.fillMaxWidth(), onClick = { showLicenses = !showLicenses }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconBubble(Icons.Default.Info, TextDim, 42.dp)
                        Spacer(Modifier.width(12.dp))
                        Text(S(R.string.licenses), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Icon(if (showLicenses) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = TextDim)
                    }
                    if (showLicenses) {
                        Spacer(Modifier.height(8.dp))
                        libs.forEach {
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Text(it, modifier = Modifier.weight(1f), fontSize = 13.sp)
                                Text("Apache 2.0", color = TextDim, fontSize = 12.sp)
                            }
                        }
                    }
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.Top) {
                        IconBubble(Icons.Default.Security, Green1, 42.dp)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text(S(R.string.privacy_title), fontWeight = FontWeight.Bold)
                            Text(S(R.string.privacy_body), color = TextDim, fontSize = 12.sp)
                        }
                    }
                }
                Text(S(R.string.made_by, DEVELOPER), color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(vertical = 14.dp))
            }
        }
    }
}
