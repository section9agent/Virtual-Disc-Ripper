package com.section9agent.vdr.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Eject
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.section9agent.vdr.Drive
import com.section9agent.vdr.RipService
import com.section9agent.vdr.RipState
import com.section9agent.vdr.Saf
import com.section9agent.vdr.TrackRow
import com.section9agent.vdr.VdrApp
import com.section9agent.vdr.engine.AlbumInfo
import com.section9agent.vdr.engine.Msf
import com.section9agent.vdr.engine.Ripper
import kotlinx.coroutines.launch

@Composable
fun DrivesScreen(app: VdrApp, onOpenFiles: () -> Unit, onGoLibrary: () -> Unit) {
    val dm = app.drives
    if (dm.drives.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.Album, null, tint = Neon.Purple, modifier = Modifier.size(96.dp))
            Spacer(Modifier.height(16.dp))
            Text("No discs mounted", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Every image you mount gets its own virtual drive and rip screen.", color = Neon.Muted, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onGoLibrary) { Text("Library") }
                OutlinedButton(onClick = onOpenFiles) { Icon(Icons.Filled.FileOpen, null); Spacer(Modifier.width(6.dp)); Text("Open files") }
            }
        }
        return
    }
    val sel = dm.selected.coerceIn(0, dm.drives.size - 1)
    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = sel, containerColor = Neon.Surface, contentColor = Neon.Cyan, edgePadding = 8.dp) {
            dm.drives.forEachIndexed { i, d ->
                Tab(selected = i == sel, onClick = { dm.selected = i }, text = {
                    val busy = d.ripState is RipState.Running || d.ripState is RipState.Queued
                    Text("${d.letter}:  ${d.title}" + if (busy) "  ●" else "", maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(180.dp))
                })
            }
        }
        DriveScreen(app, dm.drives[sel])
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DriveScreen(app: VdrApp, d: Drive) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var editAlbum by remember(d.id) { mutableStateOf(false) }
    var editCover by remember(d.id) { mutableStateOf(false) }
    var editTrack by remember(d.id) { mutableStateOf<TrackRow?>(null) }
    var searchOpen by remember(d.id) { mutableStateOf(false) }
    var menu by remember(d.id) { mutableStateOf(false) }
    var showIds by remember(d.id) { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // ------------------------------------------------ album header
        item(key = "head") {
            GlossCard() {
                Column(Modifier.padding(12.dp)) {
                    Row {
                        CoverArt(d, Modifier.size(112.dp)) { editCover = true }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.albumTitle.ifBlank { "Unknown album" }, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(d.albumArtist.ifBlank { "Unknown artist" }, color = Neon.PinkText, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val line = listOf(d.date.take(4), d.genre, d.label).filter { it.isNotBlank() }.joinToString(" · ")
                            if (line.isNotBlank()) Text(line, color = Neon.Muted, fontSize = 13.sp)
                            Spacer(Modifier.height(4.dp))
                            Text("${d.letter}:  ${d.imageName}", color = Neon.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${d.disc.format} · ${d.disc.audioTracks().size} audio tracks · ${Msf.clock(d.disc.leadOut)}",
                                color = Neon.Muted, fontSize = 12.sp)
                            if (d.source.isNotBlank()) Text("Info: ${d.source}", color = Neon.Cyan, fontSize = 12.sp)
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Edit album info") }, onClick = { menu = false; editAlbum = true })
                                DropdownMenuItem(text = { Text("Search by name…") }, onClick = { menu = false; searchOpen = true })
                                DropdownMenuItem(text = { Text(if (d.swapped) "Undo byte-order swap" else "Audio is noise? Swap byte order") },
                                    onClick = { menu = false; scope.launch { app.drives.setSwap(d, !d.swapped) } })
                                DropdownMenuItem(text = { Text(if (showIds) "Hide disc IDs" else "Show disc IDs") }, onClick = { menu = false; showIds = !showIds })
                                DropdownMenuItem(text = { Text("Change album art") }, onClick = { menu = false; editCover = true })
                                DropdownMenuItem(text = { Text("Eject") }, onClick = { menu = false; app.drives.eject(d) })
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        GlossButton(onClick = { scope.launch { app.drives.lookup(d) } }, enabled = !d.lookupBusy,
                            color = Neon.Blue) {
                            Icon(Icons.Filled.Search, null); Spacer(Modifier.width(6.dp)); Text("Look up")
                        }
                        OutlinedButton(onClick = { editAlbum = true }) { Icon(Icons.Filled.Edit, null); Spacer(Modifier.width(6.dp)); Text("Edit") }
                        OutlinedButton(onClick = { scope.launch { app.drives.accurateRip(d) } }, enabled = !d.arBusy && d.disc.hasAudio()) {
                            Icon(Icons.Filled.Verified, null); Spacer(Modifier.width(6.dp)); Text("AccurateRip")
                        }
                        OutlinedButton(onClick = { app.drives.eject(d) }) { Icon(Icons.Filled.Eject, null); Spacer(Modifier.width(6.dp)); Text("Eject") }
                    }
                    if (d.lookupBusy || d.arBusy) {
                        Spacer(Modifier.height(8.dp))
                        if (d.arBusy) LinearProgressIndicator(progress = { d.arProgress }, Modifier.fillMaxWidth(), color = Neon.Cyan)
                        else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon.Pink)
                    }
                    if (d.lookupMessage.isNotBlank()) Text(d.lookupMessage, color = Neon.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    d.arReport?.message?.let { Text("AccurateRip: $it", color = Neon.Cyan, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp)) }
                    for (w in d.disc.warnings) Text("⚠ $w", color = Neon.Warn, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    if (showIds) {
                        Spacer(Modifier.height(6.dp))
                        Text("MusicBrainz  ${d.ids.musicBrainz}\nCDDB         ${d.ids.cddbHex()}\nTOC          ${d.ids.musicBrainzToc}", style = Mono, color = Neon.Muted)
                    }
                }
            }
        }

        // ------------------------------------------------ lookup candidates
        if (d.candidates.isNotEmpty()) {
            item(key = "candhead") { Text("Matches — tap one to use it", color = Neon.Muted, fontSize = 13.sp) }
            items(d.candidates, key = { "c" + it.source + it.id + it.title }) { a ->
                CandidateCard(a) { scope.launch { app.drives.choose(d, a); d.candidates = emptyList() } }
            }
            item(key = "canddismiss") {
                TextButton(onClick = { d.candidates = emptyList() }) { Text("Hide matches") }
            }
        }

        // ------------------------------------------------ tracks
        item(key = "trackhead") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Tracks", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = { d.rows.forEach { it.selected = it.track.audio } }) { Text("All") }
                TextButton(onClick = { d.rows.forEach { it.selected = false } }) { Text("None") }
            }
        }
        items(d.rows, key = { "t" + it.track.number }) { r -> TrackItem(app, d, r) { editTrack = r } }

        // ------------------------------------------------ rip panel
        item(key = "rip") { RipPanel(app, d) }
    }

    if (editAlbum) EditAlbumDialog(d, onCover = { editCover = true }) { editAlbum = false }
    if (editCover) CoverDialog(d) { editCover = false }
    editTrack?.let { r -> EditTrackDialog(r) { editTrack = null } }
    if (searchOpen) SearchDialog(d, onDismiss = { searchOpen = false }) { artist, album ->
        searchOpen = false
        scope.launch { app.drives.search(d, artist, album) }
    }
}

