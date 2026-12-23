package com.section9agent.vdr

import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.section9agent.vdr.engine.AccurateRip
import com.section9agent.vdr.engine.AlbumInfo
import com.section9agent.vdr.engine.Disc
import com.section9agent.vdr.engine.DiscIds
import com.section9agent.vdr.engine.FileResolver
import com.section9agent.vdr.engine.Http
import com.section9agent.vdr.engine.ImageOpener
import com.section9agent.vdr.engine.Metadata
import com.section9agent.vdr.engine.Ripper
import com.section9agent.vdr.engine.Tags
import com.section9agent.vdr.engine.Track
import com.section9agent.vdr.engine.game.GameScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One track row on a drive's rip screen (editable). */
class TrackRow(val track: Track) {
    var selected by mutableStateOf(track.audio)
    var title by mutableStateOf(track.title ?: "")
    var artist by mutableStateOf(track.performer ?: "")
    var composer by mutableStateOf(track.songwriter ?: "")
    var isrc by mutableStateOf(track.isrc ?: "")
    var mbid by mutableStateOf("")
    /** Copy CRC from the last rip, AccurateRip confidence, etc. */
    var status by mutableStateOf("")
}

sealed class RipState {
    data object Idle : RipState()
    data object Queued : RipState()
    data class Running(val progress: Float, val label: String) : RipState()
    data class Done(val message: String, val ok: Boolean) : RipState()
}

/** A mounted image = a virtual CD drive. */
class Drive(val id: Int, val letter: Char, val disc: Disc, val resolver: FileResolver, val imageName: String) {
    val ids: DiscIds = DiscIds.of(disc)
    val rows = disc.tracks.map { TrackRow(it) }

    var albumTitle by mutableStateOf(disc.title ?: "")
    var albumArtist by mutableStateOf(disc.performer ?: "")
    var date by mutableStateOf(disc.date ?: "")
    var genre by mutableStateOf(disc.genre ?: "")
    var label by mutableStateOf("")
    var catalogNumber by mutableStateOf("")
    var barcode by mutableStateOf(disc.catalog ?: "")
    var discNumber by mutableIntStateOf(1)
    var discTotal by mutableIntStateOf(1)
    var source by mutableStateOf(if (disc.title != null || disc.performer != null) "Image (CD-Text / cue)" else "")
    var mbAlbumId: String? = null
    var mbArtistId: String? = null
    var mbReleaseGroupId: String? = null
    var discogsId: String? = null

    var cover by mutableStateOf<ByteArray?>(null)
    var coverBitmap by mutableStateOf<ImageBitmap?>(null)
    var coverSize = 0 to 0
    var coverMime = "image/jpeg"

    var candidates by mutableStateOf<List<AlbumInfo>>(emptyList())
    var lookupBusy by mutableStateOf(false)
    var lookupMessage by mutableStateOf("")

    var arReport by mutableStateOf<AccurateRip.Report?>(null)
    var arBusy by mutableStateOf(false)
    var arProgress by mutableStateOf(0f)

    var ripState by mutableStateOf<RipState>(RipState.Idle)
    var swapped by mutableStateOf(false)

    // Game music scan / pack
    var gameScan by mutableStateOf<GameScanner.Result?>(null)
    val gameSelected = mutableStateListOf<Boolean>()
    /** Which multi-song items show their song list, and how many rows of it. */
    val gameOpen = androidx.compose.runtime.mutableStateMapOf<Int, Int>()
    var gameBusy by mutableStateOf(false)
    var gameProgress by mutableStateOf(0f)
    var gameMessage by mutableStateOf("")
    var packState by mutableStateOf<RipState>(RipState.Idle)

    val title: String get() = albumTitle.ifBlank { imageName.substringBeforeLast('.') }

    fun selectedRows() = rows.filter { it.selected && it.track.audio }

    fun albumTags(): Tags = Tags().also { t ->
        t.album = albumTitle.ifBlank { null }
        t.albumArtist = albumArtist.ifBlank { null }
        t.artist = t.albumArtist
        t.date = date.ifBlank { null }
        t.genre = genre.ifBlank { null }
        t.label = label.ifBlank { null }
        t.catalogNumber = catalogNumber.ifBlank { null }
        t.barcode = barcode.ifBlank { null }
        t.discNumber = discNumber
        t.discTotal = discTotal
        t.mbAlbumId = mbAlbumId
        t.mbAlbumArtistId = mbArtistId
        t.mbArtistId = mbArtistId
        t.mbReleaseGroupId = mbReleaseGroupId
        t.discogsReleaseId = discogsId
        t.mbDiscId = ids.musicBrainz
        t.cover = cover
        t.coverMime = coverMime
        t.coverWidth = coverSize.first
        t.coverHeight = coverSize.second
    }

