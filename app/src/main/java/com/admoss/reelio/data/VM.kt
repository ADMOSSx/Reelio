package com.admoss.reelio.data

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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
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

class VM(app: Application) : AndroidViewModel(app) {
    private val ctx: Context = app.applicationContext
    private val dao = AppDb.get(ctx).dao()

    val all: StateFlow<List<Media>> =
        dao.allMedia().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recent: StateFlow<List<Media>> =
        dao.recent().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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
        val old = dao.mediaOnce(id)?.poster
        val f = posterFile(id)
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        dao.setPoster(id, f.absolutePath)
        if (old != null) File(old).delete()
        true
    }

    fun toggleFav(m: Media) = viewModelScope.launch { dao.update(m.copy(favorite = !m.favorite)) }
    fun update(m: Media) = viewModelScope.launch { dao.update(m) }
    fun delete(m: Media) = viewModelScope.launch {
        withContext(Dispatchers.IO) { m.poster?.let { File(it).delete() } }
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
        val fresh = Importer.scanSeries(ctx, Uri.parse(tree), oldByUri)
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

    private fun meta(ctx: Context, uri: Uri): Pair<Long, Int> {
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
                        ?: subs.firstOrNull { it.name.startsWith(base, true) }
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
