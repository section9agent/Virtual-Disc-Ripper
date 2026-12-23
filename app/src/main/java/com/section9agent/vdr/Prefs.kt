package com.section9agent.vdr

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.section9agent.vdr.engine.AudioEncoder
import com.section9agent.vdr.engine.FileNaming
import com.section9agent.vdr.engine.Metadata
import com.section9agent.vdr.engine.RipJob
import com.section9agent.vdr.engine.Ripper

/** All user settings, persisted in SharedPreferences and observable from Compose. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("vdr", Context.MODE_PRIVATE)

    private fun str(key: String, def: String) = sp.getString(key, def) ?: def

    var outputTree by mutableStateOf(sp.getString("outputTree", null))
    var libraryFolders by mutableStateOf(sp.getStringSet("libraryFolders", emptySet())!!.toList().sorted())

    var formatFlac by mutableStateOf(sp.getBoolean("fmtFlac", true))
    var formatMp3 by mutableStateOf(sp.getBoolean("fmtMp3", false))
    var formatWav by mutableStateOf(sp.getBoolean("fmtWav", false))
    var flacLevel by mutableStateOf(sp.getInt("flacLevel", 8))
    var mp3Vbr by mutableStateOf(sp.getBoolean("mp3Vbr", false))
    var mp3Bitrate by mutableStateOf(sp.getInt("mp3Bitrate", 320))
    var mp3VbrQuality by mutableStateOf(sp.getInt("mp3VbrQ", 0))

    var gapMode by mutableStateOf(runCatching { Ripper.GapMode.valueOf(str("gapMode", "APPEND")) }.getOrDefault(Ripper.GapMode.APPEND))
    var ripHtoa by mutableStateOf(sp.getBoolean("ripHtoa", true))
    /** Put each rip into one zip instead of loose files. */
    var zipRip by mutableStateOf(sp.getBoolean("zipRip", false))
    var singleFile by mutableStateOf(sp.getBoolean("singleFile", false))
    var writeCue by mutableStateOf(sp.getBoolean("writeCue", true))
    var writeLog by mutableStateOf(sp.getBoolean("writeLog", true))
    var saveCover by mutableStateOf(sp.getBoolean("saveCover", true))
    var embedCover by mutableStateOf(sp.getBoolean("embedCover", true))
    var template by mutableStateOf(str("template", FileNaming.DEFAULT_TEMPLATE).let { if (it == FileNaming.OLD_TEMPLATE) FileNaming.DEFAULT_TEMPLATE else it })
    var imageTemplate by mutableStateOf(str("imageTemplate", FileNaming.DEFAULT_IMAGE_TEMPLATE).let { if (it == FileNaming.OLD_IMAGE_TEMPLATE) FileNaming.DEFAULT_IMAGE_TEMPLATE else it })
    var autoLookup by mutableStateOf(sp.getBoolean("autoLookup", true))
    var autoAccurateRip by mutableStateOf(sp.getBoolean("autoAR", false))

    var useMusicBrainz by mutableStateOf(sp.getBoolean("useMB", true))
    var useGnudb by mutableStateOf(sp.getBoolean("useGnudb", true))
    var useVgmdb by mutableStateOf(sp.getBoolean("useVgmdb", true))
    var useDiscogs by mutableStateOf(sp.getBoolean("useDiscogs", true))
    var gnudbEmail by mutableStateOf(str("gnudbEmail", ""))
    var cddbServer by mutableStateOf(str("cddbServer", "gnudb.gnudb.org"))
    var discogsToken by mutableStateOf(str("discogsToken", ""))

    var autoUpdate by mutableStateOf(sp.getBoolean("autoUpdate", true))
    /** "system", "light" (Aero gloss) or "dark" (Gloss console). */
    var themeMode by mutableStateOf(str("themeMode", "system"))

    fun save() {
        sp.edit()
            .putString("outputTree", outputTree)
            .putStringSet("libraryFolders", libraryFolders.toSet())
            .putBoolean("fmtFlac", formatFlac).putBoolean("fmtMp3", formatMp3).putBoolean("fmtWav", formatWav)
            .putInt("flacLevel", flacLevel).putBoolean("mp3Vbr", mp3Vbr).putInt("mp3Bitrate", mp3Bitrate)
            .putInt("mp3VbrQ", mp3VbrQuality)
            .putString("gapMode", gapMode.name).putBoolean("ripHtoa", ripHtoa).putBoolean("singleFile", singleFile).putBoolean("zipRip", zipRip)
            .putBoolean("writeCue", writeCue).putBoolean("writeLog", writeLog).putBoolean("saveCover", saveCover)
            .putBoolean("embedCover", embedCover).putString("template", template).putString("imageTemplate", imageTemplate)
            .putBoolean("autoLookup", autoLookup).putBoolean("autoAR", autoAccurateRip)
            .putBoolean("useMB", useMusicBrainz).putBoolean("useGnudb", useGnudb).putBoolean("useDiscogs", useDiscogs).putBoolean("useVgmdb", useVgmdb)
            .putString("gnudbEmail", gnudbEmail).putString("cddbServer", cddbServer).putString("discogsToken", discogsToken)
            .putBoolean("autoUpdate", autoUpdate)
            .putString("themeMode", themeMode)
            .apply()
    }

    fun outputUri(): Uri? = outputTree?.let { Uri.parse(it) }

    fun formats(): List<AudioEncoder.Format> = buildList {
        if (formatFlac) add(AudioEncoder.Format.FLAC)
        if (formatMp3) add(AudioEncoder.Format.MP3)
        if (formatWav) add(AudioEncoder.Format.WAV)
    }

    fun ripOptions(): RipJob.Options = RipJob.Options().also { o ->
        o.formats = formats().toMutableList()
        o.encoder.flacLevel = flacLevel
        o.encoder.mp3Vbr = mp3Vbr
        o.encoder.mp3Bitrate = mp3Bitrate
        o.encoder.mp3VbrQuality = mp3VbrQuality
        o.gapMode = gapMode
        o.ripHtoa = ripHtoa
        o.singleFile = singleFile
        o.writeCue = writeCue
        o.writeLog = writeLog
        o.saveCover = saveCover
        o.embedCover = embedCover
        o.template = template.ifBlank { FileNaming.DEFAULT_TEMPLATE }
        o.imageTemplate = imageTemplate.ifBlank { FileNaming.DEFAULT_IMAGE_TEMPLATE }
        o.appVersion = BuildConfig.VERSION_NAME
    }

    fun metadataSettings(): Metadata.Settings = Metadata.Settings().also { s ->
        s.musicBrainz = useMusicBrainz
        s.gnudb = useGnudb
        s.discogs = useDiscogs
        s.vgmdb = useVgmdb
        s.gnudbEmail = gnudbEmail
        s.cddbServer = cddbServer
        s.discogsToken = discogsToken
        s.appVersion = BuildConfig.VERSION_NAME
    }
}
