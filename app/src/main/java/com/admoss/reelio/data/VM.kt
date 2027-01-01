package com.admoss.reelio.data

import com.admoss.reelio.S

import com.admoss.reelio.R

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import com.admoss.reelio.share.ReceivedBundle
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import kotlin.math.roundToInt

data class HistoryEntry(val send: Boolean, val title: String, val bytes: Long, val time: Long)

class VM(app: Application) : AndroidViewModel(app) {
    private val ctx: Context = app.applicationContext
    private val dao = AppDb.get(ctx).dao()

    val all: StateFlow<List<Media>> =
        dao.allMedia().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recent: StateFlow<List<Media>> =
        dao.recent().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ================= مكتبة Reelio المنظمة (فولدرات حقيقية على الذاكرة) =================
    private val prefs = ctx.getSharedPreferences("reelio", Context.MODE_PRIVATE)
    private val _library = MutableStateFlow(prefs.getString("library", null))
    val library: StateFlow<String?> = _library

    private fun loadHistory(): List<HistoryEntry> = try {
        val a = JSONArray(prefs.getString("history", "[]"))
        (0 until a.length()).map {
            val o = a.getJSONObject(it)
            HistoryEntry(o.getBoolean("s"), o.getString("t"), o.getLong("b"), o.getLong("w"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<HistoryEntry>> = _history

    fun addHistory(e: HistoryEntry) {
        val l = (listOf(e) + _history.value).take(30)
        _history.value = l
        val arr = JSONArray()
        l.forEach { arr.put(JSONObject().put("s", it.send).put("t", it.title).put("b", it.bytes).put("w", it.time)) }
        prefs.edit().putString("history", arr.toString()).apply()
    }

    fun libRoot(): File? = _library.value?.let { File(it) }?.takeIf { it.isDirectory }
    fun unsafeReason(src: File): String? {
        val r = libRoot() ?: return S(R.string.k047)
        return Lib.unsafeReason(src, r, Storage.roots(ctx).map { it.second })
    }

    suspend fun createLibrary(parent: File, name: String): Boolean = withContext(Dispatchers.IO) {
        val r = Lib.create(parent, name) ?: return@withContext false
        prefs.edit().putString("library", r.absolutePath).apply()
        _library.value = r.absolutePath
        true
    }

    /** ينقل الفيلم لـ Movies/اسم الفيلم/ ومعاه الترجمة ويعمل له بوستر من لقطة */
    suspend fun addMovieFile(src: File, title: String): Long? = withContext(Dispatchers.IO) {
        val root = libRoot() ?: return@withContext null
        val parentUri = src.parentFile?.let { Uri.fromFile(it).toString() }
        dao.allOnce().firstOrNull { !it.isSeries && it.folderUri == parentUri }?.let { return@withContext it.id }
        val dir = Lib.uniqueDir(File(root, Lib.MOVIES), Lib.safe(title))
        if (!dir.mkdirs()) return@withContext null
        val dst = File(dir, src.name)
        if (!Lib.move(src, dst)) { dir.delete(); return@withContext null }
        Lib.moveSubsFor(src, dir)
        val subs = dir.listFiles()?.filter { Importer.isSubName(it.name) } ?: emptyList()
        val ep = Importer.fileEpisode(ctx, dst, 1, 1, subs)
        val id = dao.insert(Media(title = title, isSeries = false, folderUri = Uri.fromFile(dir).toString()))
        dao.insertEpisodes(listOf(ep.copy(mediaId = id)))
        Importer.saveFrame(ctx, Uri.fromFile(dst), File(dir, "poster.jpg"))?.let { dao.setPoster(id, it) }
        id
    }

    /** ينقل محتوى فولدر المسلسل لـ Series/اسم المسلسل/ ويرتب الحلقات السايبة في Season N */
    suspend fun addSeriesDir(src: File, title: String): Long? = withContext(Dispatchers.IO) {
        val root = libRoot() ?: return@withContext null
        val seriesRoot = File(root, Lib.SERIES)
        val inPlace = src.parentFile?.canonicalFile == seriesRoot.canonicalFile
        val srcUri = Uri.fromFile(src).toString()
        dao.allOnce().firstOrNull { it.folderUri == srcUri }?.let { return@withContext it.id }
        val dest = if (inPlace) src else Lib.uniqueDir(seriesRoot, Lib.safe(title))
        if (!inPlace) {
            if (!dest.mkdirs()) return@withContext null
            src.listFiles()?.forEach { c ->
                if (!c.name.startsWith(".")) Lib.move(c, File(dest, c.name))
            }
            if (src.listFiles().isNullOrEmpty()) src.delete()
        }
        Lib.normalizeSeasons(dest)
        val eps = Importer.scanSeriesFiles(ctx, dest)
        val id = dao.insert(Media(title = title, isSeries = true, folderUri = Uri.fromFile(dest).toString()))
        dao.insertEpisodes(eps.map { it.copy(mediaId = id) })
        eps.firstOrNull()?.let { first ->
            Importer.saveFrame(ctx, Uri.parse(first.uri), File(dest, "poster.jpg"))?.let { dao.setPoster(id, it) }
        }
        id
    }

    /** مسلسل جديد فاضي: Series/الاسم/Season 1..N */
    suspend fun createSeries(title: String, seasons: Int): Long? = withContext(Dispatchers.IO) {
        val root = libRoot() ?: return@withContext null
        val dir = Lib.uniqueDir(File(root, Lib.SERIES), Lib.safe(title))
        if (!dir.mkdirs()) return@withContext null
        repeat(seasons.coerceIn(1, 40)) { File(dir, "Season ${it + 1}").mkdirs() }
        dao.insert(Media(title = title, isSeries = true, folderUri = Uri.fromFile(dir).toString()))
    }

    /** ينقل حلقات لموسم معين في مسلسل من مكتبة Reelio ويحدّث القائمة */
    suspend fun addEpisodes(m: Media, files: List<File>, season: Int): Int = withContext(Dispatchers.IO) {
        val base = m.folderUri?.takeIf { it.startsWith("file:") }?.let { File(Uri.parse(it).path ?: "") }
        if (base == null || !base.isDirectory) return@withContext -1
        val sd = File(base, "Season $season")
        sd.mkdirs()
        var n = 0
        for (f in files) {
            if (Lib.move(f, Lib.uniqueFile(sd, f.name))) {
                Lib.moveSubsFor(f, sd)
                n++
            }
        }
        rescan(m)
        n
    }

    /** يمسح فولدر Reelio ويضيف أي فيلم أو مسلسل مش موجود في التطبيق (مفيد بعد مسح التطبيق) */
    suspend fun scanLibrary(): Int = withContext(Dispatchers.IO) {
        val root = libRoot() ?: return@withContext -1
        val existing = dao.allOnce().mapNotNull { it.folderUri }.toSet()
        var added = 0
        File(root, Lib.MOVIES).listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.forEach { d ->
            val uri = Uri.fromFile(d).toString()
            if (uri in existing) return@forEach
            val kids = d.listFiles()?.toList() ?: emptyList()
            val video = kids.filter { Importer.isVideoName(it.name) }.minByOrNull { it.name } ?: return@forEach
            val ep = Importer.fileEpisode(ctx, video, 1, 1, kids.filter { Importer.isSubName(it.name) })
            val poster = Importer.findPoster(d) ?: Importer.saveFrame(ctx, Uri.fromFile(video), File(d, "poster.jpg"))
            val id = dao.insert(Media(title = d.name, isSeries = false, folderUri = uri, poster = poster))
            dao.insertEpisodes(listOf(ep.copy(mediaId = id)))
            added++
        }
        File(root, Lib.SERIES).listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }?.forEach { d ->
            val uri = Uri.fromFile(d).toString()
            if (uri in existing) return@forEach
            val eps = Importer.scanSeriesFiles(ctx, d)
            val poster = Importer.findPoster(d)
                ?: eps.firstOrNull()?.let { Importer.saveFrame(ctx, Uri.parse(it.uri), File(d, "poster.jpg")) }
            val id = dao.insert(Media(title = d.name, isSeries = true, folderUri = uri, poster = poster))
            dao.insertEpisodes(eps.map { it.copy(mediaId = id) })
            added++
        }
        added
    }

    /** بعد ما الاستقبال يخلص: ينقل الملفات من فولدر الانتظار لمكانها في المكتبة ويضيفها للقايمة */
    suspend fun finishReceive(b: ReceivedBundle): List<Long> = withContext(Dispatchers.IO) {
        val root = libRoot() ?: return@withContext emptyList()
        val ids = ArrayList<Long>()
        for (r in b.items) {
            val srcDir = File(b.stage, r.index.toString())
            val parent = File(root, if (r.series) Lib.SERIES else Lib.MOVIES)
            val base = Lib.safe(r.title)
            val dest = if (r.series) File(parent, base) else Lib.uniqueDir(parent, base)
            dest.mkdirs()
            for (f in r.files) {
                val src = File(srcDir, f.rel)
                if (!src.exists()) continue
                var target = File(dest, f.rel)
                if (target.exists()) {
                    if (target.length() == f.size) { src.delete(); continue }
                    target = Lib.uniqueFile(target.parentFile ?: dest, target.name)
                }
                Lib.move(src, target)
            }
            importLibraryDir(dest, r.series, r.title)?.let { ids.add(it) }
        }
        // امسح فولدر الانتظار بس لو كل الملفات اتنقلت
        if (b.stage.walkTopDown().none { it.isFile }) b.stage.deleteRecursively()
        ids
    }

    private suspend fun importLibraryDir(d: File, series: Boolean, title: String): Long? {
        val uri = Uri.fromFile(d).toString()
        val existing = dao.allOnce().firstOrNull { it.folderUri == uri }
        if (existing != null) {
            rescan(existing)
            return existing.id
        }
        return if (series) {
            val eps = Importer.scanSeriesFiles(ctx, d)
            val poster = Importer.findPoster(d)
                ?: eps.firstOrNull()?.let { Importer.saveFrame(ctx, Uri.parse(it.uri), File(d, "poster.jpg")) }
            val id = dao.insert(Media(title = title, isSeries = true, folderUri = uri, poster = poster))
            dao.insertEpisodes(eps.map { it.copy(mediaId = id) })
            id
        } else {
            val kids = d.listFiles()?.toList() ?: emptyList()
            val video = kids.filter { Importer.isVideoName(it.name) }.minByOrNull { it.name } ?: return null
            val ep = Importer.fileEpisode(ctx, video, 1, 1, kids.filter { Importer.isSubName(it.name) })
            val poster = Importer.findPoster(d) ?: Importer.saveFrame(ctx, Uri.fromFile(video), File(d, "poster.jpg"))
            val id = dao.insert(Media(title = title, isSeries = false, folderUri = uri, poster = poster))
            dao.insertEpisodes(listOf(ep.copy(mediaId = id)))
            id
        }
    }

    fun media(id: Long) = dao.media(id)
    fun episodes(id: Long) = dao.episodes(id)
    suspend fun episodesOnce(id: Long) = dao.episodesOnce(id)

    private fun posterFile(id: Long): File {
        val d = File(ctx.filesDir, "posters")
        d.mkdirs()
        return File(d, "${id}_${System.currentTimeMillis()}.jpg")
    }

    /** يضيف فيلم (ملف واحد) أو مسلسل (فولدر) ويرجّع id العمل */
    suspend fun add(uri: Uri, isSeries: Boolean, title: String): Long = withContext(Dispatchers.IO) {
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (e: Exception) { }
        val eps = if (isSeries) Importer.scanSeries(ctx, uri) else listOf(Importer.single(ctx, uri))
        val id = dao.insert(Media(title = title, isSeries = isSeries, folderUri = if (isSeries) uri.toString() else null))
        dao.insertEpisodes(eps.map { it.copy(mediaId = id) })
        eps.firstOrNull()?.let { first ->
            Importer.saveFrame(ctx, Uri.parse(first.uri), posterFile(id))?.let { dao.setPoster(id, it) }
        }
        id
    }

    suspend fun setPosterBytes(id: Long, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > 1600) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return@withContext false
        val bmp = Importer.downscale(decoded)
        val cur = dao.mediaOnce(id)
        val old = cur?.poster
        val folder = cur?.folderUri?.takeIf { it.startsWith("file:") }?.let { File(Uri.parse(it).path ?: "") }?.takeIf { it.isDirectory }
        val f = if (folder != null) {
            folder.listFiles()?.filter { it.name.startsWith("poster") }?.forEach { it.delete() }
            File(folder, "poster_${System.currentTimeMillis()}.jpg")
        } else posterFile(id)
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        dao.setPoster(id, f.absolutePath)
        if (old != null && old != f.absolutePath) File(old).delete()
        true
    }

    fun toggleFav(m: Media) = viewModelScope.launch { dao.update(m.copy(favorite = !m.favorite)) }
    fun update(m: Media) = viewModelScope.launch { dao.update(m) }
    fun delete(m: Media, files: Boolean = false) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            if (files) {
                val dir = m.folderUri?.takeIf { it.startsWith("file:") }?.let { File(Uri.parse(it).path ?: "") }
                val root = libRoot()
                if (dir != null && root != null && dir.canonicalPath.startsWith(root.canonicalPath + "/")) dir.deleteRecursively()
            } else {
                m.poster?.let { if (it.startsWith(ctx.filesDir.absolutePath)) File(it).delete() }
            }
        }
        dao.delete(m)
    }

