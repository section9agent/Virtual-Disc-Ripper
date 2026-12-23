package com.section9agent.vdr

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.section9agent.vdr.engine.ByteSource
import com.section9agent.vdr.engine.ChdFile
import com.section9agent.vdr.engine.FileResolver
import com.section9agent.vdr.engine.ImageOpener
import com.section9agent.vdr.engine.NativeLib
import com.section9agent.vdr.engine.OutputFile
import com.section9agent.vdr.engine.RipJob
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.util.Locale

/** Storage Access Framework helpers: browsing folders, reading images, writing rips. */
object Saf {

    data class Child(val name: String, val docId: String, val isDir: Boolean, val size: Long)

    /** A disc image found in a library folder. */
    /** A disc image found in a library folder: either inside a SAF tree, or in a real directory (dir). */
    data class FoundImage(val name: String, val treeUri: Uri?, val folderDocId: String?, val dir: File?, val folderPath: String, val size: Long)

    fun treeRootDocId(treeUri: Uri): String = DocumentsContract.getTreeDocumentId(treeUri)

    fun children(ctx: Context, treeUri: Uri, docId: String): List<Child> {
        val out = ArrayList<Child>()
        val q = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        try {
            ctx.contentResolver.query(q, cols, null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0) ?: continue
                    val id = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    val size = if (c.isNull(3)) 0L else c.getLong(3)
                    out.add(Child(name, id, mime == DocumentsContract.Document.MIME_TYPE_DIR, size))
                }
            }
        } catch (_: Exception) {
        }
        return out
    }

    /** Finds disc images under a library folder (a few levels deep). */
    fun scan(ctx: Context, treeUri: Uri, maxDepth: Int = 5): List<FoundImage> {
        val found = ArrayList<FoundImage>()
        fun walk(docId: String, path: String, depth: Int) {
            val kids = children(ctx, treeUri, docId)
            val files = kids.filter { !it.isDir }
            val entries = ImageOpener.libraryEntries(files.map { it.name })
            for (e in entries) {
                val f = files.first { it.name == e }
                found.add(FoundImage(f.name, treeUri, docId, null, path, f.size))
            }
            if (depth < maxDepth) for (k in kids.filter { it.isDir }.sortedBy { it.name.lowercase(Locale.ROOT) })
                walk(k.docId, if (path.isEmpty()) k.name else "$path/${k.name}", depth + 1)
        }
        walk(treeRootDocId(treeUri), "", 0)
        return found
    }

    fun treeName(ctx: Context, treeUri: Uri): String =
        DocumentFile.fromTreeUri(ctx, treeUri)?.name ?: treeUri.lastPathSegment ?: "Folder"

    fun displayName(ctx: Context, uri: Uri): String {
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
            }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "image"
    }

    fun openSource(ctx: Context, uri: Uri, name: String): ByteSource {
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "r") ?: throw IOException("Can't open $name")
        val fis = FileInputStream(pfd.fileDescriptor)
        val owner = Closeable {
            try { fis.close() } catch (_: Exception) { }
            try { pfd.close() } catch (_: Exception) { }
        }
        return ByteSource.ChannelSource(fis.channel, name, owner)
    }

    /** Decodes FLAC (libFLAC) or anything Android can play (MediaCodec) into a CD-format PCM cache file. */
    fun decodeToPcm(ctx: Context, uri: Uri, name: String): ByteSource {
        val dir = File(ctx.cacheDir, "decoded").apply { mkdirs() }
        val out = File(dir, "${name.hashCode().toUInt()}_${System.nanoTime()}.pcm")
        out.deleteOnExit()
        if (name.lowercase(Locale.ROOT).endsWith(".flac")) {
            NativeLib.ensureLoaded()
            ctx.contentResolver.openFileDescriptor(uri, "r").use { pfd ->
                if (pfd == null) throw IOException("Can't open $name")
                val r = NativeLib.flacDecode(pfd.fd, null, -1, out.absolutePath)
                if (r == -2L) throw IOException("$name isn't 44.1 kHz audio, so it can't be a CD image")
                if (r < 0) throw IOException("Couldn't decode $name (error $r)")
            }
        } else {
            mediaCodecDecode(ctx, uri, name, out)
        }
        val src = ByteSource.ChannelSource.ofFile(out)
        return object : ByteSource by src {
            override fun close() {
                src.close()
                out.delete()
            }
        }
    }

    private fun mediaCodecDecode(ctx: Context, uri: Uri, name: String, out: File) {
        val ex = MediaExtractor()
        ex.setDataSource(ctx, uri, null)
        var track = -1
        var fmt: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            if ((f.getString(MediaFormat.KEY_MIME) ?: "").startsWith("audio/")) { track = i; fmt = f; break }
        }
        if (track < 0 || fmt == null) throw IOException("$name has no audio Android can decode (APE / WavPack aren't supported — convert to FLAC)")
        ex.selectTrack(track)
        val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(fmt, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var encoding = AudioFormat.ENCODING_PCM_16BIT
        FileOutputStream(out).buffered(1 shl 16).use { os ->
            while (!outputDone) {
                if (!inputDone) {
                    val ii = codec.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = codec.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            codec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                    }
                }
                val oi = codec.dequeueOutputBuffer(info, 10_000)
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = codec.outputFormat
                    channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING)) encoding = of.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else if (oi >= 0) {
                    if (rate != 44100) throw IOException("$name is $rate Hz, not CD audio (44.1 kHz)")
                    val b = codec.getOutputBuffer(oi)!!
                    b.position(info.offset)
                    b.limit(info.offset + info.size)
                    val bytes = ByteArray(info.size)
                    b.get(bytes)
                    writePcm(os, bytes, channels, encoding)
                    codec.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                }
            }
        }
        codec.stop()
        codec.release()
        ex.release()
    }

    private fun writePcm(os: java.io.OutputStream, b: ByteArray, channels: Int, encoding: Int) {
        if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val fb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            val n = fb.remaining()
            val s = ShortArray(n) { (fb.get(it).coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
            writeShorts(os, s, channels)
            return
        }
        val sb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val s = ShortArray(sb.remaining())
        sb.get(s)
        writeShorts(os, s, channels)
    }

    private fun writeShorts(os: java.io.OutputStream, s: ShortArray, channels: Int) {
        val frames = s.size / channels
        val out = ByteArray(frames * 4)
        for (i in 0 until frames) {
            val l = s[i * channels].toInt()
            val r = if (channels > 1) s[i * channels + 1].toInt() else l
            out[i * 4] = l.toByte(); out[i * 4 + 1] = (l shr 8).toByte()
            out[i * 4 + 2] = r.toByte(); out[i * 4 + 3] = (r shr 8).toByte()
        }
        os.write(out)
    }

    fun openChd(ctx: Context, uri: Uri): ChdFile {
        ctx.contentResolver.openFileDescriptor(uri, "r").use { pfd ->
            if (pfd == null) throw IOException("Can't open CHD")
            return NativeLib.openChd(pfd.fd, null) // the native side keeps its own dup of the fd
        }
    }
}

