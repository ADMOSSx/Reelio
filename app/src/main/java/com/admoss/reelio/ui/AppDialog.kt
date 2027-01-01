package com.admoss.reelio.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.admoss.reelio.Dir

/** النافذة المنبثقة الموحّدة: حواف كبيرة، شريط أخضر، وأزرار واضحة بعرض النافذة */
@Composable
fun AppDialog(
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    text: (@Composable () -> Unit)? = null,
    dismissButton: (@Composable () -> Unit)? = null
) {
    Dialog(onDismissRequest = onDismissRequest) {
        Dir {
            Surface(
                shape = RoundedCornerShape(30.dp), color = Surface1, contentColor = Color.White,
                border = BorderStroke(1.dp, Green1.copy(alpha = 0.22f))
            ) {
                Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(width = 44.dp, height = 5.dp).clip(RoundedCornerShape(3.dp)).background(GreenBrush))
                    Spacer(Modifier.height(16.dp))
                    ProvideTextStyle(TextStyle(fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center)) {
                        title()
                    }
                    if (text != null) {
                        Spacer(Modifier.height(14.dp))
                        Box(Modifier.weight(1f, fill = false).fillMaxWidth()) { text() }
                    }
                    Spacer(Modifier.height(18.dp))
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Green1.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) { confirmButton() }
                    if (dismissButton != null) {
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Surface2),
                            contentAlignment = Alignment.Center
                        ) { dismissButton() }
                    }
                }
            }
        }
    }
}
