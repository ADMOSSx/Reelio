package com.admoss.reelio

import android.Manifest
import android.content.Context
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.admoss.reelio.data.Importer
import com.admoss.reelio.data.Lib
import com.admoss.reelio.data.Storage
import com.admoss.reelio.data.VM
import com.admoss.reelio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ReelioTheme {
                Dir {
                    Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Color.White) { App() }
                }
            }
        }
    }
}

@Composable
private fun WithBar(cur: String, nav: NavHostController, onAdd: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) { content() }
        BottomBar(cur, { r -> nav.navigate(r) { popUpTo("home"); launchSingleTop = true } }, onAdd)
    }
}

private sealed interface Flow {
    data object Menu : Flow
    data object Permission : Flow
    data object Setup : Flow
    data object SetupBrowse : Flow
    data object BrowseMovie : Flow
    data object BrowseSeries : Flow
    data object NewSeries : Flow
    data object Receive : Flow
    data class NameMovie(val file: File) : Flow
    data class NameSeries(val dir: File, val videos: Int) : Flow
}

@Composable
fun App(vm: VM = viewModel()) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val library by vm.library.collectAsStateWithLifecycle()

    var granted by remember { mutableStateOf(Storage.granted(ctx)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = Storage.granted(ctx) }

    var flow by remember { mutableStateOf<Flow?>(null) }
    var pending by remember { mutableStateOf<Pair<Boolean, Uri>?>(null) } // الإضافة بدون نقل
    var posterAsk by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    var setupName by remember { mutableStateOf("Reelio") }
    var setupParent by remember { mutableStateOf(Storage.internal()) }

    val toast = { msg: String -> Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show() }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = Storage.granted(ctx)
    }
    val pickMovie = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) pending = false to u
    }
    val pickSeries = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        if (u != null) pending = true to u
    }
    val longArg = { name: String -> navArgument(name) { type = NavType.LongType } }

    // لازم صلاحية الملفات ومكتبة Reelio قبل أي إضافة منظمة
    val ensure: (() -> Unit) -> Unit = { block ->
        if (!granted) flow = Flow.Permission
        else if (library == null) flow = Flow.Setup
        else block()
    }

    LaunchedEffect(granted) {
        if (granted && flow == Flow.Permission) flow = if (library == null) Flow.Setup else Flow.Menu
    }

    val openMenu = { flow = Flow.Menu }

    NavHost(nav, startDestination = "home") {
        composable("home") {
            WithBar("home", nav, openMenu) {
                HomeScreen(
                    vm,
                    onOpen = { nav.navigate("details/$it") },
                    onPlay = { id -> scope.launch { vm.startEpisode(id)?.let { nav.navigate("player/$id/$it") } } },
                    onAdd = openMenu,
                    onSettings = { nav.navigate("settings") }
                )
            }
        }
        composable("library") {
            WithBar("library", nav, openMenu) { LibraryScreen(vm, false) { nav.navigate("details/$it") } }
        }
        composable("share") {
            WithBar("share", nav, openMenu) {
                ShareScreen(vm, onSend = { nav.navigate("send") }, onReceive = { ensure { flow = Flow.Receive } })
            }
        }
        composable("send") { SendPickerScreen(vm) { nav.popBackStack() } }
        composable("settings") {
            SettingsScreen(
                vm,
                onBack = { nav.popBackStack() },
                onAbout = { nav.navigate("about") },
                onScan = {
                    if (library == null || !granted) {
                        ensure { }
                    } else {
                        scope.launch {
                            busy = S(R.string.k001)
                            val n = vm.scanLibrary()
                            busy = null
                            toast(if (n < 0) S(R.string.k002) else S(R.string.k003, n))
                        }
                    }
                },
                onChangeLibrary = { flow = if (granted) Flow.Setup else Flow.Permission }
            )
        }
        composable("about") { AboutScreen { nav.popBackStack() } }
        composable("favs") {
            WithBar("favs", nav, openMenu) { LibraryScreen(vm, true) { nav.navigate("details/$it") } }
        }
        composable("details/{id}", arguments = listOf(longArg("id"))) { e ->
            DetailsScreen(
                vm, e.arguments!!.getLong("id"),
                onBack = { nav.popBackStack() },
                onPlay = { m, ep -> nav.navigate("player/$m/$ep") },
                onPoster = { nav.navigate("poster/$it") }
            )
        }
        composable("player/{m}/{e}", arguments = listOf(longArg("m"), longArg("e"))) { b ->
            PlayerScreen(vm, b.arguments!!.getLong("m"), b.arguments!!.getLong("e")) { nav.popBackStack() }
        }
        composable("poster/{id}", arguments = listOf(longArg("id"))) { e ->
            PosterPicker(vm, e.arguments!!.getLong("id")) { nav.popBackStack() }
        }
    }

    // ---------------- الفلو المنظم (مكتبة Reelio) ----------------
    when (val f = flow) {
        null -> {}

        Flow.Menu -> AddSheet(
            library = library,
            onDismiss = { flow = null },
            onMovie = { ensure { flow = Flow.BrowseMovie } },
            onSeries = { ensure { flow = Flow.BrowseSeries } },
            onNew = { ensure { flow = Flow.NewSeries } },
            onReceive = { ensure { flow = Flow.Receive } },
            onMovieInPlace = { flow = null; pickMovie.launch(arrayOf("video/*")) },
            onSeriesInPlace = { flow = null; pickSeries.launch(null) }
        )

        Flow.Permission -> AppDialog(
            onDismissRequest = { flow = null },
            title = { Text(S(R.string.k004)) },
            text = {
                Text(S(R.string.k005))
            },
            confirmButton = {
                TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 30) {
                        try {
                            ctx.startActivity(Storage.settingsIntent(ctx))
                        } catch (e: ActivityNotFoundException) {
                            toast(S(R.string.k006))
                        }
                    } else {
                        permLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                }) { Text(S(R.string.k007)) }
            },
            dismissButton = { TextButton(onClick = { flow = null }) { Text(S(R.string.k008)) } }
        )

        Flow.Setup -> AppDialog(
            onDismissRequest = { flow = null },
            title = { Text(S(R.string.k009)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(setupName, { setupName = it }, label = { Text(S(R.string.k010)) }, singleLine = true)
                    Text(S(R.string.k011, setupParent.path), color = TextDim, fontSize = 12.sp)
                    TextButton(onClick = { flow = Flow.SetupBrowse }) { Text(S(R.string.k012)) }
                    Text(S(R.string.k013, Lib.MOVIES, Lib.SERIES), color = TextDim, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        busy = S(R.string.k014)
                        val ok = vm.createLibrary(setupParent, setupName.trim().ifEmpty { "Reelio" })
                        busy = null
                        if (ok) flow = Flow.Menu else toast(S(R.string.k015))
                    }
                }) { Text(S(R.string.k016)) }
            },
            dismissButton = { TextButton(onClick = { flow = null }) { Text(S(R.string.k008)) } }
        )

        Flow.SetupBrowse -> FileBrowser(S(R.string.k017), BrowseMode.DIR, setupParent, onDismiss = { flow = Flow.Setup }) { picked ->
            setupParent = picked[0]
            flow = Flow.Setup
        }

        Flow.BrowseMovie -> FileBrowser(S(R.string.k018), BrowseMode.VIDEOS, Storage.defaultStart(), onDismiss = { flow = null }) { files ->
            if (files.size == 1) {
                flow = Flow.NameMovie(files[0])
            } else {
                flow = null
                scope.launch {
                    busy = S(R.string.k019)
                    var n = 0
                    files.forEach { if (vm.addMovieFile(it, Importer.clean(it.name)) != null) n++ }
                    busy = null
                    toast(S(R.string.k020, n))
                }
            }
        }

        is Flow.NameMovie -> {
            var t by remember(f.file) { mutableStateOf(Importer.clean(f.file.name)) }
            AppDialog(
                onDismissRequest = { flow = null },
                title = { Text(S(R.string.k021)) },
                text = { OutlinedTextField(t, { t = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        flow = null
                        scope.launch {
                            busy = S(R.string.k019)
                            val id = vm.addMovieFile(f.file, t.trim().ifEmpty { S(R.string.k022) })
                            busy = null
                            if (id != null) posterAsk = id else toast(S(R.string.k023))
                        }
                    }) { Text(S(R.string.k024)) }
                },
                dismissButton = { TextButton(onClick = { flow = null }) { Text(S(R.string.k008)) } }
            )
        }

        Flow.BrowseSeries -> FileBrowser(S(R.string.k025), BrowseMode.DIR, Storage.defaultStart(), onDismiss = { flow = null }) { picked ->
            val dir = picked[0]
            flow = null
            scope.launch {
            val why = vm.unsafeReason(dir)
            val n = if (why == null) withContext(Dispatchers.IO) { Lib.countVideos(dir) } else 0
            when {
                why != null -> toast(why)
                n == 0 -> toast(S(R.string.k026))
                else -> flow = Flow.NameSeries(dir, n)
            }
            }
        }

        is Flow.NameSeries -> {
            var t by remember(f.dir) { mutableStateOf(Importer.clean(f.dir.name)) }
            AppDialog(
                onDismissRequest = { flow = null },
                title = { Text(S(R.string.k027)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(t, { t = it }, singleLine = true)
                        Text(S(R.string.k028, f.videos, f.dir.path, library, Lib.SERIES), color = TextDim, fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        flow = null
                        scope.launch {
                            busy = S(R.string.k019)
                            val id = vm.addSeriesDir(f.dir, t.trim().ifEmpty { S(R.string.k022) })
                            busy = null
                            if (id != null) posterAsk = id else toast(S(R.string.k029))
                        }
                    }) { Text(S(R.string.k030)) }
                },
                dismissButton = { TextButton(onClick = { flow = null }) { Text(S(R.string.k008)) } }
            )
        }

        Flow.Receive -> ShareReceiveDialog(vm, onClose = { flow = null }, onDone = { ids -> flow = null; if (ids.size == 1) nav.navigate("details/${ids[0]}") else nav.navigate("library") })

        Flow.NewSeries -> {
            var t by remember { mutableStateOf("") }
            var seasons by remember { mutableStateOf("1") }
            AppDialog(
                onDismissRequest = { flow = null },
                title = { Text(S(R.string.k031)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(t, { t = it }, label = { Text(S(R.string.k027)) }, singleLine = true)
                        OutlinedTextField(seasons, { seasons = it.filter { c -> c.isDigit() }.take(2) }, label = { Text(S(R.string.k032)) }, singleLine = true)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val name = t.trim()
                        if (name.isEmpty()) {
                            toast(S(R.string.k033))
                        } else {
                            flow = null
                            scope.launch {
                                val id = vm.createSeries(name, seasons.toIntOrNull() ?: 1)
                                if (id != null) nav.navigate("details/$id") else toast(S(R.string.k034))
                            }
                        }
                    }) { Text(S(R.string.k016)) }
                },
                dismissButton = { TextButton(onClick = { flow = null }) { Text(S(R.string.k008)) } }
            )
        }
    }

    // ---------------- الإضافة بدون نقل (ملفات تفضل في مكانها) ----------------
    pending?.let { (isSeries, uri) ->
        var title by remember(uri) { mutableStateOf(Importer.defaultTitle(ctx, uri, isSeries)) }
        AppDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (isSeries) S(R.string.k027) else S(R.string.k021)) },
            text = { OutlinedTextField(title, { title = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    busy = S(R.string.k035)
                    scope.launch {
                        try {
                            val id = vm.add(uri, isSeries, title.trim().ifEmpty { S(R.string.k022) })
                            busy = null
                            posterAsk = id
                        } catch (e: Exception) {
                            busy = null
                            toast(S(R.string.k036))
                        }
                    }
                }) { Text(S(R.string.k024)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(S(R.string.k008)) } }
        )
    }

    posterAsk?.let { id ->
        AppDialog(
            onDismissRequest = { posterAsk = null },
            title = { Text(S(R.string.k037)) },
            text = { Text(S(R.string.k038)) },
            confirmButton = { TextButton(onClick = { posterAsk = null; nav.navigate("poster/$id") }) { Text(S(R.string.k039)) } },
            dismissButton = { TextButton(onClick = { posterAsk = null }) { Text(S(R.string.k040)) } }
        )
    }

    busy?.let { msg ->
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CircularProgressIndicator(color = Green1)
                Text(msg)
            }
        }
    }
}
