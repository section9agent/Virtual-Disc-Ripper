package com.section9agent.vdr.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.section9agent.vdr.Drive
import com.section9agent.vdr.Player
import com.section9agent.vdr.RipService
import com.section9agent.vdr.RipState
import com.section9agent.vdr.Saf
import com.section9agent.vdr.VdrApp
import com.section9agent.vdr.engine.game.GameScanner
import kotlinx.coroutines.launch

/** Scans a mounted game disc for music and saves it as a plain zip. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameMusicScreen(app: VdrApp, onOpenFiles: () -> Unit, onGoLibrary: () -> Unit) {
    val dm = app.drives
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var pick by remember { mutableIntStateOf(0) }
    val pickOut = rememberOutputPicker(app)

    if (dm.drives.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.SportsEsports, null, tint = Neon.Pink, modifier = Modifier.size(96.dp))
            Spacer(Modifier.height(16.dp))
            Text("Game Music", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Mount a Sega CD, PlayStation, PlayStation 2 or Dreamcast image, then scan it here for music. " +
                    "Everything found is saved, untouched, in a zip Digi-Deck can play.", color = Neon.Muted, fontSize = 14.sp)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onGoLibrary) { Text("Library") }
                OutlinedButton(onClick = onOpenFiles) { Text("Open files") }
            }
        }
        return
    }
    val d: Drive = dm.drives[pick.coerceIn(0, dm.drives.size - 1)]
    val scan = d.gameScan

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "top") {
            Text("GAME MUSIC", style = androidx.compose.ui.text.TextStyle(brush = Neon.Headline, fontSize = 22.sp,
                fontWeight = FontWeight.Black, letterSpacing = 2.sp))
            Text("Sega CD · PlayStation · PlayStation 2 · Dreamcast (Saturn too)", color = Neon.Muted, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dm.drives.forEachIndexed { i, dr ->
                    FilterChip(selected = dr.id == d.id, onClick = { pick = i },
                        label = { Text("${dr.letter}: ${dr.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) })
                }
            }
        }
        item(key = "scan") {
            GlossCard() {
                Column(Modifier.padding(12.dp)) {
                    GlossButton(onClick = { app.player.stop(); scope.launch { dm.scanGame(d) } }, enabled = !d.gameBusy,
                        color = Neon.Blue, modifier = Modifier.fillMaxWidth()) {
                        Text(if (scan == null) "Scan disc for music" else "Scan again")
                    }
                    if (d.gameBusy) LinearProgressIndicator(progress = { d.gameProgress }, Modifier.fillMaxWidth().padding(top = 8.dp), color = Neon.Pink)
                    if (d.gameMessage.isNotBlank()) Text(d.gameMessage, color = Neon.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                    if (scan != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.background(Neon.Pink.copy(alpha = 0.2f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                                Text(scan.system.label, color = Neon.PinkText, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(scan.title.ifBlank { d.imageName }, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        val info = listOf(scan.serial, scan.region).filter { it.isNotBlank() }.joinToString(" · ")
                        if (info.isNotBlank()) Text(info, style = Mono, color = Neon.Muted)
                        for (n in scan.notes) Text("• $n", color = Neon.Warn, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        if (scan != null && scan.items.isNotEmpty()) {
            item(key = "filters") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Choose what goes in the zip", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { for (k in d.gameSelected.indices) d.gameSelected[k] = true }) { Text("All") }
                    TextButton(onClick = { for (k in d.gameSelected.indices) d.gameSelected[k] = false }) { Text("None") }
                }
                Text("Tap ▶ to preview anything before you decide. Nothing is saved until you press Save.", color = Neon.Muted, fontSize = 12.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (cat in GameScanner.Category.values()) {
                        val idx = scan.items.indices.filter { scan.items[it].category == cat }
                        if (idx.isEmpty()) continue
                        val allOn = idx.all { d.gameSelected.getOrElse(it) { false } }
                        val label = when (cat) {
                            GameScanner.Category.MUSIC -> "Music"
                            GameScanner.Category.VOICE_SFX -> "Voices / SFX"
                            GameScanner.Category.VIDEO -> "Video audio"
                            GameScanner.Category.UNKNOWN -> "Maybe audio"
                        }
                        FilterChip(selected = allOn, onClick = { idx.forEach { d.gameSelected[it] = !allOn } },
                            label = { Text("$label (${idx.size})") })
                    }
                }
            }
            itemsIndexed(scan.items, key = { i, it -> "g$i" + it.path }) { i, it ->
                val pl = app.player
                val playing = pl.isPlayingGame(d, i)
                val err = pl.gameErrors["${d.id}:$i"]
                GlossCard(raised = playing) {
                    Column(Modifier.padding(end = 4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = d.gameSelected.getOrElse(i) { false }, onCheckedChange = { v -> d.gameSelected[i] = v },
                                colors = CheckboxDefaults.colors(checkedColor = Neon.Pink))
                            Column(Modifier.weight(1f).clickable { pl.toggleGame(d, i, it, ctx.cacheDir) }.padding(vertical = 8.dp)) {
                                Text(it.path, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                Text(it.describe(), color = Neon.Muted, fontSize = 12.sp)
                            }
                            IconButton(onClick = { pl.toggleGame(d, i, it, ctx.cacheDir) }) {
                                Icon(if (playing) Icons.Filled.Stop else Icons.Filled.PlayArrow, if (playing) "Stop" else "Preview", tint = Neon.Cyan)
                            }
                        }
                        if (playing) {
                            Column(Modifier.padding(start = 14.dp, end = 10.dp, bottom = 8.dp)) {
                                Text(pl.gameLabel, color = Neon.Cyan, fontSize = 12.sp, maxLines = 2)
                                if (pl.gameLoading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp), color = Neon.Pink)
                                else LinearProgressIndicator(progress = { pl.position }, Modifier.fillMaxWidth().padding(top = 4.dp), color = Neon.Pink)
                            }
                        } else if (err != null) {
                            Text(err, color = Neon.Warn, fontSize = 12.sp, modifier = Modifier.padding(start = 14.dp, end = 10.dp, bottom = 8.dp))
                        }
                        SongList(app, d, i, it, playing)
                    }
                }
            }
            item(key = "save") {
                GlossCard(modifier = Modifier.padding(top = 6.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        val n = d.gameSelected.count { it }
                        val bytes = scan.items.indices.filter { d.gameSelected.getOrElse(it) { false } }.sumOf { scan.items[it].size }
                        Text("Zip: $n item(s), ${"%.1f".format(bytes / 1048576.0)} MB", fontWeight = FontWeight.Bold)
                        Text("A plain zip: files keep their names and folders from the disc, unconverted (XA keeps its full sectors); " +
                                "CD audio tracks go in a CD Audio folder as WAV.", color = Neon.Muted, fontSize = 12.sp)
                        val out = app.prefs.outputTree
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Saves to: " + (out?.let { com.section9agent.vdr.Storage.label(ctx, it) + " / Game Music" } ?: "not chosen yet"),
                                color = if (out == null) Neon.Bad else Neon.Cyan, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = pickOut) { Text(if (out == null) "Choose" else "Change") }
                        }
                        when (val s = d.packState) {
                            is RipState.Running -> {
                                Text(s.label, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                LinearProgressIndicator(progress = { s.progress }, Modifier.fillMaxWidth().padding(vertical = 6.dp), color = Neon.Pink)
                                TextButton(onClick = { RipService.cancel(d) }) { Text("Cancel") }
                            }
                            is RipState.Queued -> Text("Waiting for another job to finish…", color = Neon.Muted)
                            else -> {
                                if (s is RipState.Done) Text(s.message, color = if (s.ok) Neon.Good else Neon.Bad, fontSize = 13.sp)
                                GlossButton(onClick = { if (out == null) pickOut() else RipService.startPack(ctx, d) }, enabled = n > 0,
                                    modifier = Modifier.fillMaxWidth().height(52.dp).padding(top = 6.dp),
                                    color = Neon.Pink) {
                                    Text("Save music zip", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The songs inside one file (XA, AFS, sound banks): tap any of them to play or stop it. */