/** Resolves files inside one folder of a SAF tree (library mode). */
class TreeResolver(private val ctx: Context, val treeUri: Uri, val folderDocId: String) : FileResolver() {
    private var cache: List<Saf.Child>? = null
    private fun kids(): List<Saf.Child> = cache ?: Saf.children(ctx, treeUri, folderDocId).filter { !it.isDir }.also { cache = it }
    private fun uriOf(name: String): Uri {
        val c = kids().firstOrNull { it.name == name } ?: throw FileResolver.MissingFileException(name)
        return DocumentsContract.buildDocumentUriUsingTree(treeUri, c.docId)
    }

    override fun listNames(): List<String> = kids().map { it.name }
    override fun openExact(exactName: String): ByteSource = Saf.openSource(ctx, uriOf(exactName), exactName)
    override fun openDecodedPcm(exactName: String): ByteSource = Saf.decodeToPcm(ctx, uriOf(exactName), exactName)
    override fun openChd(exactName: String): ChdFile = Saf.openChd(ctx, uriOf(exactName))
}

/** Resolves files the user picked individually ("Open image files"). More can be added when one is missing. */
class PickedResolver(private val ctx: Context, private val base: FileResolver? = null) : FileResolver() {
    val files = LinkedHashMap<String, Uri>()

