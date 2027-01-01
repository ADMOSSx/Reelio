package com.admoss.reelio.ui

import com.admoss.reelio.S

import com.admoss.reelio.R

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.admoss.reelio.data.Episode
import com.admoss.reelio.data.VM
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(vm: VM, mediaId: Long, episodeId: Long, onBack: () -> Unit) {
    val eps by produceState<List<Episode>?>(null, mediaId) { value = vm.episodesOnce(mediaId) }
    val list = eps
    if (list == null || list.isEmpty()) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        PlayerContent(vm, mediaId, list, episodeId, onBack)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PlayerContent(vm: VM, mediaId: Long, list: List<Episode>, episodeId: Long, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as Activity
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val exo = remember {
        ExoPlayer.Builder(ctx)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build().apply {
            val start = list.indexOfFirst { it.id == episodeId }.coerceAtLeast(0)
            setMediaItems(list.map { buildItem(it) })
            val e = list[start]
            seekTo(start, if (e.watched) 0L else e.positionMs)
            prepare()
            playWhenReady = true
        }
    }

    // الحالات اللي بتتغير نادراً بس هي اللي في المستوى ده. الوقت والموضع ليهم composable لوحدهم
    // عشان الشاشة كلها ماتتعملش recompose كل ربع ثانية.
    var playing by remember { mutableStateOf(true) }
    var index by remember { mutableIntStateOf(exo.currentMediaItemIndex) }
    var tracks by remember { mutableStateOf(exo.currentTracks) }
    var show by remember { mutableStateOf(true) }
    var zoom by remember { mutableIntStateOf(0) }
    var settings by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1f) }
    val lastTouch = remember { longArrayOf(System.currentTimeMillis()) }
    val touch: () -> Unit = { lastTouch[0] = System.currentTimeMillis() }

    val pickSub = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) scope.launch {
            val i = exo.currentMediaItemIndex.coerceIn(0, list.lastIndex)
            val r = vm.setSubtitle(list[i].id, u)
            if (r != null) {
                val p = exo.currentPosition
                exo.replaceMediaItem(i, buildItem(list[i].copy(subUri = r.first, subMime = r.second)))
                exo.seekTo(i, p)
                Toast.makeText(ctx, S(R.string.k124), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(ctx, S(R.string.k125), Toast.LENGTH_SHORT).show()
            }
        }
    }

    // لما تخرج من التطبيق الفيديو يقف ومكانك يتحفظ
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        exo.pause()
        val i = exo.currentMediaItemIndex.coerceIn(0, list.lastIndex)
        vm.saveProgress(mediaId, list[i].id, exo.currentPosition, exo.duration.coerceAtLeast(0L))
    }

    DisposableEffect(Unit) {
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val ctrl = WindowCompat.getInsetsController(activity.window, view)
        ctrl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctrl.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ctrl.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    DisposableEffect(exo) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { index = exo.currentMediaItemIndex }
            override fun onTracksChanged(t: Tracks) { tracks = t }
        }
        exo.addListener(l)
        onDispose { exo.removeListener(l) }
    }

    DisposableEffect(exo) {
        onDispose {
            val i = exo.currentMediaItemIndex.coerceIn(0, list.lastIndex)
            vm.saveProgress(mediaId, list[i].id, exo.currentPosition, exo.duration.coerceAtLeast(0L))
            exo.release()
        }
    }

    // حفظ التقدم كل 5 ثواني من غير أي state بيتغير (يعني من غير recompose)
    LaunchedEffect(exo) {
        while (true) {
            delay(5000)
            val d = exo.duration
            if (d > 0) {
                val i = exo.currentMediaItemIndex.coerceIn(0, list.lastIndex)
                vm.saveProgress(mediaId, list[i].id, exo.currentPosition, d)
            }
        }
    }

    // إخفاء الأزرار تلقائي بعد 3.5 ثانية من آخر لمسة (من غير state بيتغير مع كل لمسة)
    LaunchedEffect(show, playing) {
        if (show && playing) {
            touch()
            while (true) {
                delay(500)
                if (System.currentTimeMillis() - lastTouch[0] > 3500) {
                    show = false
                    break
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).displayCutoutPadding()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    player = exo
                    keepScreenOn = true
                }
            },
            update = {
                it.resizeMode = when (zoom) {
                    0 -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    1 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
            }
        )

        // طبقة اللمس: لمسة = إظهار/إخفاء، لمسة مزدوجة = تقديم/ترجيع 10 ثواني
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(
                    onTap = { show = !show; touch() },
                    onDoubleTap = { o ->
                        val d = if (o.x < size.width / 2) -10_000L else 10_000L
                        exo.seekTo((exo.currentPosition + d).coerceIn(0L, exo.duration.coerceAtLeast(0L)))
                        touch()
                    }
                )
            }
        )

        AnimatedVisibility(visible = show, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth().height(100.dp)
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
                )
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                    Text(
                        list[index.coerceIn(0, list.lastIndex)].name, color = Color.White,
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(170.dp)
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                )
                VolumePill(Modifier.align(Alignment.CenterEnd).padding(end = 24.dp), touch)

                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp)) {
                    SeekRow(exo, touch)
                    Row(
                        Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RoundBtn(Icons.Default.AspectRatio, 38.dp) { zoom = (zoom + 1) % 3; touch() }
                        RoundBtn(Icons.Default.SkipPrevious, 38.dp, enabled = list.size > 1) { exo.seekToPreviousMediaItem(); touch() }
                        RoundBtn(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, 58.dp) {
                            if (exo.isPlaying) exo.pause() else exo.play()
                            touch()
                        }
                        RoundBtn(Icons.Default.SkipNext, 38.dp, enabled = list.size > 1) { exo.seekToNextMediaItem(); touch() }
                        RoundBtn(Icons.Default.Settings, 38.dp) { settings = true }
                    }
                }
            }
        }
    }

    if (settings) {
        val audio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        val text = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }
        AppDialog(
            onDismissRequest = { settings = false },
            confirmButton = { TextButton(onClick = { settings = false }) { Text(S(R.string.k126)) } },
            title = { Text(S(R.string.k127)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(S(R.string.k128), fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                            Chip("${s}x", speed == s) { speed = s; exo.setPlaybackSpeed(s) }
                        }
                    }
                    if (audio.isNotEmpty()) {
                        Text(S(R.string.k129), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                        audio.forEach { g ->
                            for (i in 0 until g.length) {
                                TrackRow(trackLabel(g.getTrackFormat(i), i), g.isTrackSelected(i)) {
                                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                        .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                                }
                            }
                        }
                    }
                    Text(S(R.string.k130), fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                    TextButton(onClick = { pickSub.launch(arrayOf("*/*")) }) { Text(S(R.string.k131)) }
                    TrackRow(S(R.string.k132), text.none { it.isSelected }) {
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                    }
                    text.forEach { g ->
                        for (i in 0 until g.length) {
                            TrackRow(trackLabel(g.getTrackFormat(i), i), g.isTrackSelected(i)) {
                                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i)).build()
                            }
                        }
                    }
                }
            }
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private fun buildItem(e: Episode): MediaItem {
    val b = MediaItem.Builder().setUri(e.uri).setMediaId(e.id.toString())
    val s = e.subUri
    if (s != null) {
        b.setSubtitleConfigurations(
            listOf(
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(s))
                    .setMimeType(e.subMime ?: "application/x-subrip")
                    .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                    .build()
            )
        )
    }
    return b.build()
}

