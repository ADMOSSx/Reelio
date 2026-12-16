package com.admoss.reelio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.admoss.reelio.data.Media
import java.io.File
import java.util.Locale

val Bg = Color(0xFF0F1412)
val Surface1 = Color(0xFF1A201D)
val Surface2 = Color(0xFF252C28)
val Green1 = Color(0xFF5BE39B)
val Green2 = Color(0xFF2DB872)
val TextDim = Color(0xFF9AA5A0)
val Cyan = Color(0xFF4DD0E1)
val Amber = Color(0xFFFFC857)
val Violet = Color(0xFFB388FF)
val GreenBrush: Brush = Brush.horizontalGradient(listOf(Green1, Green2))

fun fmtTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.US, "%02d:%02d", m, sec)
}

fun fmtSize(b: Long): String =
    if (b >= (1L shl 30)) String.format(Locale.US, "%.2f GB", b / 1073741824.0)
    else String.format(Locale.US, "%d MB", b / 1048576)

@Composable
fun ReelioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Green1, onPrimary = Color.Black, background = Bg, onBackground = Color.White,
            surface = Surface1, onSurface = Color.White, surfaceVariant = Surface2
        ),
        content = content
    )
}

@Composable
fun PosterImage(m: Media, modifier: Modifier = Modifier) {
    val p = m.poster
    Box(modifier.background(Surface2)) {
        if (p != null) {
            AsyncImage(
                model = File(p), contentDescription = m.title,
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()
            )
        } else {
            Text(
                m.title.take(1), color = Green1, fontSize = 40.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

@Composable
fun GreenButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, onClick: () -> Unit) {
    Box(
        modifier.clip(RoundedCornerShape(24.dp)).background(GreenBrush)
            .clickable(onClick = onClick).padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Icon(icon, null, tint = Color.Black, modifier = Modifier.size(18.dp))
            Text(text, color = Color.Black, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg: Brush = if (selected) GreenBrush else SolidColor(Surface2)
    Box(
        Modifier.clip(RoundedCornerShape(20.dp)).background(bg).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(text, color = if (selected) Color.Black else Color.White, fontSize = 13.sp)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text, fontWeight = FontWeight.Bold, fontSize = 18.sp,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

@Composable
fun BottomBar(current: String, onNav: (String) -> Unit, onAdd: () -> Unit) {
    val items = listOf(
        "home" to Icons.Default.Home,
        "library" to Icons.Default.VideoLibrary,
        "share" to Icons.Default.Share,
        "favs" to Icons.Default.Favorite,
        "add" to Icons.Default.Add
    )
    Row(
        Modifier.fillMaxWidth()
            .background(Surface1, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
            .navigationBarsPadding().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        items.forEach { (route, icon) ->
            val sel = route == current
            Box(
                Modifier.size(if (sel) 52.dp else 44.dp).clip(CircleShape)
                    .then(if (sel) Modifier.background(GreenBrush) else Modifier)
                    .clickable { if (route == "add") onAdd() else onNav(route) },
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, null, tint = if (sel) Color.Black else TextDim)
            }
        }
    }
}