@Composable
private fun CoverArt(d: Drive, modifier: Modifier, onClick: () -> Unit) {
    val bmp = d.coverBitmap
    Box(
        modifier.clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Neon.Purple, Neon.Bg)))
            .border(1.dp, Neon.Blue.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .clickable(onClickLabel = "Change album art", onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) Image(bmp, "Album art", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else Icon(Icons.Filled.Album, "Add album art", tint = Neon.Cyan.copy(alpha = 0.7f), modifier = Modifier.size(64.dp))
        Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape).padding(5.dp)) {
            Icon(Icons.Filled.Edit, null, tint = Color.White, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun CandidateCard(a: AlbumInfo, onClick: () -> Unit) {
    GlossCard(Modifier.fillMaxWidth().clickable(onClick = onClick), raised = true) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val color = when (a.source) { "MusicBrainz" -> Neon.PinkText; "Discogs" -> Neon.Cyan; "GnuDB" -> Neon.Blue; "VGMdb" -> Neon.Good; else -> Neon.Muted }
            Box(Modifier.background(color.copy(alpha = 0.18f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)) {
                Text(a.source, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("${a.artist ?: "?"} – ${a.title ?: "?"}", fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text((if (a.exactMatch) "Exact disc match · " else "") + a.summary(), color = Neon.Muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun TrackItem(app: VdrApp, d: Drive, r: TrackRow, onEdit: () -> Unit) {
    val t = r.track
    val playing = app.player.isPlaying(d, t.number)
    GlossCard(raised = playing) {
        Row(Modifier.padding(start = 2.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = r.selected && t.audio, onCheckedChange = { r.selected = it }, enabled = t.audio,
                colors = CheckboxDefaults.colors(checkedColor = Neon.Pink))
            Text("%02d".format(t.number), style = Mono, color = Neon.Cyan, modifier = Modifier.width(24.dp))
            Column(Modifier.weight(1f).clickable(enabled = t.audio) { app.player.toggle(d, r) }.padding(horizontal = 6.dp, vertical = 6.dp)) {
                if (t.audio) {
                    Text(r.title.ifBlank { "Track %02d".format(t.number) }, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    val sub = buildList {
                        if (r.artist.isNotBlank() && r.artist != d.albumArtist) add(r.artist)
                        if (t.pregap() > 0) add("gap ${Msf.clock(t.pregap())}")
                        if (t.preEmphasis) add("pre-emphasis")
                        if (r.status.isNotBlank()) add(r.status)
                    }.joinToString(" · ")
                    if (sub.isNotBlank()) Text(sub, color = Neon.Muted, fontSize = 12.sp, maxLines = 2)
                    if (playing) LinearProgressIndicator(progress = { app.player.position }, Modifier.fillMaxWidth().padding(top = 4.dp), color = Neon.Pink)
                } else {
                    Text("Data track (${t.mode})", color = Neon.Muted)
                }
            }
            Text(Msf.clock(Ripper.range(d.disc, t, Ripper.GapMode.APPEND).sectors()), style = Mono, color = Neon.Muted)
            if (t.audio) {
                IconButton(onClick = onEdit, modifier = Modifier.width(40.dp)) {
                    Icon(Icons.Filled.Edit, "Edit track", tint = Neon.Muted, modifier = Modifier.size(18.dp))
                }
                IconButton(onClick = { app.player.toggle(d, r) }, modifier = Modifier.width(44.dp)) {
                    Icon(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, if (playing) "Stop" else "Play", tint = Neon.Cyan)
                }
            } else Spacer(Modifier.width(48.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RipPanel(app: VdrApp, d: Drive) {
    val ctx = LocalContext.current
    val p = app.prefs
    val outFolder = rememberOutputPicker(app)
    GlossCard(modifier = Modifier.padding(top = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("Rip", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.height(6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val chip = FilterChipDefaults.filterChipColors(selectedContainerColor = Neon.Pink.copy(alpha = 0.25f), selectedLabelColor = Neon.Text)
                FilterChip(selected = p.formatFlac, onClick = { p.formatFlac = !p.formatFlac; p.save() }, label = { Text("FLAC") }, colors = chip)
                FilterChip(selected = p.formatMp3, onClick = { p.formatMp3 = !p.formatMp3; p.save() },
                    label = { Text(if (p.mp3Vbr) "MP3 V${p.mp3VbrQuality}" else "MP3 ${p.mp3Bitrate}") }, colors = chip)
                FilterChip(selected = p.formatWav, onClick = { p.formatWav = !p.formatWav; p.save() }, label = { Text("WAV") }, colors = chip)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("One file + cue (whole disc)", modifier = Modifier.weight(1f), fontSize = 14.sp)
                Switch(checked = p.singleFile, onCheckedChange = { p.singleFile = it; p.save() })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Create a zip", modifier = Modifier.weight(1f), fontSize = 14.sp)
                Switch(checked = p.zipRip, onCheckedChange = { p.zipRip = it; p.save() })
            }
            val gapText = when (p.gapMode) {
                Ripper.GapMode.APPEND -> "Gaps appended to previous track"
                Ripper.GapMode.PREPEND -> "Gaps at start of each track"
                Ripper.GapMode.LEAVE_OUT -> "Gaps left out"
            }
            Text("$gapText · hidden track ${if (p.ripHtoa) "on" else "off"} · cue ${if (p.writeCue) "on" else "off"} · log ${if (p.writeLog) "on" else "off"}",
                color = Neon.Muted, fontSize = 12.sp)
            val out = p.outputTree
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Text("Save to: " + (out?.let { com.section9agent.vdr.Storage.label(ctx, it) } ?: "not chosen yet"), color = if (out == null) Neon.Bad else Neon.Cyan,
                    fontSize = 13.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = outFolder) { Text(if (out == null) "Choose" else "Change") }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp), color = Neon.SurfaceHi)
            when (val s = d.ripState) {
                is RipState.Running -> {
                    Text(s.label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth().padding(vertical = 6.dp), color = Neon.Pink)
                    Row {
                        Text("${(s.progress * 100).toInt()} %", style = Mono, modifier = Modifier.weight(1f))
                        TextButton(onClick = { RipService.cancel(d) }) { Text("Cancel") }
                    }
                }
                is RipState.Queued -> Text("Waiting for the other drive to finish…", color = Neon.Muted)
                else -> {
                    if (s is RipState.Done) Text(s.message, color = if (s.ok) Neon.Good else Neon.Bad, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                    val n = d.selectedRows().size
                    GlossButton(
                        onClick = { if (out == null) outFolder() else RipService.start(ctx, d) },
                        enabled = n > 0 && p.formats().isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        color = Neon.Pink
                    ) {
                        Text((if (p.singleFile) "Rip disc to one file" else "Rip $n track${if (n == 1) "" else "s"}") + if (p.zipRip) " to zip" else "", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

/** Returns a function that opens the output folder picker and saves the choice. */
@Composable
fun rememberOutputPicker(app: VdrApp): () -> Unit {
    val ctx = LocalContext.current
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            app.prefs.outputTree = uri.toString()
            app.prefs.save()
        }
    }
    return { launcher.launch(null) }
}

@Composable
private fun EditAlbumDialog(d: Drive, onCover: () -> Unit, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(d.albumTitle) }
    var artist by remember { mutableStateOf(d.albumArtist) }
    var date by remember { mutableStateOf(d.date) }
    var genre by remember { mutableStateOf(d.genre) }
    var label by remember { mutableStateOf(d.label) }
    var catno by remember { mutableStateOf(d.catalogNumber) }
    var disc by remember { mutableStateOf(d.discNumber.toString()) }
    var discs by remember { mutableStateOf(d.discTotal.toString()) }
    var applyArtist by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Album info") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverArt(d, Modifier.size(84.dp), onCover)
                    TextButton(onClick = onCover) { Text("Change album art") }
                }
                OutlinedTextField(title, { title = it }, label = { Text("Album") }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, label = { Text("Album artist") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(applyArtist, { applyArtist = it })
                    Text("Also set every track's artist", fontSize = 13.sp)
                }
                OutlinedTextField(date, { date = it }, label = { Text("Year / date") }, singleLine = true)
                OutlinedTextField(genre, { genre = it }, label = { Text("Genre") }, singleLine = true)
                OutlinedTextField(label, { label = it }, label = { Text("Label") }, singleLine = true)
                OutlinedTextField(catno, { catno = it }, label = { Text("Catalog #") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(disc, { disc = it.filter(Char::isDigit) }, label = { Text("Disc") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(discs, { discs = it.filter(Char::isDigit) }, label = { Text("of") }, singleLine = true, modifier = Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                d.albumTitle = title.trim(); d.albumArtist = artist.trim(); d.date = date.trim(); d.genre = genre.trim()
                d.label = label.trim(); d.catalogNumber = catno.trim()
                d.discNumber = disc.toIntOrNull()?.coerceAtLeast(1) ?: 1
                d.discTotal = discs.toIntOrNull()?.coerceAtLeast(d.discNumber) ?: d.discNumber
                if (applyArtist) d.rows.forEach { it.artist = artist.trim() }
                if (d.source.isBlank()) d.source = "Typed in"
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun EditTrackDialog(r: TrackRow, onDismiss: () -> Unit) {
    var title by remember { mutableStateOf(r.title) }
    var artist by remember { mutableStateOf(r.artist) }
    var composer by remember { mutableStateOf(r.composer) }
    var isrc by remember { mutableStateOf(r.isrc) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Track ${r.track.number}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true)
                OutlinedTextField(composer, { composer = it }, label = { Text("Composer") }, singleLine = true)
                OutlinedTextField(isrc, { isrc = it.uppercase() }, label = { Text("ISRC") }, singleLine = true)
                Text("Start ${Msf.format(r.track.index1)} · length ${Msf.format(r.track.length())}" +
                        if (r.track.pregap() > 0) " · pregap ${Msf.format(r.track.pregap())}" else "", style = Mono, color = Neon.Muted)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                r.title = title.trim(); r.artist = artist.trim(); r.composer = composer.trim(); r.isrc = isrc.trim()
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SearchDialog(d: Drive, onDismiss: () -> Unit, onSearch: (String, String) -> Unit) {
    var artist by remember { mutableStateOf(d.albumArtist) }
    var album by remember { mutableStateOf(d.albumTitle.ifBlank { com.section9agent.vdr.engine.Metadata.titleFromFile(d.imageName) }) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search MusicBrainz, VGMdb & Discogs") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(artist, { artist = it }, label = { Text("Artist") }, singleLine = true)
                OutlinedTextField(album, { album = it }, label = { Text("Album") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(onClick = { onSearch(artist.trim(), album.trim()) }, enabled = artist.isNotBlank() || album.isNotBlank()) { Text("Search") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