private fun trackLabel(f: Format, i: Int): String = f.label ?: f.language ?: "Track ${i + 1}"

@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@Composable
private fun RoundBtn(icon: ImageVector, size: Dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(size).alpha(if (enabled) 1f else 0.4f).clip(CircleShape)
            .background(Color.White.copy(alpha = 0.92f)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = Color.Black, modifier = Modifier.size(size * 0.5f))
    }
}

/** صف الوقت + شريط التقدم: هو الوحيد اللي بيتحدث كل 250ms، وبيقف لوحده لما الأزرار تختفي */
@Composable
private fun SeekRow(exo: ExoPlayer, touch: () -> Unit) {
    var pos by remember { mutableLongStateOf(exo.currentPosition) }
    var dur by remember { mutableLongStateOf(exo.duration.coerceAtLeast(0L)) }
    var drag by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(exo) {
        while (true) {
            if (drag == null) {
                pos = exo.currentPosition
                dur = exo.duration.coerceAtLeast(0L)
            }
            delay(250)
        }
    }
    val d = drag
    val frac = d ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val shown = if (d != null) (d * dur).toLong() else pos
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(fmtTime(shown), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        SeekBar(
            frac,
            onSeek = { drag = it; touch() },
            onDone = {
                drag?.let { f -> exo.seekTo((f * dur).toLong()) }
                drag = null
            },
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp)
        )
        Text(fmtTime(dur), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SeekBar(frac: Float, onSeek: (Float) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    var w by remember { mutableFloatStateOf(1f) }
    Box(
        modifier.height(28.dp).onSizeChanged { w = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { o -> onSeek((o.x / w).coerceIn(0f, 1f)); onDone() }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { o -> onSeek((o.x / w).coerceIn(0f, 1f)) },
                    onDragEnd = { onDone() },
                    onDragCancel = { onDone() }
                ) { change, _ -> onSeek((change.position.x / w).coerceIn(0f, 1f)) }
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(2.dp)))
        Box(Modifier.fillMaxWidth(frac).height(3.dp).background(Color.White, RoundedCornerShape(2.dp)))
        Box(
            Modifier.offset { IntOffset((frac * (w - 14.dp.toPx())).roundToInt(), 0) }
                .size(14.dp).background(Color.White, CircleShape)
        )
    }
}

@Composable
private fun VolumePill(modifier: Modifier, touch: () -> Unit) {
    val ctx = LocalContext.current
    val am = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var v by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max) }
    var h by remember { mutableIntStateOf(1) }
    fun set(f: Float) {
        v = f.coerceIn(0f, 1f)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).roundToInt(), 0)
        touch()
    }
    Column(
        modifier.width(40.dp).height(200.dp).clip(RoundedCornerShape(20.dp))
            .background(Color.Gray.copy(alpha = 0.55f)).padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.weight(1f).fillMaxWidth().onSizeChanged { h = it.height.coerceAtLeast(1) }
                .pointerInput(Unit) { detectTapGestures { o -> set(1f - o.y / h) } }
                .pointerInput(Unit) { detectVerticalDragGestures { change, _ -> set(1f - change.position.y / h) } },
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(Modifier.width(5.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.35f), RoundedCornerShape(3.dp)))
            Box(Modifier.width(5.dp).fillMaxHeight(v).background(Color.White, RoundedCornerShape(3.dp)))
        }
        Spacer(Modifier.height(8.dp))
        Icon(
            if (v <= 0f) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
            null, tint = Color.White, modifier = Modifier.size(20.dp)
        )
    }
}