    fun trackTags(rowsToRip: List<TrackRow>): List<Tags> {
        val album = albumTags()
        val total = disc.tracks.maxOf { it.number }
        return rowsToRip.map { r ->
            album.copy().also { t ->
                t.trackNumber = r.track.number
                t.trackTotal = total
                t.title = r.title.ifBlank { "Track %02d".format(r.track.number) }
                t.artist = r.artist.ifBlank { null } ?: album.albumArtist
                t.composer = r.composer.ifBlank { null }
                t.isrc = r.isrc.ifBlank { null }
                t.mbTrackId = r.mbid.ifBlank { null }
            }
        }
    }

    fun updateCover(bytes: ByteArray?) {
        cover = bytes
        if (bytes == null) { coverBitmap = null; coverSize = 0 to 0; return }
        val opts = BitmapFactory.Options()
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        coverBitmap = bmp?.asImageBitmap()
        coverSize = (bmp?.width ?: 0) to (bmp?.height ?: 0)
        coverMime = if (bytes.size > 4 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) "image/png" else "image/jpeg"
    }

    /** Applies a looked-up release to the album and tracks. */
    fun apply(a: AlbumInfo) {
        if (!a.title.isNullOrBlank()) albumTitle = a.title
        if (!a.artist.isNullOrBlank()) albumArtist = a.artist
        date = a.date ?: date
        genre = a.genre ?: genre
        label = a.label ?: ""
        catalogNumber = a.catalogNumber ?: ""
        barcode = a.barcode ?: barcode
        discNumber = a.discNumber
        discTotal = a.discTotal
        source = a.source + if (a.exactMatch) " (exact disc match)" else ""
        mbAlbumId = if (a.source == "MusicBrainz") a.id else null
        mbArtistId = if (a.source == "MusicBrainz") a.artistId else null
        mbReleaseGroupId = if (a.source == "MusicBrainz") a.releaseGroupId else null
        discogsId = if (a.source == "Discogs") a.id else null
        for (r in rows) {
            if (!r.track.audio) continue
            val t = a.trackFor(disc, r.track) ?: continue
            r.title = t.title ?: r.title
            r.artist = t.artist ?: albumArtist
            r.isrc = t.isrc ?: r.isrc
            r.mbid = t.mbid ?: ""
            if (!t.composer.isNullOrBlank()) r.composer = t.composer
        }
    }
}

/** Keeps the mounted drives and does the slow work (lookups, AccurateRip) off the main thread. */
class DriveManager(private val app: VdrApp) {
    val drives = mutableStateListOf<Drive>()
    var selected by mutableIntStateOf(-1)
    private var nextId = 1

    private fun freeLetter(): Char {
        val used = drives.map { it.letter }.toSet()
        for (c in 'A'..'Z') if (c !in used) return c
        return '?'
    }

    /** Mounts an image. Throws FileResolver.MissingFileException when a referenced file is missing. */
    suspend fun mount(name: String, resolver: FileResolver): Drive {
        val disc = withContext(Dispatchers.IO) { ImageOpener.open(name, resolver) }
        val d = Drive(nextId++, freeLetter(), disc, resolver, name)
        drives.add(d)
        selected = drives.size - 1
        return d
    }

    fun eject(d: Drive) {
        app.player.stopIf(d)
        val i = drives.indexOf(d)
        drives.remove(d)
        try { d.disc.close() } catch (_: Exception) { }
        if (drives.isEmpty()) selected = -1 else if (selected >= drives.size || selected > i) selected = (selected - 1).coerceAtLeast(0)
    }

    fun byId(id: Int) = drives.firstOrNull { it.id == id }

    suspend fun setSwap(d: Drive, swap: Boolean) {
        if (d.swapped == swap) return
        withContext(Dispatchers.IO) { d.disc.setSwapAudio(true) }
        d.swapped = swap
    }

