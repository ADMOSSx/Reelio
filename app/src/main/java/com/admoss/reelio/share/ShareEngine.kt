package com.admoss.reelio.share

import com.admoss.reelio.S

import com.admoss.reelio.R

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.Settings
import android.util.Base64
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
import java.io.ByteArrayOutputStream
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
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private const val MAGIC = "RLIO1"
private const val CHUNK = 512 * 1024
private const val PIPE = 6
private const val PROTO = 3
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
    val needPeer: Boolean = false,
    val peer: String? = null,
    val pin: String? = null,
    val avg: Long = 0,
    val eta: Long = -1
)

class SendFile(val rel: String, val file: File) { val size: Long = file.length() }
class ShareItem(val title: String, val series: Boolean, val files: List<SendFile>, val thumb: ByteArray? = null)
class FlatFile(val item: Int, val rel: String, val file: File) { val size: Long = file.length() }

class ShareBundle(val items: List<ShareItem>) {
    val flat: List<FlatFile> = items.flatMapIndexed { i, it -> it.files.map { f -> FlatFile(i, f.rel, f.file) } }
    val totalBytes: Long = flat.sumOf { it.size }
    val fileCount: Int get() = flat.size
    val title: String get() = if (items.size == 1) items[0].title else S(R.string.k049, items.size)
}

class RFile(val item: Int, val rel: String, val size: Long)
class OfferItem(val title: String, val series: Boolean, val files: Int, val bytes: Long, val thumb: ByteArray?)
class Offer(val device: String, val pin: String, val items: List<OfferItem>, val totalBytes: Long, val freeBytes: Long)
class ReceivedItem(val index: Int, val title: String, val series: Boolean, val files: List<RFile>)
class ReceivedBundle(val stage: File, val items: List<ReceivedItem>) {
    val bytes: Long get() = items.sumOf { it.files.sumOf { f -> f.size } }
    val title: String get() = if (items.size == 1) items[0].title else S(R.string.k049, items.size)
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

    fun deviceName(ctx: Context): String = try {
        Settings.Global.getString(ctx.contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: Build.MODEL
    } catch (e: Exception) {
        Build.MODEL
    }

    /** صورة مصغرة للبوستر (للمعاينة عند المستقبل) */
    fun thumbOf(base: File): ByteArray? {
        return try {
            val p = Importer.findPoster(base) ?: return null
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(p, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / sample > 480) sample *= 2
            val bmp = BitmapFactory.decodeFile(p, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            val small = Importer.downscale(bmp, 240)
            val out = ByteArrayOutputStream()
            small.compress(Bitmap.CompressFormat.JPEG, 72, out)
            out.toByteArray()
        } catch (e: Exception) {
            null
        }
    }

    /** نوع الواي فاي وسرعة الوصلة (لو التليفون متوصل براوتر) */
    @Suppress("DEPRECATION")
    fun wifiInfo(ctx: Context): String? = try {
        val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val i = wm.connectionInfo
        if (i == null || i.linkSpeed <= 0) null
        else S(R.string.k050, if (i.frequency >= 4900) "5 GHz" else "2.4 GHz", i.linkSpeed)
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
                        ?.filter { Importer.isSubName(it.name) && Importer.subBelongs(it.name, b) }
                        ?.forEach { add(it) }
                }
            }
        }
        return ShareItem(media.title, media.isSeries, files.map { SendFile(it.key, it.value) }, thumbOf(base))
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

    /** رقم تحقق من 4 أرقام بيظهر على الشاشتين (لازم يتطابق) */
    val pin: String = run {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        val d = m.doFinal("PIN".toByteArray(Charsets.US_ASCII))
        val v = ((d[0].toLong() and 0xff) shl 24) or ((d[1].toLong() and 0xff) shl 16) or
            ((d[2].toLong() and 0xff) shl 8) or (d[3].toLong() and 0xff)
        String.format(Locale.US, "%04d", v % 10000)
    }