@Composable
private fun SongList(app: VdrApp, d: Drive, index: Int, item: GameScanner.Item, playing: Boolean) {
    val pl = app.player
    val ctx = LocalContext.current
    val songs = if (item.songs.size > 1) item.songs.map { Player.SongLabel("Song ${it.number}", it.seconds()) }
        else pl.gameSongs["${d.id}:$index"] ?: return
    val shown = d.gameOpen[index] ?: if (playing) SONG_ROWS else 0
    Column(Modifier.padding(start = 14.dp, end = 6.dp, bottom = 8.dp)) {
        TextButton(onClick = { d.gameOpen[index] = if (shown > 0) 0 else SONG_ROWS }) {
            Text(if (shown > 0) "▾ Hide songs" else "▸ Show ${songs.size} songs")
        }
        songs.take(shown).forEachIndexed { n, song ->
            val on = playing && pl.gameEntry == n
            Row(
                Modifier.fillMaxWidth()
                    .background(if (on) Neon.Pink.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(10.dp))
                    .clickable { if (on) pl.stop() else pl.playGame(d, index, item, n, ctx.cacheDir) }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(if (on) Icons.Filled.Stop else Icons.Filled.PlayArrow, null, tint = Neon.Cyan, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(song.name, fontSize = 14.sp, modifier = Modifier.weight(1f))
                if (song.seconds > 0) Text("%d:%02d".format((song.seconds / 60).toInt(), song.seconds.toInt() % 60), style = Mono, color = Neon.Muted)
            }
        }
        if (shown in 1 until songs.size) TextButton(onClick = { d.gameOpen[index] = shown + SONG_ROWS }) {
            Text("Show more (${songs.size - shown} left)")
        }
    }
}

private const val SONG_ROWS = 40