    /** Looks the disc up in every enabled database. */
    suspend fun lookup(d: Drive, autoApplyExact: Boolean = false) {
        val p = app.prefs.metadataSettings()
        Http.userAgent = "VirtualDiscRipper/${BuildConfig.VERSION_NAME} ( https://github.com/${BuildConfig.GITHUB_REPO} )"
        d.lookupBusy = true
        d.lookupMessage = "Looking up…"
        val audioCount = d.disc.audioTracks().size
        val allCount = d.disc.tracks.size
        val found = ArrayList<AlbumInfo>()
        val problems = ArrayList<String>()
        withContext(Dispatchers.IO) {
            if (p.musicBrainz) try {
                found += Metadata.musicBrainzByDisc(d.ids, allCount, audioCount)
            } catch (e: Exception) { problems += "MusicBrainz: ${e.message}" }
            if (p.gnudb) try {
                found += Metadata.cddb(d.ids, p)
            } catch (e: Exception) { problems += "CDDB: ${e.message}" }
            if (p.vgmdb) try {
                found += Metadata.vgmdbDisc(d.ids, p)
            } catch (e: Exception) { problems += "VGMdb disc lookup: ${e.message}" }
            // Name searches. With no title in the image, use the file name as a guess.
            val artist = d.albumArtist.ifBlank { null } ?: found.firstOrNull()?.artist
            val album = d.albumTitle.ifBlank { null } ?: found.firstOrNull()?.title ?: Metadata.titleFromFile(d.imageName).ifBlank { null }
            if (found.isEmpty() && p.musicBrainz && album != null) try {
                found += Metadata.musicBrainzSearch(artist, album, allCount, audioCount)
            } catch (e: Exception) { problems += "MusicBrainz search: ${e.message}" }
            if (p.vgmdb && album != null) try {
                found += Metadata.vgmdbSearch(album).take(8)
            } catch (e: Exception) { problems += NO_VGMDB_SEARCH }
            if (p.discogs) try {
                val barcode = d.barcode.ifBlank { null } ?: found.firstOrNull { !it.barcode.isNullOrBlank() }?.barcode
                val q = listOfNotNull(artist, album).joinToString(" ")
                val byCode = if (barcode != null) Metadata.discogsSearch(null, barcode, p) else emptyList()
                found += (byCode.ifEmpty { if (q.isBlank()) emptyList() else Metadata.discogsSearch(q, null, p) }).take(8)
            } catch (e: Exception) { problems += if (p.discogsToken.isBlank()) NO_DISCOGS_TOKEN else "Discogs: ${e.message}" }
        }
        val fromImage = AlbumInfo.fromImage(d.disc)
        if (fromImage.hasAnyText()) found += fromImage
        d.candidates = found
        d.lookupBusy = false
        d.lookupMessage = when {
            found.isEmpty() && problems.isNotEmpty() -> problems.joinToString("\n")
            found.isEmpty() -> "No matches. Try a text search, or type the details in yourself."
            else -> "${found.size} match${if (found.size == 1) "" else "es"}" + if (problems.isNotEmpty()) "\n" + problems.joinToString("\n") else ""
        }
        if (autoApplyExact) {
            val exact = found.filter { it.exactMatch && it.source == "MusicBrainz" }
            if (exact.size == 1) choose(d, exact[0])
        }
    }

    /** Free-text search (MusicBrainz + VGMdb + Discogs). */
    suspend fun search(d: Drive, artist: String, album: String) {
        val p = app.prefs.metadataSettings()
        d.lookupBusy = true
        d.lookupMessage = "Searching…"
        val audioCount = d.disc.audioTracks().size
        val allCount = d.disc.tracks.size
        val found = ArrayList<AlbumInfo>()
        val problems = ArrayList<String>()
        withContext(Dispatchers.IO) {
            if (p.musicBrainz) try { found += Metadata.musicBrainzSearch(artist, album, allCount, audioCount) } catch (e: Exception) { problems += "MusicBrainz: ${e.message}" }
            if (p.vgmdb) try { found += Metadata.vgmdbSearch(album.ifBlank { artist }).take(12) } catch (e: Exception) { problems += NO_VGMDB_SEARCH }
            if (p.discogs) try { found += Metadata.discogsSearch("$artist $album".trim(), null, p) }
            catch (e: Exception) { problems += if (p.discogsToken.isBlank()) NO_DISCOGS_TOKEN else "Discogs: ${e.message}" }
        }
        d.candidates = found
        d.lookupBusy = false
        d.lookupMessage = if (found.isEmpty()) (problems.joinToString("\n").ifBlank { "Nothing found." }) else "${found.size} results" +
                if (problems.isNotEmpty()) "\n" + problems.joinToString("\n") else ""
    }

