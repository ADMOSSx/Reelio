package com.admoss.reelio.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** خلفية بتوهّج أخضر خفيف من فوق */
@Composable
fun GlowBackground(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.background(Brush.verticalGradient(listOf(Green1.copy(alpha = 0.16f), Bg), endY = 900f)), content = content)
}

/** كارت زجاجي: خلفية داكنة وحدود رفيعة */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier, accent: Boolean = false, onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier.clip(shape).background(Surface1)
            .border(1.dp, if (accent) Green1.copy(alpha = 0.5f) else Color.White.copy(alpha = 0.07f), shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(16.dp),
        content = content
    )
}

@Composable
fun IconBubble(icon: ImageVector, tint: Color, size: Dp = 44.dp) {
    Box(Modifier.size(size).background(tint.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

/** مربع إجراء ملوّن بأيقونة وعنوان ووصف */
@Composable
fun ActionTile(icon: ImageVector, title: String, subtitle: String, tint: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier.clip(shape)
            .background(Brush.linearGradient(listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0.06f))))
            .border(1.dp, tint.copy(alpha = 0.30f), shape)
            .clickable(onClick = onClick).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(Modifier.size(44.dp).background(tint, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.Black, modifier = Modifier.size(24.dp))
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
            Text(subtitle, color = TextDim, fontSize = 11.sp, maxLines = 2)
        }
    }
}

/** حلقات نبض متحركة حوالين المحتوى */
@Composable
fun PulseRings(modifier: Modifier = Modifier, color: Color = Green1, content: @Composable BoxScope.() -> Unit) {
    val t = rememberInfiniteTransition(label = "rings")
    val p by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "p")
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            val maxR = size.minDimension / 2
            for (i in 0..2) {
                val q = (p + i / 3f) % 1f
                drawCircle(color.copy(alpha = (1f - q) * 0.35f), radius = maxR * (0.35f + 0.65f * q), style = Stroke(2.dp.toPx()))
            }
        }
        content()
    }
}

/** إطار QR بتوهّج نابض */
@Composable
fun QrFrame(content: @Composable () -> Unit) {
    val t = rememberInfiniteTransition(label = "qr")
    val a by t.animateFloat(0.25f, 0.85f, infiniteRepeatable(tween(1400), RepeatMode.Reverse), label = "a")
    Box(Modifier.border(3.dp, Green1.copy(alpha = a), RoundedCornerShape(30.dp)).padding(8.dp)) { content() }
}

/** خطوات: جهّز ← امسح ← انقل */
@Composable
fun Stepper(steps: List<String>, current: Int) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        steps.forEachIndexed { i, label ->
            val done = i < current
            val active = i == current
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(28.dp).background(if (done || active) Green1 else Surface2, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (done) Icon(Icons.Default.Check, null, tint = Color.Black, modifier = Modifier.size(16.dp))
                    else Text("${i + 1}", color = if (active) Color.Black else TextDim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                Text(label, fontSize = 11.sp, color = if (done || active) Color.White else TextDim)
            }
        }
    }
}
