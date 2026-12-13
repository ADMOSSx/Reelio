package com.admoss.reelio.share

import com.admoss.reelio.data.Importer
import com.admoss.reelio.data.Media
import com.admoss.reelio.data.Episode
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private const val MAGIC = "RLIO1"
private const val CHUNK = 256 * 1024
private const val MAX_FRAME = 4 * 1024 * 1024

class ShareException(msg: String) : Exception(msg)

data class ShareProgress(
    val status: String = "",
    val done: Long = 0,
    val total: Long = 0,
    val speed: Long = 0,
    val file: String = "",
    val finished: Boolean = false,
    val error: String? = null
)

class SendFile(val rel: String, val file: File) { val size: Long = file.length() }
class ShareItem(val title: String, val series: Boolean, val files: List<SendFile>)
class RFile(val rel: String, val size: Long)
class ReceivedItem(val stage: File, val title: String, val series: Boolean, val files: List<RFile>)

object Net {
    private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /** كود من 10 حروف/أرقام (من غير الحروف المتشابهة) */
    fun newCode(): String {
        val r = SecureRandom()
        return (1..10).map { ALPHABET[r.nextInt(ALPHABET.length)] }.joinToString("")
    }

    fun localAddresses(): List<String> = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { ni ->
                ni.inetAddresses.toList().filterIsInstance<Inet4Address>()
                    .filter { it.isSiteLocalAddress }.mapNotNull { it.hostAddress }
            }
    } catch (e: Exception) {
        emptyList()
    }

    /** يجهّز قايمة الملفات اللي هتتبعت: بوستر + الفيديوهات المختارة + ترجماتها */
    fun buildShareItem(media: Media, base: File, chosen: List<Episode>): ShareItem {
        val files = LinkedHashMap<String, File>()
        val baseCanon = base.canonicalPath
        fun add(f: File) {
            if (!f.isFile || f.name.startsWith(".") || f.name.endsWith(".part")) return
            if (!f.canonicalPath.startsWith(baseCanon + File.separator)) return
            files[f.relativeTo(base).invariantSeparatorsPath] = f
        }
        base.listFiles()?.filter { it.name.startsWith("poster") }?.forEach { add(it) }
        if (!media.isSeries) {
            base.walkTopDown().forEach { add(it) }
        } else {
            chosen.forEach { ep ->
                val v = File(Uri.parse(ep.uri).path ?: "")
                if (v.isFile) {
                    add(v)
                    val b = v.nameWithoutExtension
                    v.parentFile?.listFiles()
                        ?.filter { Importer.isSubName(it.name) && it.name.startsWith(b, true) }
                        ?.forEach { add(it) }
                }
            }
        }
        return ShareItem(media.title, media.isSeries, files.map { SendFile(it.key, it.value) })
    }
}

// ---------------------------------------------------------------------------------------
// التشفير: AES-256-GCM مفتاحه مشتق من الكود (PBKDF2) ومن أرقام عشوائية للجلسة
// ---------------------------------------------------------------------------------------
class Frame(val type: Char, val data: ByteArray, val off: Int, val len: Int)

class Secure(key: ByteArray, private val sendDir: Int, private val ins: DataInputStream, private val outs: DataOutputStream) {
    private val k = SecretKeySpec(key, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private var sc = 0L
    private var rc = 0L

    private fun iv(dir: Int, ctr: Long): GCMParameterSpec {
        val b = ByteBuffer.allocate(12)
        b.put(0, dir.toByte())
        b.putLong(4, ctr)
        return GCMParameterSpec(128, b.array())
    }

    fun send(type: Char, data: ByteArray = ByteArray(0), off: Int = 0, len: Int = data.size) {
        val plain = ByteArray(1 + len)
        plain[0] = type.code.toByte()
        System.arraycopy(data, off, plain, 1, len)
        cipher.init(Cipher.ENCRYPT_MODE, k, iv(sendDir, sc++))
        val ct = cipher.doFinal(plain)
        outs.writeInt(ct.size)
        outs.write(ct)
        outs.flush()
    }

    fun recv(): Frame {
        val n = ins.readInt()
        if (n < 17 || n > MAX_FRAME) throw ShareException("بيانات غير صالحة")
        val ct = ByteArray(n)
        ins.readFully(ct)
        cipher.init(Cipher.DECRYPT_MODE, k, iv(1 - sendDir, rc++))
        val plain = try {
            cipher.doFinal(ct)
        } catch (e: GeneralSecurityException) {
            throw ShareException("فشل فك التشفير")
        }
        return Frame(plain[0].toInt().toChar(), plain, 1, plain.size - 1)
    }
}

object Handshake {
    private val rnd = SecureRandom()