    /** Applies a candidate: fetches full details and the cover where needed. */
    suspend fun choose(d: Drive, a: AlbumInfo) {
        d.lookupBusy = true
        d.lookupMessage = "Loading ${a.title ?: "release"}…"
        val p = app.prefs.metadataSettings()
        val audioCount = d.disc.audioTracks().size
        val allCount = d.disc.tracks.size
        try {
            val full = withContext(Dispatchers.IO) {
                when {
                    a.source == "MusicBrainz" && a.tracks.isEmpty() -> Metadata.musicBrainzRelease(a.id, d.ids.musicBrainz, allCount, audioCount)
                    a.source == "VGMdb" && a.tracks.isEmpty() -> Metadata.vgmdbAlbum(a.id, allCount, audioCount)
                    a.source == "Discogs" && a.tracks.isEmpty() -> Metadata.discogsRelease(a.id, allCount, audioCount, p)
                    else -> a
                }
            }
            d.apply(full)
            if (full.tracks.size != allCount && full.tracks.isNotEmpty())
                d.lookupMessage = "Note: this release lists ${full.tracks.size} tracks, the disc has $allCount. Titles are matched by track number."
            else d.lookupMessage = "Using ${full.source}: ${full.artist ?: ""} – ${full.title ?: ""}"
            val coverUrl = full.coverUrl
            if (coverUrl != null) {
                val bytes = withContext(Dispatchers.IO) {
                    try { Metadata.download(coverUrl) } catch (e: Exception) {
                        // fall back to the smaller Cover Art Archive size
                        try { Metadata.download(coverUrl.replace("front-1200", "front-500")) } catch (_: Exception) { null }
                    }
                }
                if (bytes != null) d.updateCover(bytes)
            }
        } catch (e: Exception) {
            d.lookupMessage = "Couldn't load that release: ${e.message}"
        } finally {
            d.lookupBusy = false
        }
    }

    /** Computes AccurateRip checksums from the image and compares them with the database. */
    suspend fun accurateRip(d: Drive) {
        d.arBusy = true
        d.arProgress = 0f
        try {
            val rep = withContext(Dispatchers.IO) {
                val r = AccurateRip.compute(d.disc, object : Ripper.Listener {
                    override fun progress(done: Long, total: Long) {
                        d.arProgress = if (total > 0) done.toFloat() / total else 0f
                    }
                    override fun cancelled() = false
                })
                AccurateRip.lookup(r, Http.userAgent)
                r
            }
            d.arReport = rep
            for (c in rep.tracks) {
                val row = d.rows.firstOrNull { it.track.number == c.track } ?: continue
                row.status = when {
                    c.matched() -> "AccurateRip ✓ (${c.bestConfidence()})"
                    rep.discFound -> "AccurateRip ✗"
                    else -> ""
                }
            }
        } catch (e: Exception) {
            d.arReport = AccurateRip.Report().also { it.message = "AccurateRip check failed: ${e.message}" }
        } finally {
            d.arBusy = false
        }
    }

    /** Looks through the disc for game music (CD audio + streamed audio files). */
    suspend fun scanGame(d: Drive) {
        d.gameBusy = true
        d.gameProgress = 0f
        d.gameMessage = "Scanning…"
        withContext(Dispatchers.IO) { java.io.File(app.cacheDir, "preview").deleteRecursively() } // old preview copies
        try {
            val r = withContext(Dispatchers.IO) {
                GameScanner.scan(d.disc, object : GameScanner.Progress {
                    override fun update(what: String, fraction: Float) { d.gameMessage = what; d.gameProgress = fraction }
                    override fun cancelled() = false
                })
            }
            d.gameScan = r
            d.gameSelected.clear()
            d.gameOpen.clear()
            app.player.gameSongs.clear()
            d.gameSelected.addAll(r.items.map { it.selected })
            d.gameMessage = if (r.items.isEmpty()) "No game music found on this disc." else "${r.items.size} audio item(s) found in ${r.filesScanned} files"
        } catch (e: Exception) {
            d.gameMessage = "Scan failed: ${e.message}"
        } finally {
            d.gameBusy = false
        }
    }

    companion object {
        const val NO_VGMDB_SEARCH = "VGMdb name search: the vgmdb.info service isn't answering right now"
        const val NO_DISCOGS_TOKEN = "Discogs: skipped, it needs your free token (Settings → Album info sources)"

        fun missingName(e: Throwable): String? = (e as? FileResolver.MissingFileException)?.wantedName
    }
}