    /** قراءة الحزمة المشفرة من الشبكة من غير فك التشفير (عشان الاستقبال يبقى على خيطين) */
    fun recvRaw(): ByteArray {
        val n = ins.readInt()
        if (n < 17 || n > MAX_FRAME) throw ShareException(S(R.string.k051))
        val ct = ByteArray(n)
        ins.readFully(ct)
        return ct
    }

    fun recv(): Frame = decrypt(recvRaw())

    fun decrypt(ct: ByteArray): Frame {
        cipher.init(Cipher.DECRYPT_MODE, k, iv(1 - sendDir, rc++))
        val plain = try {
            cipher.doFinal(ct)
        } catch (e: GeneralSecurityException) {
            throw ShareException(S(R.string.k052))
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
        if (!MessageDigest.isEqual(sp, hmac(master, tag("S"), cn, sn))) throw ShareException(S(R.string.k053))
        outs.write(hmac(master, tag("C"), cn, sn))
        outs.flush()
        return Secure(hmac(master, tag("K"), cn, sn), 0, ins, outs)
    }
}

private class Meter(
    val total: Long, var done: Long, val onUpdate: (ShareProgress) -> Unit, val label: String,
    val peer: String?, val pin: String?
) {
    private val t0 = System.nanoTime()
    private val done0 = done
    private var lastT = t0
    private var lastDone = done
    private var lastEmit = 0L
    private var speed = 0.0

    fun add(n: Long, name: String) {
        done += n
        val now = System.nanoTime()
        if (now - lastEmit > 200_000_000L) {
            val dt = (now - lastT) / 1e9
            if (dt >= 0.5) {
                val inst = (done - lastDone) / dt
                speed = if (speed == 0.0) inst else speed * 0.6 + inst * 0.4
                lastT = now
                lastDone = done
            }
            lastEmit = now
            val el = (now - t0) / 1e9
            val avg = if (el > 0.5) ((done - done0) / el).toLong() else 0L
            val eta = if (speed > 1) ((total - done) / speed).toLong() else -1L
            onUpdate(ShareProgress(label, done, total, speed.toLong(), name, peer = peer, pin = pin, avg = avg, eta = eta))
        }
    }

    fun sub(n: Long) { done -= n }
}

private fun tech(e: Exception) = "${e.javaClass.simpleName}: ${e.message ?: ""}"

private fun msgFor(e: Exception): String = when (e) {
    is ShareException -> e.message ?: S(R.string.k054)
    is SocketTimeoutException -> S(R.string.k055)
    is IOException -> S(R.string.k056)
    else -> e.message ?: S(R.string.k057)
}

// ---------------------------------------------------------------------------------------
// المُرسل: بيفضل مستني، ولو الاتصال قطع بيستنى المستقبل يرجع ويكمل من حيث وقف
// ---------------------------------------------------------------------------------------
private class Chunk(val buf: ByteArray, var len: Int)

private val DONE_CHUNK = Chunk(ByteArray(0), 0)
private val EMPTY_BYTES = ByteArray(0)

class SendSession(private val bundle: ShareBundle, val code: String, private val device: String) {
    private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    @Volatile private var closed = false
    @Volatile private var doneNow = 0L
    @Volatile private var peerName: String? = null
    @Volatile private var pinNow: String? = null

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
            val thumb = it.thumb?.let { b -> Base64.encodeToString(b, Base64.NO_WRAP) } ?: ""
            items.put(JSONObject().put("title", it.title).put("series", it.series).put("thumb", thumb).put("files", files))
        }
        JSONObject().put("v", PROTO).put("device", device).put("items", items).toString().toByteArray(Charsets.UTF_8)
    }

    private fun acceptAndAuth(srv: ServerSocket, master: ByteArray): Secure {
        while (true) {
            val sock = try {
                srv.accept()
            } catch (e: SocketTimeoutException) {
                throw ShareException(S(R.string.k058))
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
            onUpdate(ShareProgress(S(R.string.k059), 0, total, needPeer = true))
            val srv = server ?: throw ShareException(S(R.string.k060))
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
                    onUpdate(
                        ShareProgress(
                            S(R.string.k061), doneNow, total,
                            detail = tech(e), needPeer = true, peer = peerName, pin = pinNow
                        )
                    )
                }
            }
            onUpdate(ShareProgress(S(R.string.k062), total, total, finished = true, peer = peerName, pin = pinNow))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onUpdate(
                ShareProgress(
                    total = total, error = if (closed) S(R.string.k063) else msgFor(e),
                    detail = if (closed) null else tech(e), peer = peerName, pin = pinNow
                )
            )
        } finally {
            close()
        }
    }

    private fun transfer(chan: Secure, onUpdate: (ShareProgress) -> Unit) {
        val total = bundle.totalBytes
        val hello = chan.recv()
        if (hello.type != 'N') throw ShareException(S(R.string.k064))
        peerName = String(hello.data, hello.off, hello.len, Charsets.UTF_8)
        pinNow = chan.pin
        onUpdate(ShareProgress(S(R.string.k065), doneNow, total, peer = peerName, pin = pinNow))
        chan.send('M', manifestBytes)
        client?.soTimeout = 5 * 60 * 1000   // المستخدم قدامه وقت يوافق
        val reply = chan.recv()
        client?.soTimeout = 60000
        if (reply.type == 'X') throw ShareException(S(R.string.k066))
        val flat = bundle.flat
        if (reply.type != 'O' || reply.len != flat.size * 8) throw ShareException(S(R.string.k067))
        val bb = ByteBuffer.wrap(reply.data, reply.off, reply.len)
        val offsets = LongArray(flat.size) { bb.long }
        val meter = Meter(total, offsets.sum(), onUpdate, S(R.string.k068), peerName, pinNow)
        flat.forEachIndexed { i, f ->
            if (closed) throw IOException("closed")
            sendFile(chan, f, offsets[i].coerceIn(0L, f.size), meter)
        }
        chan.send('E')
        try { chan.recv() } catch (e: IOException) { }
    }

    /** قراءة الملف + حساب SHA-256 على خيط، والتشفير والإرسال على خيط تاني (pipeline) */
    private fun sendFile(sec: Secure, f: FlatFile, offset: Long, meter: Meter) {
        if (f.size == 0L || offset >= f.size) return
        var start = offset
        var attempt = 0
        while (true) {
            var sent = 0L
            val s0 = start
            val md = MessageDigest.getInstance("SHA-256")
            val free = ArrayBlockingQueue<Chunk>(PIPE)
            val full = ArrayBlockingQueue<Chunk>(PIPE + 1)
            repeat(PIPE) { free.put(Chunk(ByteArray(CHUNK), 0)) }
            val err = AtomicReference<Throwable?>(null)
            val reader = Thread {
                try {
                    FileInputStream(f.file).use { fis ->
                        val tmp = ByteArray(CHUNK)
                        var left = s0
                        while (left > 0) {
                            val n = fis.read(tmp, 0, minOf(tmp.size.toLong(), left).toInt())
                            if (n <= 0) throw ShareException(S(R.string.k069))
                            md.update(tmp, 0, n)
                            left -= n
                        }
                        var pos = s0
                        while (pos < f.size) {
                            val c = free.take()
                            val n = fis.read(c.buf, 0, minOf(c.buf.size.toLong(), f.size - pos).toInt())
                            if (n <= 0) throw ShareException(S(R.string.k069))
                            md.update(c.buf, 0, n)
                            c.len = n
                            pos += n
                            full.put(c)
                        }
                    }
                } catch (t: Throwable) {
                    err.set(t)
                } finally {
                    full.offer(DONE_CHUNK)
                }
            }
            reader.isDaemon = true
            reader.start()
            try {
                while (true) {
                    val c = full.take()
                    if (c === DONE_CHUNK) break
                    sec.send('D', c.buf, 0, c.len)
                    sent += c.len
                    meter.add(c.len.toLong(), f.rel)
                    free.put(c)
                }
            } catch (t: Throwable) {
                reader.interrupt()
                throw t
            }
            reader.join()
            err.get()?.let { throw it }
            sec.send('H', md.digest())
            val r = sec.recv()
            when {
                r.type == 'K' -> return
                r.type == 'R' && attempt == 0 -> { attempt++; meter.sub(sent); start = 0 }
                else -> throw ShareException(S(R.string.k070, f.rel))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------
// المستقبل: عرض للموافقة، وبعدين استقبال على خيطين، ولو الاتصال قطع بيرجع لوحده
// ---------------------------------------------------------------------------------------
class ReceiveSession(
    private val ctx: Context,
    private val libRoot: File,
    private val host: String,
    private val port: Int,
    private val code: String,
    private val network: Network? = null,
    private val device: String = "Android"
) {
    @Volatile private var sock: Socket? = null
    @Volatile private var closed = false
    @Volatile private var gotConnected = false
    @Volatile private var accepted = false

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
                    s.receiveBufferSize = 1 shl 20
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
        s.receiveBufferSize = 1 shl 20
        s.connect(InetSocketAddress(host, port), 10000)
        return s
    }

    suspend fun run(onUpdate: (ShareProgress) -> Unit, confirm: suspend (Offer) -> Boolean): ReceivedBundle? =
        withContext(Dispatchers.IO) {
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
                        result = transferOnce(wrapped, confirm)
                    } catch (e: ShareException) {
                        throw e
                    } catch (e: IOException) {
                        if (closed) throw e
                        if (gotConnected) { attempts = 0; gotConnected = false }
                        attempts++
                        if (attempts > 40) throw e
                        wrapped(ShareProgress(S(R.string.k071, attempts), doneNow, totalNow, detail = tech(e)))
                        delay(2000)
                    }
                }
                result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onUpdate(ShareProgress(error = if (closed) S(R.string.k072) else msgFor(e), detail = if (closed) null else tech(e)))
                null
            } finally {
                close()
            }
        }

    private suspend fun transferOnce(onUpdate: (ShareProgress) -> Unit, confirm: suspend (Offer) -> Boolean): ReceivedBundle {
        onUpdate(ShareProgress(S(R.string.k073)))
        val s = connect()
        s.tcpNoDelay = true
        s.soTimeout = 20000
        val sec = Handshake.client(s, Handshake.master(code))
        s.soTimeout = 60000
        gotConnected = true
        sec.send('N', device.toByteArray(Charsets.UTF_8))

        val mf = sec.recv()
        if (mf.type != 'M') throw ShareException(S(R.string.k074))
        val json = JSONObject(String(mf.data, mf.off, mf.len, Charsets.UTF_8))
        if (json.optInt("v", 0) < PROTO) throw ShareException(S(R.string.k075))
        val peer = json.optString("device", S(R.string.k076))
        val itemsJson = json.getJSONArray("items")
        val items = ArrayList<ReceivedItem>()
        val offerItems = ArrayList<OfferItem>()
        val flat = ArrayList<RFile>()
        for (i in 0 until itemsJson.length()) {
            val o = itemsJson.getJSONObject(i)
            val arr = o.getJSONArray("files")
            val list = (0 until arr.length()).map {
                val fo = arr.getJSONObject(it)
                RFile(i, fo.getString("rel"), fo.getLong("size"))
            }
            val title = o.getString("title")
            val series = o.getBoolean("series")
            items.add(ReceivedItem(i, title, series, list))
            val thumb = o.optString("thumb", "").takeIf { it.isNotEmpty() }?.let {
                try { Base64.decode(it, Base64.DEFAULT) } catch (e: Exception) { null }
            }
            offerItems.add(OfferItem(title, series, list.size, list.sumOf { it.size }, thumb))
            flat.addAll(list)
        }
        if (flat.size > 20000) throw ShareException(S(R.string.k077))

        val id = MessageDigest.getInstance("SHA-256").digest(mf.data.copyOfRange(mf.off, mf.off + mf.len))
            .joinToString("") { "%02x".format(it) }.take(16)
        val stage = File(libRoot, ".incoming/$id")
        stage.mkdirs()
        val canon = stage.canonicalPath + File.separator
        for (f in flat) {
            if (!safeRel(f.rel) || f.size < 0 || !pathOf(stage, f, false).canonicalPath.startsWith(canon))
                throw ShareException(S(R.string.k078))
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
        val total = flat.sumOf { it.size }
        val need = total - offsets.sum()
        if (need > stage.usableSpace - 100L * 1024 * 1024) {
            sec.send('X')
            throw ShareException(S(R.string.k079, need / 1048576))
        }
        if (!accepted) {
            onUpdate(ShareProgress(S(R.string.k080), 0, total, peer = peer, pin = sec.pin))
            val ok = confirm(Offer(peer, sec.pin, offerItems, total, stage.usableSpace))
            if (!ok) {
                sec.send('X')
                throw ShareException(S(R.string.k081))
            }
            accepted = true
        }
        val ob = ByteBuffer.allocate(flat.size * 8)
        offsets.forEach { ob.putLong(it) }
        sec.send('O', ob.array())

        val meter = Meter(total, offsets.sum(), onUpdate, S(R.string.k082), peer, sec.pin)
        onUpdate(ShareProgress(S(R.string.k082), offsets.sum(), total, peer = peer, pin = sec.pin))
        flat.forEachIndexed { i, f ->
            if (closed) throw IOException("closed")
            receiveFile(sec, stage, f, offsets[i], meter)
        }
        val end = sec.recv()
        if (end.type != 'E') throw ShareException(S(R.string.k083))
        sec.send('K')
        onUpdate(ShareProgress(S(R.string.k084), total, total, 0, "", peer = peer, pin = sec.pin))
        return ReceivedBundle(stage, items)
    }

    private fun pathOf(stage: File, f: RFile, part: Boolean): File =
        File(File(stage, f.item.toString()), if (part) f.rel + ".part" else f.rel)

    /** خيط بيقرا من الشبكة، وخيط بيفك التشفير ويحسب SHA ويكتب على التخزين */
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
            val q = ArrayBlockingQueue<ByteArray>(PIPE + 2)
            val err = AtomicReference<Throwable?>(null)
            val raf = RandomAccessFile(part, "rw")
            try {
                raf.setLength(off)
                if (off > 0) {
                    raf.seek(0)
                    val buf = ByteArray(CHUNK)
                    var left = off
                    while (left > 0) {
                        val n = raf.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n <= 0) throw ShareException(S(R.string.k085))
                        md.update(buf, 0, n)
                        left -= n
                    }
                }
                raf.seek(off)
                val worker = Thread {
                    try {
                        while (true) {
                            val ct = q.take()
                            if (ct.isEmpty()) break
                            val fr = sec.decrypt(ct)
                            if (fr.type != 'D') throw ShareException(S(R.string.k086))
                            raf.write(fr.data, fr.off, fr.len)
                            md.update(fr.data, fr.off, fr.len)
                            meter.add(fr.len.toLong(), f.rel)
                        }
                    } catch (t: Throwable) {
                        err.set(t)
                    }
                }
                worker.isDaemon = true
                worker.start()
                try {
                    while (pos < f.size && err.get() == null) {
                        val ct = sec.recvRaw()
                        pos += (ct.size - 17).toLong()
                        if (pos > f.size) throw ShareException(S(R.string.k087))
                        while (!q.offer(ct, 300, TimeUnit.MILLISECONDS)) {
                            if (err.get() != null) break
                        }
                    }
                } finally {
                    while (!q.offer(EMPTY_BYTES, 300, TimeUnit.MILLISECONDS)) {
                        if (err.get() != null || !worker.isAlive) break
                    }
                }
                worker.join()
                err.get()?.let { throw it }
            } finally {
                try { raf.close() } catch (e: Exception) { }
            }
            val h = sec.recv()
            if (h.type != 'H' || h.len != 32) throw ShareException(S(R.string.k086))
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
            if (attempt++ >= 1) throw ShareException(S(R.string.k088, f.rel))
            meter.sub(pos - off)
            off = 0
        }
    }
}