    fun saveProgress(mediaId: Long, epId: Long, pos: Long, dur: Long) = viewModelScope.launch {
        if (dur <= 0) return@launch
        dao.saveProgress(epId, pos, dur, pos > dur * 0.92)
        dao.touch(mediaId, System.currentTimeMillis(), (pos.toFloat() / dur).coerceIn(0f, 1f))
    }

    /** يرجّع (حلقات اتضافت، حلقات اتشالت) أو null لو الفولدر مش متاح */
    suspend fun rescan(m: Media): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        val tree = m.folderUri ?: return@withContext null
        val old = dao.episodesOnce(m.id)
        val oldByUri = old.associateBy { it.uri }
        val fresh = if (tree.startsWith("file:")) Importer.scanSeriesFiles(ctx, File(Uri.parse(tree).path ?: ""), oldByUri)
        else Importer.scanSeries(ctx, Uri.parse(tree), oldByUri)
        if (fresh.isEmpty()) return@withContext null
        val freshUris = fresh.map { it.uri }.toSet()
        val added = fresh.filter { it.uri !in oldByUri }
        dao.insertEpisodes(added.map { it.copy(mediaId = m.id) })
        fresh.forEach { f ->
            val o = oldByUri[f.uri]
            if (o != null && o.subUri == null && f.subUri != null) {
                dao.updateEpisode(o.copy(subUri = f.subUri, subMime = f.subMime))
            }
        }
        val gone = old.filter { it.uri !in freshUris }.map { it.id }
        if (gone.isNotEmpty()) dao.deleteEpisodes(gone)
        added.size to gone.size
    }

    /** يحفظ ملف ترجمة للحلقة ويرجّع (uri, mime) */
    suspend fun setSubtitle(epId: Long, uri: Uri): Pair<String, String>? = withContext(Dispatchers.IO) {
        val name = DocumentFile.fromSingleUri(ctx, uri)?.name
        val imp = Importer.importSubtitle(ctx, uri, name) ?: return@withContext null
        val e = dao.episode(epId) ?: return@withContext null
        dao.updateEpisode(e.copy(subUri = imp.first, subMime = imp.second))
        imp
    }

    suspend fun startEpisode(mediaId: Long): Long? {
        val l = dao.episodesOnce(mediaId)
        return (l.firstOrNull { !it.watched } ?: l.firstOrNull())?.id
    }
}

