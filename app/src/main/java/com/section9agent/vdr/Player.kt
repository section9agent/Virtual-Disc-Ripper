package com.section9agent.vdr

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.section9agent.vdr.engine.Disc
import com.section9agent.vdr.engine.Ripper
import com.section9agent.vdr.engine.game.GamePreview
import com.section9agent.vdr.engine.game.GameScanner
import com.section9agent.vdr.engine.game.Vgm
import java.io.File

/** Previews a track straight from the image, like pressing play on a CD player. */
class Player {
    var driveId by mutableIntStateOf(-1)
    var trackNo by mutableIntStateOf(-1)
    var position by mutableStateOf(0f) // 0..1
    @Volatile private var stop = false
    private var thread: Thread? = null

    fun isPlaying(d: Drive, track: Int) = driveId == d.id && trackNo == track

    fun toggle(d: Drive, row: TrackRow) {
        if (isPlaying(d, row.track.number)) stop() else play(d, row)
    }

    fun stopIf(d: Drive) { if (driveId == d.id || gameDrive == d.id) stop() }

    fun stop() {
        stop = true
        thread?.join(500)
        thread = null
        driveId = -1
        trackNo = -1
        position = 0f
        gameDrive = -1
        gameIndex = -1
        gameLoading = false
    }

    // ---------------------------------------------------------------- game music preview
    var gameDrive by mutableIntStateOf(-1)
    var gameIndex by mutableIntStateOf(-1)
    var gameEntry by mutableIntStateOf(0)
    var gameEntries by mutableIntStateOf(0)
    var gameLabel by mutableStateOf("")
    var gameLoading by mutableStateOf(false)
    data class SongLabel(val name: String, val seconds: Double)
    /** Songs found inside an archive or sound bank, per item, once it has been opened. (XA songs are known from the scan.) */
    val gameSongs = androidx.compose.runtime.mutableStateMapOf<String, List<SongLabel>>()
    /** Last preview problem per item index (e.g. a format vgmstream can't play). */
    val gameErrors = androidx.compose.runtime.mutableStateMapOf<String, String>()

    fun isPlayingGame(d: Drive, index: Int) = gameDrive == d.id && gameIndex == index

    fun toggleGame(d: Drive, index: Int, item: GameScanner.Item, cacheDir: File) {
        if (isPlayingGame(d, index)) stop() else playGame(d, index, item, 0, cacheDir)
    }

    /** Plays an item found by the game music scan (entry = track inside an AFS archive). */
    fun playGame(d: Drive, index: Int, item: GameScanner.Item, entry: Int, cacheDir: File) {
        stop()
        stop = false
        gameDrive = d.id
        gameIndex = index
        gameEntry = entry
        gameLoading = true
        gameLabel = "Loading…"
        val key = "${d.id}:$index"
        gameErrors.remove(key)
        val t = Thread {
            var at: AudioTrack? = null
            try {
                val list = GamePreview.prepare(d.disc, item, cacheDir)
                if (stop) return@Thread
                if (list.isEmpty()) throw java.io.IOException("Nothing playable inside")
                val p = list[entry.coerceIn(0, list.size - 1)]
                gameEntries = list.size
                if (list.size > 1) gameSongs[key] = list.map { SongLabel(it.label, it.seconds) }
                if (p.cdda) {
                    gameLabel = "CD audio · 44100 Hz stereo"
                    gameLoading = false
                    at = track(44100, 2)
                    at!!.play()
                    val buf = ByteArray(Disc.SECTOR * 15)
                    var lba = p.lba
                    val end = p.lba + p.sectors
                    while (!stop && lba < end) {
                        val n = minOf(15, end - lba)
                        d.disc.readSectors(lba, n, buf, 0)
                        at!!.write(buf, 0, n * Disc.SECTOR)
                        lba += n
                        position = (lba - p.lba).toFloat() / p.sectors.coerceAtLeast(1)
                    }
                } else {
                    Vgm.open(p.file!!.absolutePath, p.subsong).use { v ->
                        gameLabel = (if (list.size > 1) p.label + " · " else "") + v.describe()
                        gameLoading = false
                        at = track(v.sampleRate, v.channels)
                        at!!.play()
                        val frames = 2048
                        val buf = ShortArray(frames * v.channels)
                        var done = 0L
                        while (!stop) {
                            val n = v.fill(buf, frames)
                            if (n <= 0) break
                            at!!.write(buf, 0, n * v.channels)
                            done += n
                            position = if (v.samples > 0) (done.toFloat() / v.samples).coerceAtMost(1f) else 0f
                        }
                    }
                }
            } catch (e: Exception) {
                gameErrors[key] = e.message ?: "Can't preview this"
            } finally {
                try { at?.stop() } catch (_: Exception) { }
                at?.release()
                gameLoading = false
                if (!stop) { gameDrive = -1; gameIndex = -1; position = 0f }
            }
        }
        thread = t
        t.start()
    }

    private fun track(rate: Int, channels: Int): AudioTrack {
        val mask = if (channels == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
        val minBuf = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(maxOf(minBuf * 4, rate))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    fun play(d: Drive, row: TrackRow) {
        stop()
        stop = false
        driveId = d.id
        trackNo = row.track.number
        val r = Ripper.range(d.disc, row.track, Ripper.GapMode.LEAVE_OUT)
        val t = Thread {
            val minBuf = AudioTrack.getMinBufferSize(44100, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val at = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(44100).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minBuf * 4, Disc.SECTOR * 75))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            try {
                at.play()
                val buf = ByteArray(Disc.SECTOR * 15)
                var lba = r.start
                while (!stop && lba < r.end) {
                    val n = minOf(15, r.end - lba)
                    d.disc.readSectors(lba, n, buf, 0)
                    at.write(buf, 0, n * Disc.SECTOR)
                    lba += n
                    position = (lba - r.start).toFloat() / r.sectors().coerceAtLeast(1)
                }
            } catch (_: Exception) {
            } finally {
                try { at.stop() } catch (_: Exception) { }
                at.release()
                if (!stop) { driveId = -1; trackNo = -1; position = 0f }
            }
        }
        thread = t
        t.start()
    }
}