    fun master(code: String): ByteArray {
        val c = code.filter { it.isLetterOrDigit() }.uppercase()
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            .generateSecret(PBEKeySpec(c.toCharArray(), "reelio-v1".toByteArray(), 20000, 256)).encoded
    }

    private fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        parts.forEach { m.update(it) }
        return m.doFinal()
    }

    private fun tag(s: String) = s.toByteArray(Charsets.US_ASCII)

    /** المُرسل: يرجّع null لو الاتصال مش من Reelio أو الكود غلط */
    fun server(sock: Socket, master: ByteArray): Secure? {
        val ins = DataInputStream(BufferedInputStream(sock.getInputStream(), 1 shl 16))
        val outs = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 1 shl 16))
        val magic = ByteArray(MAGIC.length)
        ins.readFully(magic)
        if (String(magic, Charsets.US_ASCII) != MAGIC) return null
        val cn = ByteArray(16)
        ins.readFully(cn)
        val sn = ByteArray(16).also { rnd.nextBytes(it) }
        outs.write(sn)
        outs.write(hmac(master, tag("S"), cn, sn))
        outs.flush()
        val cp = ByteArray(32)
        ins.readFully(cp)
        if (!MessageDigest.isEqual(cp, hmac(master, tag("C"), cn, sn))) return null
        return Secure(hmac(master, tag("K"), cn, sn), 1, ins, outs)
    }

    fun client(sock: Socket, master: ByteArray): Secure {
        val ins = DataInputStream(BufferedInputStream(sock.getInputStream(), 1 shl 16))
        val outs = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 1 shl 16))
        val cn = ByteArray(16).also { rnd.nextBytes(it) }
        outs.write(tag(MAGIC))
        outs.write(cn)
        outs.flush()
        val sn = ByteArray(16)
        ins.readFully(sn)
        val sp = ByteArray(32)
        ins.readFully(sp)
        if (!MessageDigest.isEqual(sp, hmac(master, tag("S"), cn, sn))) throw ShareException("الكود غلط")
        outs.write(hmac(master, tag("C"), cn, sn))
        outs.flush()
        return Secure(hmac(master, tag("K"), cn, sn), 0, ins, outs)
    }
}

private class Meter(val total: Long, var done: Long, val onUpdate: (ShareProgress) -> Unit, val label: String) {
    private var lastT = System.nanoTime()
    private var lastDone = done
    private var lastEmit = 0L
    private var speed = 0L

    fun add(n: Long, name: String) {
        done += n
        val now = System.nanoTime()
        if (now - lastEmit > 200_000_000L) {
            val dt = (now - lastT) / 1e9
            if (dt >= 0.5) {
                speed = ((done - lastDone) / dt).toLong()
                lastT = now
                lastDone = done
            }
            lastEmit = now
            onUpdate(ShareProgress(label, done, total, speed, name))
        }
    }

    fun sub(n: Long) { done -= n }
}

private fun msgFor(e: Exception): String = when (e) {
    is ShareException -> e.message ?: "خطأ"
    is SocketTimeoutException -> "الاتصال وقف (timeout). جرب تاني وهيكمل من حيث وقف."
    is IOException -> "الاتصال انقطع. جرب تاني وهيكمل من حيث وقف."
    else -> e.message ?: "حصل خطأ"
}

// ---------------------------------------------------------------------------------------
// المُرسل
// ---------------------------------------------------------------------------------------
class SendSession(private val item: ShareItem, val code: String) {
    private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    @Volatile private var closed = false

    fun open(): Int {
        val s = ServerSocket(0)
        server = s
        return s.localPort
    }

    fun close() {
        closed = true
        try { client?.close() } catch (e: Exception) { }
        try { server?.close() } catch (e: Exception) { }
    }