object Importer {
    private val exts = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "3gp", "flv", "wmv")
    private val subExts = setOf("srt", "vtt", "ass", "ssa")
    private val sxe = Regex("[Ss](\\d{1,2})[ ._-]*[Ee](\\d{1,3})")
    private val nxn = Regex("(?<!\\d)(\\d{1,2})[xX](\\d{2,3})")
    private val epOnly = Regex("(?i)(?<![a-z])(?:episode|ep|e|حلقة|الحلقة)[ ._-]*(\\d{1,3})")
    private val seasonName = Regex("(?i)(?<![a-z])(?:season|s|موسم|الموسم)[ ._-]*(\\d{1,2})")

    fun clean(name: String): String =
        name.substringBeforeLast('.').replace('.', ' ').replace('_', ' ')
            .replace(Regex("\\s+"), " ").trim()

    fun defaultTitle(ctx: Context, uri: Uri, series: Boolean): String {
        val n = if (series) DocumentFile.fromTreeUri(ctx, uri)?.name
        else DocumentFile.fromSingleUri(ctx, uri)?.name
        return clean(n ?: "")
    }

    /** تصغير الصورة (أقصى ضلع 900px) عشان التحميل والتمرير يبقوا أسرع */
    fun downscale(b: Bitmap, maxSide: Int = 900): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= maxSide) return b
        val s = maxSide.toFloat() / m
        return Bitmap.createScaledBitmap(b, (b.width * s).roundToInt().coerceAtLeast(1), (b.height * s).roundToInt().coerceAtLeast(1), true)
    }

    fun meta(ctx: Context, uri: Uri): Pair<Long, Int> {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            d to h
        } catch (e: Exception) {
            0L to 0
        } finally {
            r.release()
        }
    }

    /** ينسخ الترجمة لتخزين التطبيق ويحوّلها UTF-8 (الترجمات العربية القديمة بتبقى windows-1256) */
    fun importSubtitle(ctx: Context, uri: Uri, name: String?): Pair<String, String>? {
        return try {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
            val text = try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString()
            } catch (e: CharacterCodingException) {
                String(bytes, charset("windows-1256"))
            }
            val ext = (name ?: "").substringAfterLast('.', "").lowercase().let { if (it in subExts) it else "srt" }
            val mime = when (ext) {
                "vtt" -> "text/vtt"
                "ass", "ssa" -> "text/x-ssa"
                else -> "application/x-subrip"
            }
            val dir = File(ctx.filesDir, "subs")
            dir.mkdirs()
            val f = File(dir, "${System.nanoTime()}.$ext")
            f.writeText(text.removePrefix("\uFEFF"), Charsets.UTF_8)
            Uri.fromFile(f).toString() to mime
        } catch (e: Exception) {
            null
        }
    }

    fun single(ctx: Context, uri: Uri): Episode {
        val f = DocumentFile.fromSingleUri(ctx, uri)
        val (d, h) = meta(ctx, uri)
        return Episode(
            mediaId = 0, season = 1, number = 1, name = clean(f?.name ?: "Movie"),
            uri = uri.toString(), durationMs = d, sizeBytes = f?.length() ?: 0L, height = h
        )
    }

    // ---- فحص الفولدر: استعلام واحد لكل فولدر بدل استعلام لكل ملف (أسرع بكتير) ----
    private class Child(val docId: String, val uri: Uri, val name: String, val mime: String, val size: Long) {
        val isDir: Boolean get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
    }

    private class Draft(val c: Child, val season: Int, val number: Int, val sub: Child?)

    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase()
    private fun isVideo(c: Child) = !c.isDir && (c.mime.startsWith("video/") || ext(c.name) in exts)
    private fun isSub(c: Child) = !c.isDir && ext(c.name) in subExts

    private fun listChildren(ctx: Context, tree: Uri, parentDocId: String): List<Child> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parentDocId)
        val proj = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        val out = ArrayList<Child>()
        try {
            ctx.contentResolver.query(childrenUri, proj, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    out.add(
                        Child(
                            id, DocumentsContract.buildDocumentUriUsingTree(tree, id),
                            c.getString(1) ?: "", c.getString(2) ?: "", if (c.isNull(3)) 0L else c.getLong(3)
                        )
                    )
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    /** known = الحلقات الموجودة بالفعل (للتحديث): بنتخطى قراءة بياناتها ونجيب الترجمة بس لو ناقصة */
    suspend fun scanSeries(ctx: Context, tree: Uri, known: Map<String, Episode> = emptyMap()): List<Episode> =
        coroutineScope {
            val rootId = try {
                DocumentsContract.getTreeDocumentId(tree)
            } catch (e: Exception) {
                return@coroutineScope emptyList<Episode>()
            }
            val drafts = ArrayList<Draft>()
            val children = listChildren(ctx, tree, rootId)

            fun collect(files: List<Child>, season: Int, siblings: List<Child>) {
                val subs = siblings.filter { isSub(it) }
                files.sortedBy { it.name }.forEachIndexed { i, f ->
                    var s = season
                    var e = i + 1
                    val m1 = sxe.find(f.name)
                    val m2 = nxn.find(f.name)
                    val m3 = epOnly.find(f.name)
                    when {
                        m1 != null -> { s = m1.groupValues[1].toInt(); e = m1.groupValues[2].toInt() }
                        m2 != null -> { s = m2.groupValues[1].toInt(); e = m2.groupValues[2].toInt() }
                        m3 != null -> { e = m3.groupValues[1].toInt() }
                    }
                    val base = f.name.substringBeforeLast('.')
                    val sub = subs.firstOrNull { it.name.substringBeforeLast('.').equals(base, true) }
                        ?: subs.firstOrNull { subBelongs(it.name, base) }
                    drafts.add(Draft(f, s, e, sub))
                }
            }

            collect(children.filter { isVideo(it) }, 1, children)
            children.filter { it.isDir }.sortedBy { it.name }.forEachIndexed { i, dir ->
                val ch = listChildren(ctx, tree, dir.docId)
                val sn = seasonName.find(dir.name)?.groupValues?.get(1)?.toIntOrNull() ?: (i + 1)
                collect(ch.filter { isVideo(it) }, sn, ch)
            }

            // قراءة مدة وجودة كل حلقة بالتوازي (4 مرة واحدة)
            val sem = Semaphore(4)
            drafts.map { d ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val ko = known[d.c.uri.toString()]
                        val (dur, h) = if (ko != null) (0L to 0) else meta(ctx, d.c.uri)
                        var subUri: String? = null
                        var subMime: String? = null
                        val sub = d.sub
                        if (sub != null && (ko == null || ko.subUri == null)) {
                            importSubtitle(ctx, sub.uri, sub.name)?.let { subUri = it.first; subMime = it.second }
                        }
                        Episode(
                            mediaId = 0, season = d.season, number = d.number, name = clean(d.c.name),
                            uri = d.c.uri.toString(), durationMs = dur, sizeBytes = d.c.size, height = h,
                            subUri = subUri, subMime = subMime
                        )
                    }
                }
            }.awaitAll().sortedWith(compareBy({ it.season }, { it.number }))
        }

    // ---------------- مسارات حقيقية (مكتبة Reelio) ----------------
    fun isVideoName(n: String) = ext(n) in exts
    fun isSubName(n: String) = ext(n) in subExts

    /** الترجمة تخص الفيديو لو اسمها يساويه أو بعده فاصل (مش رقم أو حرف تاني) */
    fun subBelongs(subName: String, videoBase: String): Boolean =
        subName.startsWith(videoBase, ignoreCase = true) &&
            subName.getOrNull(videoBase.length)?.isLetterOrDigit() != true

    fun seasonOfName(name: String, fallback: Int): Int =
        sxe.find(name)?.groupValues?.get(1)?.toIntOrNull()
            ?: nxn.find(name)?.groupValues?.get(1)?.toIntOrNull() ?: fallback

    fun findPoster(dir: File): String? =
        dir.listFiles()?.firstOrNull { it.name.startsWith("poster") && ext(it.name) in setOf("jpg", "jpeg", "png", "webp") }?.absolutePath

    fun fileEpisode(ctx: Context, f: File, season: Int, number: Int, subs: List<File>, withMeta: Boolean = true): Episode {
        val uri = Uri.fromFile(f)
        val (d, h) = if (withMeta) meta(ctx, uri) else (0L to 0)
        val base = f.nameWithoutExtension
        val sub = subs.firstOrNull { it.nameWithoutExtension.equals(base, true) }
            ?: subs.firstOrNull { subBelongs(it.name, base) }
        val imp = sub?.let { importSubtitle(ctx, Uri.fromFile(it), it.name) }
        return Episode(
            mediaId = 0, season = season, number = number, name = clean(f.name), uri = uri.toString(),
            durationMs = d, sizeBytes = f.length(), height = h, subUri = imp?.first, subMime = imp?.second
        )
    }

    private class FDraft(val f: File, val season: Int, val number: Int, val subs: List<File>)

    suspend fun scanSeriesFiles(ctx: Context, root: File, known: Map<String, Episode> = emptyMap()): List<Episode> =
        coroutineScope {
            val drafts = ArrayList<FDraft>()
            fun visible(d: File) = (d.listFiles() ?: emptyArray()).filter { !it.name.startsWith(".") }

            fun collect(files: List<File>, season: Int, siblings: List<File>) {
                val subs = siblings.filter { it.isFile && isSubName(it.name) }
                files.sortedBy { it.name }.forEachIndexed { i, f ->
                    var s = season
                    var e = i + 1
                    val m1 = sxe.find(f.name)
                    val m2 = nxn.find(f.name)
                    val m3 = epOnly.find(f.name)
                    when {
                        m1 != null -> { s = m1.groupValues[1].toInt(); e = m1.groupValues[2].toInt() }
                        m2 != null -> { s = m2.groupValues[1].toInt(); e = m2.groupValues[2].toInt() }
                        m3 != null -> { e = m3.groupValues[1].toInt() }
                    }
                    drafts.add(FDraft(f, s, e, subs))
                }
            }

            val children = visible(root)
            collect(children.filter { it.isFile && isVideoName(it.name) }, 1, children)
            children.filter { it.isDirectory }.sortedBy { it.name }.forEachIndexed { i, dir ->
                val ch = visible(dir)
                val sn = seasonName.find(dir.name)?.groupValues?.get(1)?.toIntOrNull() ?: (i + 1)
                collect(ch.filter { it.isFile && isVideoName(it.name) }, sn, ch)
            }

            val sem = Semaphore(4)
            drafts.map { d ->
                async(Dispatchers.IO) {
                    sem.withPermit {
                        val ko = known[Uri.fromFile(d.f).toString()]
                        fileEpisode(ctx, d.f, d.season, d.number, if (ko == null || ko.subUri == null) d.subs else emptyList(), ko == null)
                    }
                }
            }.awaitAll().sortedWith(compareBy({ it.season }, { it.number }))
        }

    fun saveFrame(ctx: Context, uri: Uri, out: File): String? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val bmp = r.getFrameAtTime(d * 1000 / 5, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (bmp == null) null else {
                val small = downscale(bmp)
                FileOutputStream(out).use { small.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                out.absolutePath
            }
        } catch (e: Exception) {
            null
        } finally {
            r.release()
        }
    }
}