    fun add(uri: Uri): String {
        val n = Saf.displayName(ctx, uri)
        files[n] = uri
        return n
    }

    private fun uriOf(name: String) = files[name] ?: throw FileResolver.MissingFileException(name)
    override fun listNames(): List<String> = (base?.listNames() ?: emptyList()) + files.keys
    override fun openExact(exactName: String): ByteSource =
        if (files.containsKey(exactName) || base == null) Saf.openSource(ctx, uriOf(exactName), exactName) else base.open(exactName)
    override fun openDecodedPcm(exactName: String): ByteSource =
        if (files.containsKey(exactName) || base == null) Saf.decodeToPcm(ctx, uriOf(exactName), exactName) else base.openDecodedPcm(exactName)
    override fun openChd(exactName: String): ChdFile =
        if (files.containsKey(exactName) || base == null) Saf.openChd(ctx, uriOf(exactName)) else base.openChd(exactName)
}

/** Writes rips into the chosen output folder, creating sub-folders as needed. */
class SafOutputFolder(private val ctx: Context, private val treeUri: Uri) : RipJob.OutputFolder {
    private val root: DocumentFile = DocumentFile.fromTreeUri(ctx, treeUri) ?: throw IOException("Output folder is not available")
    private val dirCache = HashMap<String, DocumentFile>()

    private fun dirFor(path: String): DocumentFile {
        if (path.isEmpty()) return root
        dirCache[path]?.let { return it }
        var cur = root
        var sofar = ""
        for (part in path.split('/')) {
            sofar = if (sofar.isEmpty()) part else "$sofar/$part"
            val cached = dirCache[sofar]
            cur = cached ?: (cur.findFile(part)?.takeIf { it.isDirectory } ?: cur.createDirectory(part)
                ?: throw IOException("Couldn't create folder $part"))
            dirCache[sofar] = cur
        }
        return cur
    }

    private fun newFile(rel: String): Uri {
        val dir = dirFor(rel.substringBeforeLast('/', ""))
        val name = rel.substringAfterLast('/')
        dir.findFile(name)?.delete()
        val f = dir.createFile("application/octet-stream", name) ?: throw IOException("Couldn't create $name")
        return f.uri
    }

    override fun create(relativePath: String, mime: String): OutputFile {
        val uri = newFile(relativePath)
        val pfd = ctx.contentResolver.openFileDescriptor(uri, "rwt") ?: throw IOException("Can't write $relativePath")
        return SafOutputFile(pfd, relativePath.substringAfterLast('/'))
    }

    override fun writeBytes(relativePath: String, mime: String, data: ByteArray) {
        val uri = newFile(relativePath)
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(data) } ?: throw IOException("Can't write $relativePath")
    }

    override fun describe(): String = Saf.treeName(ctx, treeUri)

    override fun delete(relativePath: String) {
        runCatching { dirFor(relativePath.substringBeforeLast('/', "")).findFile(relativePath.substringAfterLast('/'))?.delete() }
    }
}

class SafOutputFile(private val pfd: ParcelFileDescriptor, private val name: String) : OutputFile {
    private var fos: FileOutputStream? = null
    override fun fd(): Int = pfd.fd
    override fun path(): String? = null
    override fun channel(): FileChannel {
        val f = fos ?: FileOutputStream(pfd.fileDescriptor).also { fos = it }
        return f.channel
    }
    override fun displayName(): String = name
    override fun close() {
        try { fos?.close() } catch (_: Exception) { }
        pfd.close()
    }
}