    suspend fun run(onUpdate: (ShareProgress) -> Unit) = withContext(Dispatchers.IO) {
        val total = item.files.sumOf { it.size }
        try {
            onUpdate(ShareProgress("مستني التليفون التاني...", 0, total))
            val srv = server ?: throw ShareException("الاتصال مش مفتوح")
            val master = Handshake.master(code)
            var sec: Secure? = null
            while (sec == null) {
                val sock = srv.accept()
                client = sock
                try {
                    sock.tcpNoDelay = true
                    sock.soTimeout = 20000
                    sec = Handshake.server(sock, master)
                } catch (e: IOException) {
                    sec = null
                }
                if (sec == null) {
                    try { sock.close() } catch (e: Exception) { }
                }
            }
            val chan: Secure = sec ?: throw ShareException("فشل الاتصال")
            client?.soTimeout = 60000
            onUpdate(ShareProgress("اتوصل. بيجهز الملفات...", 0, total))

            val manifest = JSONObject().put("v", 1).put("title", item.title).put("series", item.series)
            val arr = JSONArray()
            item.files.forEach { arr.put(JSONObject().put("rel", it.rel).put("size", it.size)) }
            manifest.put("files", arr)
            chan.send('M', manifest.toString().toByteArray(Charsets.UTF_8))

            val reply = chan.recv()
            if (reply.type == 'X') throw ShareException("المستقبل رفض النقل (غالباً المساحة عنده مش كفاية)")
            if (reply.type != 'O' || reply.len != item.files.size * 8) throw ShareException("رد غير صالح من المستقبل")
            val bb = ByteBuffer.wrap(reply.data, reply.off, reply.len)
            val offsets = LongArray(item.files.size) { bb.long }

            val meter = Meter(total, offsets.sum(), onUpdate, "بيبعت...")
            item.files.forEachIndexed { i, f ->
                ensureActive()
                sendFile(chan, f, offsets[i].coerceIn(0L, f.size), meter)
            }
            chan.send('E')
            chan.recv()
            onUpdate(ShareProgress("تم الإرسال", total, total, 0, "", finished = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onUpdate(ShareProgress(status = "", total = total, error = if (closed) "اتلغت المشاركة" else msgFor(e)))
        } finally {
            close()
        }
    }

    private fun sendFile(sec: Secure, f: SendFile, offset: Long, meter: Meter) {
        if (f.size == 0L || offset >= f.size) return
        var start = offset
        var attempt = 0
        while (true) {
            var sent = 0L
            FileInputStream(f.file).use { fis ->
                val md = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(CHUNK)
                var left = start
                while (left > 0) {
                    val n = fis.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n <= 0) throw ShareException("الملف اتغير أثناء الإرسال")
                    md.update(buf, 0, n)
                    left -= n
                }
                var pos = start
                while (pos < f.size) {
                    val n = fis.read(buf, 0, minOf(buf.size.toLong(), f.size - pos).toInt())
                    if (n <= 0) throw ShareException("الملف اتغير أثناء الإرسال")
                    md.update(buf, 0, n)
                    sec.send('D', buf, 0, n)
                    pos += n
                    sent += n
                    meter.add(n.toLong(), f.rel)
                }
                sec.send('H', md.digest())
            }
            val r = sec.recv()
            when {
                r.type == 'K' -> return
                r.type == 'R' && attempt == 0 -> { attempt++; meter.sub(sent); start = 0 }
                else -> throw ShareException("فشل التحقق من الملف ${f.rel}")
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// المستقبل
// ---------------------------------------------------------------------------------------
class ReceiveSession(private val libRoot: File, private val host: String, private val port: Int, private val code: String) {
    @Volatile private var sock: Socket? = null
    @Volatile private var closed = false

    fun close() {
        closed = true
        try { sock?.close() } catch (e: Exception) { }
    }

    private fun safeRel(rel: String): Boolean =
        rel.isNotBlank() && !rel.startsWith("/") && !rel.contains("\\") && rel.split("/").none { it == ".." || it.isEmpty() }

    suspend fun run(onUpdate: (ShareProgress) -> Unit): ReceivedItem? = withContext(Dispatchers.IO) {
        try {
            onUpdate(ShareProgress("بيتوصل..."))
            val s = Socket()
            sock = s
            s.connect(InetSocketAddress(host, port), 10000)
            s.tcpNoDelay = true
            s.soTimeout = 20000
            val sec = Handshake.client(s, Handshake.master(code))
            s.soTimeout = 60000

            val mf = sec.recv()
            if (mf.type != 'M') throw ShareException("رد غير صالح من المُرسل")
            val json = JSONObject(String(mf.data, mf.off, mf.len, Charsets.UTF_8))
            val title = json.getString("title")
            val series = json.getBoolean("series")
            val arr = json.getJSONArray("files")
            if (arr.length() > 5000) throw ShareException("عدد الملفات كبير جداً")
            val files = (0 until arr.length()).map {
                val o = arr.getJSONObject(it)
                RFile(o.getString("rel"), o.getLong("size"))
            }

            val id = MessageDigest.getInstance("SHA-256").digest(mf.data.copyOfRange(mf.off, mf.off + mf.len))
                .joinToString("") { "%02x".format(it) }.take(16)
            val stage = File(libRoot, ".incoming/$id")
            stage.mkdirs()
            val canon = stage.canonicalPath + File.separator
            for (f in files) {
                if (!safeRel(f.rel) || f.size < 0 || !File(stage, f.rel).canonicalPath.startsWith(canon))
                    throw ShareException("مسار ملف غير آمن، اتلغى النقل")
            }

            val offsets = LongArray(files.size) { i ->
                val f = files[i]
                val fin = File(stage, f.rel)
                val part = File(stage, f.rel + ".part")
                when {
                    f.size == 0L -> 0L
                    fin.exists() && fin.length() == f.size -> f.size
                    part.exists() && part.length() < f.size -> part.length()
                    else -> { part.delete(); 0L }
                }
            }
            val need = files.sumOf { it.size } - offsets.sum()
            if (need > stage.usableSpace - 100L * 1024 * 1024) {
                sec.send('X')
                throw ShareException("المساحة مش كفاية. محتاج حوالي ${need / 1048576} MB")
            }
            val ob = ByteBuffer.allocate(files.size * 8)
            offsets.forEach { ob.putLong(it) }
            sec.send('O', ob.array())

            val total = files.sumOf { it.size }
            val meter = Meter(total, offsets.sum(), onUpdate, "بيستقبل...")
            files.forEachIndexed { i, f ->
                ensureActive()
                receiveFile(sec, stage, f, offsets[i], meter)
            }
            val end = sec.recv()
            if (end.type != 'E') throw ShareException("نهاية غير متوقعة")
            sec.send('K')
            onUpdate(ShareProgress("وصل كل حاجة", total, total, 0, ""))
            ReceivedItem(stage, title, series, files)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onUpdate(ShareProgress(error = if (closed) "اتلغى الاستقبال" else msgFor(e)))
            null
        } finally {
            close()
        }
    }

    private fun receiveFile(sec: Secure, stage: File, f: RFile, off0: Long, meter: Meter) {
        val fin = File(stage, f.rel)
        if (f.size == 0L) {
            fin.parentFile?.mkdirs()
            if (!fin.exists()) fin.createNewFile()
            return
        }
        if (off0 >= f.size && fin.exists() && fin.length() == f.size) return
        val part = File(stage, f.rel + ".part")
        part.parentFile?.mkdirs()
        var off = off0
        var attempt = 0
        while (true) {
            val md = MessageDigest.getInstance("SHA-256")
            var pos = off
            RandomAccessFile(part, "rw").use { raf ->
                raf.setLength(off)
                if (off > 0) {
                    raf.seek(0)
                    val buf = ByteArray(CHUNK)
                    var left = off
                    while (left > 0) {
                        val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n <= 0) throw ShareException("ملف جزئي تالف")
                        md.update(buf, 0, n)
                        left -= n
                    }
                }
                raf.seek(off)
                while (pos < f.size) {
                    val fr = sec.recv()
                    if (fr.type != 'D') throw ShareException("ترتيب بيانات غير متوقع")
                    if (pos + fr.len > f.size) throw ShareException("بيانات زيادة عن حجم الملف")
                    raf.write(fr.data, fr.off, fr.len)
                    md.update(fr.data, fr.off, fr.len)
                    pos += fr.len
                    meter.add(fr.len.toLong(), f.rel)
                }
            }
            val h = sec.recv()
            if (h.type != 'H' || h.len != 32) throw ShareException("ترتيب بيانات غير متوقع")
            val expected = h.data.copyOfRange(h.off, h.off + 32)
            if (MessageDigest.isEqual(md.digest(), expected)) {
                if (!part.renameTo(fin)) {
                    part.copyTo(fin, overwrite = true)
                    part.delete()
                }
                sec.send('K')
                return
            }
            part.delete()
            sec.send('R')
            if (attempt++ >= 1) throw ShareException("الملف ${f.rel} وصل تالف مرتين")
            meter.sub(pos - off)
            off = 0
        }
    }
}
