package com.section9agent.vdr.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.section9agent.vdr.Drive
import com.section9agent.vdr.engine.Metadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** Turns any picture into something fit for tags: upright, at most 1400 px, JPEG or PNG. */
object CoverImage {
    private const val MAX = 1400

    fun prepare(bytes: ByteArray, square: Boolean = false): ByteArray {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        if (o.outWidth <= 0) throw IOException("That isn't a picture this phone can read")
        val simple = o.outMimeType == "image/jpeg" || o.outMimeType == "image/png"
        if (!square && simple && maxOf(o.outWidth, o.outHeight) <= MAX && bytes.size <= 2_000_000) return bytes
        var bmp = decode(bytes, maxOf(o.outWidth, o.outHeight))
        if (square && bmp.width != bmp.height) {
            val s = minOf(bmp.width, bmp.height)
            bmp = Bitmap.createBitmap(bmp, (bmp.width - s) / 2, (bmp.height - s) / 2, s, s)
        }
        val scale = MAX.toFloat() / maxOf(bmp.width, bmp.height)
        if (scale < 1f) bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        val flat = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply { drawColor(android.graphics.Color.WHITE); drawBitmap(bmp, 0f, 0f, null) }
        return ByteArrayOutputStream().also { flat.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
    }

    private fun decode(bytes: ByteArray, longest: Int): Bitmap {
        val sample = (longest / (MAX * 2)).coerceAtLeast(1)
        // ImageDecoder also turns phone photos the right way up
        if (Build.VERSION.SDK_INT >= 28) return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { d, _, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            d.setTargetSampleSize(sample)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IOException("That isn't a picture this phone can read")
    }
}

/** Change the album art: a picture from the phone, a link, crop to square, or none. Nothing changes until Save. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CoverDialog(d: Drive, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(d.cover) }
    var link by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val bmp = remember(draft) { draft?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }

    fun load(block: () -> ByteArray) {
        scope.launch {
            busy = true
            error = null
            try {
                draft = withContext(Dispatchers.IO) { block() }
            } catch (e: Exception) {
                error = e.message ?: "Couldn't use that picture"
            } catch (_: OutOfMemoryError) {
                error = "That picture is too big for this phone to open"
            }
            busy = false
        }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) load {
            val raw = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: throw IOException("Couldn't open that picture")
            CoverImage.prepare(raw)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Album art") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(210.dp).clip(RoundedCornerShape(12.dp)).background(Neon.Surface)
                    .border(1.dp, Neon.Muted.copy(alpha = 0.4f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                    if (bmp != null) Image(bmp.asImageBitmap(), "Cover preview", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    else Text("No cover", color = Neon.Muted)
                }
                if (bmp != null) Text("${bmp.width} × ${bmp.height} · ${(draft?.size ?: 0) / 1024} KB", style = Mono, color = Neon.Muted)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon.Pink)
                error?.let { Text(it, color = Neon.Bad, fontSize = 13.sp) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick.launch(arrayOf("image/*")) }, enabled = !busy) { Text("Choose picture") }
                    if (bmp != null && bmp.width != bmp.height)
                        OutlinedButton(onClick = { val b = draft; if (b != null) load { CoverImage.prepare(b, square = true) } }, enabled = !busy) { Text("Crop to square") }
                    if (draft != null) OutlinedButton(onClick = { draft = null; error = null }, enabled = !busy) { Text("Remove") }
                }
                OutlinedTextField(link, { link = it }, label = { Text("Or paste a picture link") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (link.isNotBlank()) OutlinedButton(enabled = !busy, onClick = {
                    var url = link.trim()
                    if (url.startsWith("http://", true)) url = "https://" + url.substring(7)
                    if (!url.startsWith("https://", true)) url = "https://$url"
                    load { CoverImage.prepare(Metadata.download(url)) }
                }) { Text("Get picture") }
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = { d.updateCover(draft); onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
