package com.admoss.reelio

import android.Manifest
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
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ReelioTheme {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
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
    data object Settings : Flow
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
                    onSettings = { flow = Flow.Settings }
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

        Flow.Menu -> AlertDialog(
            onDismissRequest = { flow = null },
            title = { Text("إضافة جديد") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GreenButton("إضافة فيلم", Modifier.fillMaxWidth(), Icons.Default.Movie) { ensure { flow = Flow.BrowseMovie } }
                    GreenButton("إضافة مسلسل (فولدر)", Modifier.fillMaxWidth(), Icons.Default.VideoLibrary) { ensure { flow = Flow.BrowseSeries } }
                    GreenButton("مسلسل جديد فاضي", Modifier.fillMaxWidth(), Icons.Default.CreateNewFolder) { ensure { flow = Flow.NewSeries } }
                    GreenButton("استقبال من تليفون تاني", Modifier.fillMaxWidth(), Icons.Default.Share) { ensure { flow = Flow.Receive } }
                    library?.let { Text("المكتبة: $it", color = TextDim, fontSize = 11.sp) }
                    Row {
                        TextButton(onClick = { flow = null; pickMovie.launch(arrayOf("video/*")) }) { Text("فيلم من غير نقل") }
                        TextButton(onClick = { flow = null; pickSeries.launch(null) }) { Text("مسلسل من غير نقل") }
                    }
                }
            },
            confirmButton = {}
        )

        Flow.Permission -> AlertDialog(
            onDismissRequest = { flow = null },
            title = { Text("صلاحية الملفات") },
            text = {
                Text("عشان Reelio ينقل ويرتب ملفاتك في فولدر واحد، محتاج صلاحية «الوصول لكل الملفات». هتفتحلك شاشة الإعدادات: فعّل الزرار وارجع للتطبيق.")
            },
            confirmButton = {
                TextButton(onClick = {
                    if (Build.VERSION.SDK_INT >= 30) {
                        try {
                            ctx.startActivity(Storage.settingsIntent(ctx))
                        } catch (e: ActivityNotFoundException) {
                            toast("افتح إعدادات التطبيق وفعّل «الوصول لكل الملفات»")
                        }
                    } else {
                        permLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    }
                }) { Text("فتح الإعدادات") }
            },
            dismissButton = { TextButton(onClick = { flow = null }) { Text("إلغاء") } }
        )

        Flow.Setup -> AlertDialog(
            onDismissRequest = { flow = null },
            title = { Text("إنشاء مكتبة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(setupName, { setupName = it }, label = { Text("اسم الفولدر") }, singleLine = true)
                    Text("المكان: ${setupParent.path}", color = TextDim, fontSize = 12.sp)
                    TextButton(onClick = { flow = Flow.SetupBrowse }) { Text("تغيير المكان") }
                    Text("هيتعمل جواه فولدرين: ${Lib.MOVIES} و ${Lib.SERIES}", color = TextDim, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        busy = "جاري الإنشاء..."
                        val ok = vm.createLibrary(setupParent, setupName.trim().ifEmpty { "Reelio" })
                        busy = null
                        if (ok) flow = Flow.Menu else toast("معرفتش أعمل الفولدر في المكان ده")
                    }
                }) { Text("إنشاء") }
            },
            dismissButton = { TextButton(onClick = { flow = null }) { Text("إلغاء") } }
        )

        Flow.SetupBrowse -> FileBrowser("اختار مكان المكتبة", BrowseMode.DIR, setupParent, onDismiss = { flow = Flow.Setup }) { picked ->
            setupParent = picked[0]
            flow = Flow.Setup
        }

        Flow.Settings -> AlertDialog(
            onDismissRequest = { flow = null },
            title = { Text("المكتبة") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(library ?: "لسه مفيش مكتبة", color = TextDim, fontSize = 13.sp)
                    GreenButton("فحص الفولدر وإضافة الجديد", Modifier.fillMaxWidth()) {
                        if (library == null || !granted) {
                            ensure { }
                        } else {
                            scope.launch {
                                busy = "جاري الفحص..."
                                val n = vm.scanLibrary()
                                busy = null
                                flow = null
                                toast(if (n < 0) "مفيش مكتبة" else "اتضاف $n عنصر")
                            }
                        }
                    }
                    TextButton(onClick = { flow = if (granted) Flow.Setup else Flow.Permission }) { Text("إنشاء / تغيير المكتبة") }
                }
            },
            confirmButton = { TextButton(onClick = { flow = null }) { Text("تم") } }
        )

        Flow.BrowseMovie -> FileBrowser("اختار الفيلم (أو أكتر)", BrowseMode.VIDEOS, Storage.defaultStart(), onDismiss = { flow = null }) { files ->
            if (files.size == 1) {
                flow = Flow.NameMovie(files[0])
            } else {
                flow = null
                scope.launch {
                    busy = "جاري النقل..."
                    var n = 0
                    files.forEach { if (vm.addMovieFile(it, Importer.clean(it.name)) != null) n++ }
                    busy = null
                    toast("اتضاف $n فيلم")
                }
            }
        }

        is Flow.NameMovie -> {
            var t by remember(f.file) { mutableStateOf(Importer.clean(f.file.name)) }
            AlertDialog(
                onDismissRequest = { flow = null },
                title = { Text("اسم الفيلم") },
                text = { OutlinedTextField(t, { t = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        flow = null
                        scope.launch {
                            busy = "جاري النقل..."
                            val id = vm.addMovieFile(f.file, t.trim().ifEmpty { "بدون اسم" })
                            busy = null
                            if (id != null) posterAsk = id else toast("معرفتش أنقل الملف")
                        }
                    }) { Text("إضافة") }
                },
                dismissButton = { TextButton(onClick = { flow = null }) { Text("إلغاء") } }
            )
        }

        Flow.BrowseSeries -> FileBrowser("اختار فولدر المسلسل", BrowseMode.DIR, Storage.defaultStart(), onDismiss = { flow = null }) { picked ->
            val dir = picked[0]
            val why = vm.unsafeReason(dir)
            val n = if (why == null) Lib.countVideos(dir) else 0
            when {
                why != null -> toast(why)
                n == 0 -> toast("مفيش فيديوهات في الفولدر ده")
                else -> flow = Flow.NameSeries(dir, n)
            }
        }

        is Flow.NameSeries -> {
            var t by remember(f.dir) { mutableStateOf(Importer.clean(f.dir.name)) }
            AlertDialog(
                onDismissRequest = { flow = null },
                title = { Text("اسم المسلسل") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(t, { t = it }, singleLine = true)
                        Text("هيتنقل ${f.videos} فيديو من:\n${f.dir.path}\nإلى: ${library}/${Lib.SERIES}", color = TextDim, fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        flow = null
                        scope.launch {
                            busy = "جاري النقل..."
                            val id = vm.addSeriesDir(f.dir, t.trim().ifEmpty { "بدون اسم" })
                            busy = null
                            if (id != null) posterAsk = id else toast("معرفتش أنقل الفولدر")
                        }
                    }) { Text("نقل وإضافة") }
                },
                dismissButton = { TextButton(onClick = { flow = null }) { Text("إلغاء") } }
            )
        }

        Flow.Receive -> ShareReceiveDialog(vm, onClose = { flow = null }, onDone = { ids -> flow = null; if (ids.size == 1) nav.navigate("details/${ids[0]}") else nav.navigate("library") })

        Flow.NewSeries -> {
            var t by remember { mutableStateOf("") }
            var seasons by remember { mutableStateOf("1") }
            AlertDialog(
                onDismissRequest = { flow = null },
                title = { Text("مسلسل جديد") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(t, { t = it }, label = { Text("اسم المسلسل") }, singleLine = true)
                        OutlinedTextField(seasons, { seasons = it.filter { c -> c.isDigit() }.take(2) }, label = { Text("عدد المواسم") }, singleLine = true)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val name = t.trim()
                        if (name.isEmpty()) {
                            toast("اكتب اسم المسلسل")
                        } else {
                            flow = null
                            scope.launch {
                                val id = vm.createSeries(name, seasons.toIntOrNull() ?: 1)
                                if (id != null) nav.navigate("details/$id") else toast("معرفتش أعمل الفولدر")
                            }
                        }
                    }) { Text("إنشاء") }
                },
                dismissButton = { TextButton(onClick = { flow = null }) { Text("إلغاء") } }
            )
        }
    }

    // ---------------- الإضافة بدون نقل (ملفات تفضل في مكانها) ----------------
    pending?.let { (isSeries, uri) ->
        var title by remember(uri) { mutableStateOf(Importer.defaultTitle(ctx, uri, isSeries)) }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (isSeries) "اسم المسلسل" else "اسم الفيلم") },
            text = { OutlinedTextField(title, { title = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    busy = "جاري الإضافة..."
                    scope.launch {
                        try {
                            val id = vm.add(uri, isSeries, title.trim().ifEmpty { "بدون اسم" })
                            busy = null
                            posterAsk = id
                        } catch (e: Exception) {
                            busy = null
                            toast("حصلت مشكلة وقت الإضافة")
                        }
                    }
                }) { Text("إضافة") }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("إلغاء") } }
        )
    }

    posterAsk?.let { id ->
        AlertDialog(
            onDismissRequest = { posterAsk = null },
            title = { Text("بوستر العمل") },
            text = { Text("عايز تنزل بوستر من جوجل؟") },
            confirmButton = { TextButton(onClick = { posterAsk = null; nav.navigate("poster/$id") }) { Text("نزّل") } },
            dismissButton = { TextButton(onClick = { posterAsk = null }) { Text("تخطي") } }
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
