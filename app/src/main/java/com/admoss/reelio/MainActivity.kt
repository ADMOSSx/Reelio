package com.admoss.reelio

import android.net.Uri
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
import androidx.compose.material.icons.filled.Movie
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
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.admoss.reelio.data.Importer
import com.admoss.reelio.data.VM
import com.admoss.reelio.ui.*
import kotlinx.coroutines.launch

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

@Composable
fun App(vm: VM = viewModel()) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var showAdd by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pair<Boolean, Uri>?>(null) }
    var posterAsk by remember { mutableStateOf<Long?>(null) }
    var adding by remember { mutableStateOf(false) }

    val pickMovie = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
        if (u != null) pending = false to u
    }
    val pickSeries = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { u ->
        if (u != null) pending = true to u
    }
    val longArg = { name: String -> navArgument(name) { type = NavType.LongType } }

    NavHost(nav, startDestination = "home") {
        composable("home") {
            WithBar("home", nav, { showAdd = true }) {
                HomeScreen(
                    vm,
                    onOpen = { nav.navigate("details/$it") },
                    onPlay = { id -> scope.launch { vm.startEpisode(id)?.let { nav.navigate("player/$id/$it") } } },
                    onAdd = { showAdd = true }
                )
            }
        }
        composable("library") {
            WithBar("library", nav, { showAdd = true }) { LibraryScreen(vm, false) { nav.navigate("details/$it") } }
        }
        composable("favs") {
            WithBar("favs", nav, { showAdd = true }) { LibraryScreen(vm, true) { nav.navigate("details/$it") } }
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

    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("إضافة جديد") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    GreenButton("إضافة فيلم (ملف)", Modifier.fillMaxWidth(), Icons.Default.Movie) {
                        showAdd = false
                        pickMovie.launch(arrayOf("video/*"))
                    }
                    GreenButton("إضافة مسلسل (فولدر)", Modifier.fillMaxWidth(), Icons.Default.VideoLibrary) {
                        showAdd = false
                        pickSeries.launch(null)
                    }
                    Text("المسلسل: اختار الفولدر الرئيسي، والفولدرات اللي جواه بتبقى المواسم.", color = TextDim)
                }
            },
            confirmButton = {}
        )
    }

    pending?.let { (isSeries, uri) ->
        var title by remember(uri) { mutableStateOf(Importer.defaultTitle(ctx, uri, isSeries)) }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (isSeries) "اسم المسلسل" else "اسم الفيلم") },
            text = { OutlinedTextField(title, { title = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    adding = true
                    scope.launch {
                        try {
                            val id = vm.add(uri, isSeries, title.trim().ifEmpty { "بدون اسم" })
                            adding = false
                            posterAsk = id
                        } catch (e: Exception) {
                            adding = false
                            Toast.makeText(ctx, "حصلت مشكلة وقت الإضافة", Toast.LENGTH_LONG).show()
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

    if (adding) {
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator(color = Green1) }
    }
}
