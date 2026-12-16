package com.admoss.reelio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun InPlaceRow(icon: ImageVector, title: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(16.dp)).background(Surface2).clickable(onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, tint = TextDim, modifier = Modifier.size(20.dp))
        Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** قايمة الإضافة: أربع مربعات ملونة + خيارات «من غير نقل» */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSheet(
    library: String?, onDismiss: () -> Unit,
    onMovie: () -> Unit, onSeries: () -> Unit, onNew: () -> Unit, onReceive: () -> Unit,
    onMovieInPlace: () -> Unit, onSeriesInPlace: () -> Unit
) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = state, containerColor = Surface1, contentColor = Color.White) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                    .padding(horizontal = 16.dp).padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("إضافة", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                        Text("اختار إزاي تضيف أعمالك", color = TextDim, fontSize = 13.sp)
                    }
                    library?.let {
                        Row(
                            Modifier.clip(RoundedCornerShape(14.dp)).background(Surface2).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Folder, null, tint = Green1, modifier = Modifier.size(16.dp))
                            Text(
                                it.substringAfterLast('/').ifEmpty { it }, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 110.dp)
                            )
                        }
                    }
                }
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionTile(Icons.Default.Movie, "إضافة فيلم", "اختار ملف وهنرتبه في مكتبتك", Green1, Modifier.weight(1f).fillMaxHeight(), onMovie)
                    ActionTile(Icons.Default.VideoLibrary, "إضافة مسلسل", "فولدر بمواسمه وحلقاته", Cyan, Modifier.weight(1f).fillMaxHeight(), onSeries)
                }
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionTile(Icons.Default.CreateNewFolder, "مسلسل جديد", "فولدرات فاضية تضيف فيها حلقاتك", Amber, Modifier.weight(1f).fillMaxHeight(), onNew)
                    ActionTile(Icons.Default.CloudDownload, "استقبال", "من تليفون تاني بالـ QR", Violet, Modifier.weight(1f).fillMaxHeight(), onReceive)
                }
                Text("من غير نقل (الملف يفضل في مكانه)", color = TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    InPlaceRow(Icons.Default.Movie, "فيلم", Modifier.weight(1f), onMovieInPlace)
                    InPlaceRow(Icons.Default.VideoLibrary, "مسلسل", Modifier.weight(1f), onSeriesInPlace)
                }
            }
        }
    }
}
