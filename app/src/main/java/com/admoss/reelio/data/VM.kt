package com.admoss.reelio.data

import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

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
        val id = dao.insert(Media(title = title, isSeries = isSeries))
        dao.insertEpisodes(eps.map { it.copy(mediaId = id) })
        eps.firstOrNull()?.let { first ->
            Importer.saveFrame(ctx, Uri.parse(first.uri), posterFile(id))?.let { dao.setPoster(id, it) }
        }
        id
    }

    suspend fun setPosterBytes(id: Long, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@withContext false
        val old = dao.mediaOnce(id)?.poster
        val f = posterFile(id)
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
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

    suspend fun startEpisode(mediaId: Long): Long? {
        val l = dao.episodesOnce(mediaId)
        return (l.firstOrNull { !it.watched } ?: l.firstOrNull())?.id
    }
}

object Importer {
    private val exts = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "ts", "3gp", "flv", "wmv")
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

    private fun isVideo(f: DocumentFile): Boolean {
        if (!f.isFile) return false
        if (f.type?.startsWith("video/") == true) return true
        return (f.name ?: "").substringAfterLast('.', "").lowercase() in exts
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

    fun single(ctx: Context, uri: Uri): Episode {
        val f = DocumentFile.fromSingleUri(ctx, uri)
        val (d, h) = meta(ctx, uri)
        return Episode(
            mediaId = 0, season = 1, number = 1, name = clean(f?.name ?: "Movie"),
            uri = uri.toString(), durationMs = d, sizeBytes = f?.length() ?: 0L, height = h
        )
    }

    fun scanSeries(ctx: Context, tree: Uri): List<Episode> {
        val root = DocumentFile.fromTreeUri(ctx, tree) ?: return emptyList()
        val out = mutableListOf<Episode>()
        val children = root.listFiles()

        fun addFolder(files: List<DocumentFile>, season: Int) {
            files.sortedBy { it.name ?: "" }.forEachIndexed { i, f ->
                val n = f.name ?: ""
                var s = season
                var e = i + 1
                val m1 = sxe.find(n)
                val m2 = nxn.find(n)
                val m3 = epOnly.find(n)
                when {
                    m1 != null -> { s = m1.groupValues[1].toInt(); e = m1.groupValues[2].toInt() }
                    m2 != null -> { s = m2.groupValues[1].toInt(); e = m2.groupValues[2].toInt() }
                    m3 != null -> { e = m3.groupValues[1].toInt() }
                }
                val (d, h) = meta(ctx, f.uri)
                out.add(
                    Episode(
                        mediaId = 0, season = s, number = e, name = clean(n), uri = f.uri.toString(),
                        durationMs = d, sizeBytes = f.length(), height = h
                    )
                )
            }
        }

        addFolder(children.filter { isVideo(it) }, 1)
        children.filter { it.isDirectory }.sortedBy { it.name ?: "" }.forEachIndexed { i, dir ->
            val sn = seasonName.find(dir.name ?: "")?.groupValues?.get(1)?.toIntOrNull() ?: (i + 1)
            addFolder(dir.listFiles().filter { isVideo(it) }, sn)
        }
        return out.sortedWith(compareBy({ it.season }, { it.number }))
    }

    fun saveFrame(ctx: Context, uri: Uri, out: File): String? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(ctx, uri)
            val d = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val bmp = r.getFrameAtTime(d * 1000 / 5, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (bmp == null) null else {
                FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
                out.absolutePath
            }
        } catch (e: Exception) {
            null
        } finally {
            r.release()
        }
    }
}
