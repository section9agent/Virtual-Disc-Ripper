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

    fun stopIf(d: Drive) { if (driveId == d.id) stop() }

    fun stop() {
        stop = true
        thread?.join(500)
        thread = null
        driveId = -1
        trackNo = -1
        position = 0f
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
