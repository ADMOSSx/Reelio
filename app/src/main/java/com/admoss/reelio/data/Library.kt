package com.admoss.reelio.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File

/** صلاحية "الوصول لكل الملفات" عشان التطبيق ينقل ويرتب الملفات بنفسه */
object Storage {
    fun granted(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun settingsIntent(ctx: Context): Intent =
        if (Build.VERSION.SDK_INT >= 30)
            Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${ctx.packageName}"))
        else
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))

    fun internal(): File = Environment.getExternalStorageDirectory()

    fun defaultStart(): File {
        val d = File(internal(), "Download")
        return if (d.isDirectory) d else internal()
    }

    /** الذاكرة الداخلية + كارت الذاكرة (لو موجود) */
    fun roots(ctx: Context): List<Pair<String, File>> {
        val out = ArrayList<Pair<String, File>>()
        val internal = internal()
        out.add("الذاكرة الداخلية" to internal)
        ctx.getExternalFilesDirs(null).forEach { f ->
            val p = f?.absolutePath ?: return@forEach
            val i = p.indexOf("/Android/")
            if (i > 0) {
                val r = File(p.substring(0, i))
                if (r.path != internal.path && r.exists()) out.add("كارت الذاكرة" to r)
            }
        }
        return out
    }
}

/** عمليات الفولدرات: إنشاء المكتبة، النقل، الترتيب */
object Lib {
    const val MOVIES = "Movies"
    const val SERIES = "Series"

    fun safe(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trim('.').ifEmpty { "Untitled" }

    fun create(parent: File, name: String): File? = try {
        val root = File(parent, safe(name))
        root.mkdirs()
        File(root, MOVIES).mkdirs()
        File(root, SERIES).mkdirs()
        if (File(root, MOVIES).isDirectory && File(root, SERIES).isDirectory) root else null
    } catch (e: Exception) {
        null
    }

    fun uniqueDir(parent: File, name: String): File {
        var f = File(parent, name)
        var i = 2
        while (f.exists()) { f = File(parent, "$name ($i)"); i++ }
        return f
    }

    fun uniqueFile(parent: File, name: String): File {
        var f = File(parent, name)
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
        var i = 2
        while (f.exists()) { f = File(parent, "$base ($i)$ext"); i++ }
        return f
    }

    /** نقل ملف أو فولدر: rename فوري على نفس الذاكرة، ولو مش ممكن نسخ ثم حذف الأصل */
    fun move(src: File, dst: File): Boolean {
        if (dst.exists()) return false
        dst.parentFile?.mkdirs()
        if (src.renameTo(dst)) return true
        return try {
            if (src.isDirectory) {
                if (!src.copyRecursively(dst, overwrite = false)) { dst.deleteRecursively(); return false }
                src.deleteRecursively()
            } else {
                src.copyTo(dst, overwrite = false)
                src.delete()
            }
            true
        } catch (e: Exception) {
            dst.deleteRecursively()
            false
        }
    }

    /** ينقل ملفات الترجمة اللي جنب الفيديو (بنفس البداية) للفولدر الجديد */
    fun moveSubsFor(video: File, destDir: File) {
        val base = video.nameWithoutExtension
        video.parentFile?.listFiles()
            ?.filter { Importer.isSubName(it.name) && it.name.startsWith(base, true) }
            ?.forEach { move(it, uniqueFile(destDir, it.name)) }
    }

    /** الفيديوهات السايبة جوه فولدر المسلسل تتحط في Season N */
    fun normalizeSeasons(dir: File) {
        val videos = dir.listFiles()?.filter { it.isFile && Importer.isVideoName(it.name) } ?: return
        for (v in videos) {
            val sd = File(dir, "Season ${Importer.seasonOfName(v.name, 1)}")
            sd.mkdirs()
            move(v, uniqueFile(sd, v.name))
            moveSubsFor(v, sd)
        }
    }

    fun countVideos(dir: File, depth: Int = 3): Int {
        if (depth < 0) return 0
        var n = 0
        dir.listFiles()?.forEach { f ->
            if (f.isDirectory) n += countVideos(f, depth - 1)
            else if (Importer.isVideoName(f.name)) n++
        }
        return n
    }

    /** حماية: مانسمحش بنقل فولدرات النظام أو الذاكرة نفسها */
    fun unsafeReason(src: File, root: File, volumes: List<File>): String? {
        val c = try { src.canonicalFile } catch (e: Exception) { return "المسار مش صالح" }
        val r = root.canonicalFile
        val vols = volumes.map { it.canonicalFile }
        if (c in vols) return "ده الفولدر الرئيسي للذاكرة. اختار فولدر المسلسل نفسه."
        if (c == r || r.path.startsWith(c.path + "/")) return "الفولدر ده فيه مكتبة Reelio نفسها."
        val sys = setOf("download", "downloads", "dcim", "pictures", "movies", "music", "documents", "android",
            "alarms", "notifications", "podcasts", "ringtones", "recordings", "audiobooks")
        if (c.parentFile in vols && c.name.lowercase() in sys) return "ده فولدر نظام. اختار فولدر المسلسل اللي جواه."
        return null
    }
}
