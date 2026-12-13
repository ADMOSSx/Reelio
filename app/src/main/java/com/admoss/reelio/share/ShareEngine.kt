package com.admoss.reelio.share

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import com.admoss.reelio.data.Episode
import com.admoss.reelio.data.Importer
import com.admoss.reelio.data.Media
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    val error: String? = null,
    val detail: String? = null,
    val needPeer: Boolean = false
)

class SendFile(val rel: String, val file: File) { val size: Long = file.length() }
class ShareItem(val title: String, val series: Boolean, val files: List<SendFile>)
class FlatFile(val item: Int, val rel: String, val file: File) { val size: Long = file.length() }

class ShareBundle(val items: List<ShareItem>) {
    val flat: List<FlatFile> = items.flatMapIndexed { i, it -> it.files.map { f -> FlatFile(i, f.rel, f.file) } }
    val totalBytes: Long = flat.sumOf { it.size }
    val fileCount: Int get() = flat.size
    val title: String get() = if (items.size == 1) items[0].title else "${items.size} عناصر"
}

class RFile(val item: Int, val rel: String, val size: Long)
class ReceivedItem(val index: Int, val title: String, val series: Boolean, val files: List<RFile>)
class ReceivedBundle(val stage: File, val items: List<ReceivedItem>) {
    val bytes: Long get() = items.sumOf { it.files.sumOf { f -> f.size } }
    val title: String get() = if (items.size == 1) items[0].title else "${items.size} عناصر"
}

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

    /** نوع الواي فاي وسرعة الوصلة (لو التليفون متوصل براوتر) */
    @Suppress("DEPRECATION")
    fun wifiInfo(ctx: Context): String? = try {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val i = wm.connectionInfo
        if (i == null || i.linkSpeed <= 0) null
        else "واي فاي ${if (i.frequency >= 4900) "5 GHz" else "2.4 GHz"} • ${i.linkSpeed} Mbps"
    } catch (e: Exception) {
        null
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

private fun tech(e: Exception) = "${e.javaClass.simpleName}: ${e.message ?: ""}"

private fun msgFor(e: Exception): String = when (e) {
    is ShareException -> e.message ?: "خطأ"
    is SocketTimeoutException -> "الاتصال وقف (timeout)."
    is IOException -> "الاتصال انقطع."
    else -> e.message ?: "حصل خطأ"
}

// ---------------------------------------------------------------------------------------
// المُرسل: بيفضل مستني، ولو الاتصال قطع بيستنى المستقبل يرجع ويكمل من حيث وقف
// ---------------------------------------------------------------------------------------
class SendSession(private val bundle: ShareBundle, val code: String) {
    private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    @Volatile private var closed = false
    @Volatile private var doneNow = 0L

    fun open(): Int {
        val s = ServerSocket()
        s.reuseAddress = true
        s.receiveBufferSize = 1 shl 20
        s.bind(InetSocketAddress(0))
        server = s
        return s.localPort
    }

    fun close() {
        closed = true
        try { client?.close() } catch (e: Exception) { }
        try { server?.close() } catch (e: Exception) { }
    }

    private val manifestBytes: ByteArray by lazy {
        val items = JSONArray()
        bundle.items.forEach { it ->
            val files = JSONArray()
            it.files.forEach { f -> files.put(JSONObject().put("rel", f.rel).put("size", f.size)) }
            items.put(JSONObject().put("title", it.title).put("series", it.series).put("files", files))
        }
        JSONObject().put("v", 2).put("items", items).toString().toByteArray(Charsets.UTF_8)
    }

    private fun acceptAndAuth(srv: ServerSocket, master: ByteArray): Secure {
        while (true) {
            val sock = try {
                srv.accept()
            } catch (e: SocketTimeoutException) {
                throw ShareException("التليفون التاني مارجعش يتوصل")
            }
            client = sock
            var sec: Secure? = null
            try {
                sock.tcpNoDelay = true
                sock.soTimeout = 20000
                sec = Handshake.server(sock, master)
            } catch (e: IOException) {
                sec = null
            }
            if (sec != null) {
                sock.soTimeout = 60000
                return sec
            }
            try { sock.close() } catch (e: Exception) { }
        }
    }

    suspend fun run(onUpdate: (ShareProgress) -> Unit) = withContext(Dispatchers.IO) {
        val total = bundle.totalBytes
        val wrapped: (ShareProgress) -> Unit = { p -> if (p.total > 0 && p.done > 0) doneNow = p.done; onUpdate(p) }
        try {
            onUpdate(ShareProgress("مستني التليفون التاني...", 0, total, needPeer = true))
            val srv = server ?: throw ShareException("الاتصال مش مفتوح")
            val master = Handshake.master(code)
            var finished = false
            while (!finished) {
                ensureActive()
                val chan = acceptAndAuth(srv, master)
                srv.soTimeout = 5 * 60 * 1000
                try {
                    transfer(chan, wrapped)
                    finished = true
                } catch (e: ShareException) {
                    throw e
                } catch (e: IOException) {
                    if (closed) throw e
                    try { client?.close() } catch (x: Exception) { }
                    onUpdate(ShareProgress("الاتصال اتقطع. مستني التليفون التاني يرجع تلقائي...", doneNow, total, detail = tech(e), needPeer = true))
                }
            }
            onUpdate(ShareProgress("تم الإرسال", total, total, finished = true))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onUpdate(ShareProgress(total = total, error = if (closed) "اتلغت المشاركة" else msgFor(e), detail = if (closed) null else tech(e)))
        } finally {
            close()
        }
    }

    private fun transfer(chan: Secure, onUpdate: (ShareProgress) -> Unit) {
        val total = bundle.totalBytes
        onUpdate(ShareProgress("اتوصل. بيجهز الملفات...", doneNow, total))
        chan.send('M', manifestBytes)
        val reply = chan.recv()
        if (reply.type == 'X') throw ShareException("المستقبل رفض النقل (غالباً المساحة عنده مش كفاية)")
        val flat = bundle.flat
        if (reply.type != 'O' || reply.len != flat.size * 8) throw ShareException("رد غير صالح من المستقبل")
        val bb = ByteBuffer.wrap(reply.data, reply.off, reply.len)
        val offsets = LongArray(flat.size) { bb.long }
        val meter = Meter(total, offsets.sum(), onUpdate, "بيبعت...")
        flat.forEachIndexed { i, f ->
            if (closed) throw IOException("closed")
            sendFile(chan, f, offsets[i].coerceIn(0L, f.size), meter)
        }
        chan.send('E')
        try { chan.recv() } catch (e: IOException) { }
    }

    private fun sendFile(sec: Secure, f: FlatFile, offset: Long, meter: Meter) {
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
// المستقبل: لو الاتصال قطع بيحاول يرجع لوحده ويكمل من حيث وقف
// ---------------------------------------------------------------------------------------
class ReceiveSession(
    private val ctx: Context,
    private val libRoot: File,
    private val host: String,
    private val port: Int,
    private val code: String,
    private val network: Network? = null
) {
    @Volatile private var sock: Socket? = null
    @Volatile private var closed = false
    @Volatile private var gotConnected = false

    fun close() {
        closed = true
        try { sock?.close() } catch (e: Exception) { }
    }

    private fun safeRel(rel: String): Boolean =
        rel.isNotBlank() && !rel.startsWith("/") && !rel.contains("\\") && rel.split("/").none { it == ".." || it.isEmpty() }

    /** يوصّل السوكيت على شبكة الواي فاي صراحةً (بدل ما أندرويد يختار شبكة تانية) */
    @Suppress("DEPRECATION")
    private fun connect(): Socket {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val wifi = network ?: try {
            cm?.allNetworks?.firstOrNull { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        } catch (e: Exception) {
            null
        }
        if (wifi != null) {
            val s: Socket? = try { wifi.socketFactory.createSocket() } catch (e: Exception) { null }
            if (s != null) {
                try {
                    sock = s
                    s.connect(InetSocketAddress(host, port), 10000)
                    return s
                } catch (e: IOException) {
                    try { s.close() } catch (x: Exception) { }
                    if (closed) throw e
                }
            }
        }
        val s = Socket()
        sock = s
        s.connect(InetSocketAddress(host, port), 10000)
        return s
    }

    suspend fun run(onUpdate: (ShareProgress) -> Unit): ReceivedBundle? = withContext(Dispatchers.IO) {
        var doneNow = 0L
        var totalNow = 0L
        val wrapped: (ShareProgress) -> Unit = { p ->
            if (p.total > 0 && p.done > 0) { doneNow = p.done; totalNow = p.total }
            onUpdate(p)
        }
        try {
            var result: ReceivedBundle? = null
            var attempts = 0
            while (result == null) {
                ensureActive()
                try {
                    result = transferOnce(wrapped)
                } catch (e: ShareException) {
                    throw e
                } catch (e: IOException) {
                    if (closed) throw e
                    if (gotConnected) { attempts = 0; gotConnected = false }
                    attempts++
                    if (attempts > 40) throw e
                    wrapped(ShareProgress("الاتصال اتقطع. بيحاول يرجع تلقائي ($attempts)...", doneNow, totalNow, detail = tech(e)))
                    delay(2000)
                }
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onUpdate(ShareProgress(error = if (closed) "اتلغى الاستقبال" else msgFor(e), detail = if (closed) null else tech(e)))
            null
        } finally {
            close()
        }
    }

    private fun transferOnce(onUpdate: (ShareProgress) -> Unit): ReceivedBundle {
        onUpdate(ShareProgress("بيتوصل..."))
        val s = connect()
        s.tcpNoDelay = true
        s.soTimeout = 20000
        val sec = Handshake.client(s, Handshake.master(code))
        s.soTimeout = 60000
        gotConnected = true

        val mf = sec.recv()
        if (mf.type != 'M') throw ShareException("رد غير صالح من المُرسل")
        val json = JSONObject(String(mf.data, mf.off, mf.len, Charsets.UTF_8))
        val itemsJson = json.getJSONArray("items")
        val items = ArrayList<ReceivedItem>()
        val flat = ArrayList<RFile>()
        for (i in 0 until itemsJson.length()) {
            val o = itemsJson.getJSONObject(i)
            val arr = o.getJSONArray("files")
            val list = (0 until arr.length()).map {
                val fo = arr.getJSONObject(it)
                RFile(i, fo.getString("rel"), fo.getLong("size"))
            }
            items.add(ReceivedItem(i, o.getString("title"), o.getBoolean("series"), list))
            flat.addAll(list)
        }
        if (flat.size > 20000) throw ShareException("عدد الملفات كبير جداً")

        val id = MessageDigest.getInstance("SHA-256").digest(mf.data.copyOfRange(mf.off, mf.off + mf.len))
            .joinToString("") { "%02x".format(it) }.take(16)
        val stage = File(libRoot, ".incoming/$id")
        stage.mkdirs()
        val canon = stage.canonicalPath + File.separator
        for (f in flat) {
            if (!safeRel(f.rel) || f.size < 0 || !pathOf(stage, f, false).canonicalPath.startsWith(canon))
                throw ShareException("مسار ملف غير آمن، اتلغى النقل")
        }

        val offsets = LongArray(flat.size) { i ->
            val f = flat[i]
            val fin = pathOf(stage, f, false)
            val part = pathOf(stage, f, true)
            when {
                f.size == 0L -> 0L
                fin.exists() && fin.length() == f.size -> f.size
                part.exists() && part.length() < f.size -> part.length()
                else -> { part.delete(); 0L }
            }
        }
        val need = flat.sumOf { it.size } - offsets.sum()
        if (need > stage.usableSpace - 100L * 1024 * 1024) {
            sec.send('X')
            throw ShareException("المساحة مش كفاية. محتاج حوالي ${need / 1048576} MB")
        }
        val ob = ByteBuffer.allocate(flat.size * 8)
        offsets.forEach { ob.putLong(it) }
        sec.send('O', ob.array())

        val total = flat.sumOf { it.size }
        val meter = Meter(total, offsets.sum(), onUpdate, "بيستقبل...")
        flat.forEachIndexed { i, f ->
            if (closed) throw IOException("closed")
            receiveFile(sec, stage, f, offsets[i], meter)
        }
        val end = sec.recv()
        if (end.type != 'E') throw ShareException("نهاية غير متوقعة")
        sec.send('K')
        onUpdate(ShareProgress("وصل كل حاجة", total, total, 0, ""))
        return ReceivedBundle(stage, items)
    }

    private fun pathOf(stage: File, f: RFile, part: Boolean): File =
        File(File(stage, f.item.toString()), if (part) f.rel + ".part" else f.rel)

    private fun receiveFile(sec: Secure, stage: File, f: RFile, off0: Long, meter: Meter) {
        val fin = pathOf(stage, f, false)
        if (f.size == 0L) {
            fin.parentFile?.mkdirs()
            if (!fin.exists()) fin.createNewFile()
            return
        }
        if (off0 >= f.size && fin.exists() && fin.length() == f.size) return
        val part = pathOf(stage, f, true)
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
