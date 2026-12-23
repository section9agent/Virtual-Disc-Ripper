package com.section9agent.vdr.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.section9agent.vdr.BuildConfig
import com.section9agent.vdr.Saf
import com.section9agent.vdr.VdrApp
import com.section9agent.vdr.engine.FileNaming
import com.section9agent.vdr.engine.Ripper

private const val PAYPAL = "https://www.paypal.com/donate/?business=section9agent%40hotmail.com"

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    GlossCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title.uppercase(), color = Neon.Cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp, letterSpacing = 1.5.sp)
            content()
        }
    }
}

@Composable
private fun Toggle(label: String, value: Boolean, sub: String? = null, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, fontSize = 15.sp)
            if (sub != null) Text(sub, color = Neon.Muted, fontSize = 12.sp)
        }
        Switch(checked = value, onCheckedChange = onChange)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(app: VdrApp, onCheckUpdate: () -> Unit) {
    val p = app.prefs
    val ctx = LocalContext.current
    val pickOut = rememberOutputPicker(app)
    val (allFiles, requestAllFiles) = rememberAllFilesAccess()
    fun open(url: String) = ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Settings", fontSize = 24.sp, fontWeight = FontWeight.Black)

        Section("Appearance") {
            Text("Light mode is Aero gloss, dark mode is Gloss console. \"System\" follows your phone's light/dark setting.",
                color = Neon.Muted, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = p.themeMode == "system", onClick = { p.themeMode = "system"; p.save() }, label = { Text("System") })
                FilterChip(selected = p.themeMode == "light", onClick = { p.themeMode = "light"; p.save() }, label = { Text("Light · Aero gloss") })
                FilterChip(selected = p.themeMode == "dark", onClick = { p.themeMode = "dark"; p.save() }, label = { Text("Dark · Gloss console") })
            }
        }

        Section("File access") {
            Text(if (allFiles) "All files access is on: the app can read Downloads and any other folder directly."
                 else "Android's folder picker can't open the Downloads folder. Turn on \"All files access\" so the app can read Downloads (and save there).",
                color = if (allFiles) Neon.Good else Neon.Text, fontSize = 14.sp)
            if (!allFiles) OutlinedButton(onClick = requestAllFiles) { Text("Allow all files access") }
        }

        Section("Output") {
            val out = p.outputTree
            Text("Rips are saved to: " + (out?.let { com.section9agent.vdr.Storage.label(ctx, it) } ?: "not chosen"), color = if (out == null) Neon.Bad else Neon.Text)
            OutlinedButton(onClick = pickOut) { Text(if (out == null) "Choose output folder" else "Change output folder") }
            if (allFiles) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = { p.outputTree = java.io.File(com.section9agent.vdr.Storage.music, "Virtual Disc Ripper").absolutePath; p.save() }) { Text("Music/Virtual Disc Ripper") }
                OutlinedButton(onClick = { p.outputTree = java.io.File(com.section9agent.vdr.Storage.downloads, "Virtual Disc Ripper").absolutePath; p.save() }) { Text("Download/Virtual Disc Ripper") }
            }
            Spacer(Modifier.height(4.dp))
            OutlinedTextField(p.template, { p.template = it; p.save() }, label = { Text("File names (per track)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(p.imageTemplate, { p.imageTemplate = it; p.save() }, label = { Text("File name (one-file rips)") }, modifier = Modifier.fillMaxWidth())
            Text("Fields: %image% (the disc image's name) %albumartist% %artist% %album% %title% %tracknumber% %discnumber% %year% %genre% %label% %catalog%. Use / for folders.",
                color = Neon.Muted, fontSize = 12.sp)
            OutlinedButton(onClick = { p.template = FileNaming.DEFAULT_TEMPLATE; p.imageTemplate = FileNaming.DEFAULT_IMAGE_TEMPLATE; p.save() }) { Text("Reset names") }
        }

        Section("Formats") {
            Toggle("FLAC", p.formatFlac, "Lossless, tagged, cover embedded") { p.formatFlac = it; p.save() }
            Text("FLAC compression level: ${p.flacLevel}" + if (p.flacLevel == 8) " (smallest)" else "", fontSize = 14.sp)
            Slider(value = p.flacLevel.toFloat(), onValueChange = { p.flacLevel = it.toInt() }, onValueChangeFinished = { p.save() }, valueRange = 0f..8f, steps = 7)
            Toggle("MP3", p.formatMp3, "LAME encoder") { p.formatMp3 = it; p.save() }
            Toggle("MP3 variable bit rate (V${p.mp3VbrQuality})", p.mp3Vbr, if (p.mp3Vbr) "VBR — V0 is best" else "Off: constant ${p.mp3Bitrate} kbps") { p.mp3Vbr = it; p.save() }
            if (p.mp3Vbr) {
                Slider(value = p.mp3VbrQuality.toFloat(), onValueChange = { p.mp3VbrQuality = it.toInt() }, onValueChangeFinished = { p.save() }, valueRange = 0f..9f, steps = 8)
            } else {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (b in listOf(128, 192, 256, 320)) FilterChip(selected = p.mp3Bitrate == b, onClick = { p.mp3Bitrate = b; p.save() }, label = { Text("$b") })
                }
            }
            Toggle("WAV", p.formatWav, "Uncompressed, with LIST/ID3 tags") { p.formatWav = it; p.save() }
            Text("Picking more than one format puts each in its own folder (FLAC/, MP3/, WAV/).", color = Neon.Muted, fontSize = 12.sp)
        }

        Section("Ripping") {
            Text("Track gaps (pregaps)", fontSize = 15.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = p.gapMode == Ripper.GapMode.APPEND, onClick = { p.gapMode = Ripper.GapMode.APPEND; p.save() }, label = { Text("Append to previous") })
                FilterChip(selected = p.gapMode == Ripper.GapMode.PREPEND, onClick = { p.gapMode = Ripper.GapMode.PREPEND; p.save() }, label = { Text("Start of track") })
                FilterChip(selected = p.gapMode == Ripper.GapMode.LEAVE_OUT, onClick = { p.gapMode = Ripper.GapMode.LEAVE_OUT; p.save() }, label = { Text("Leave out") })
            }
            Text("\"Append to previous\" is what EAC does by default and keeps albums gapless.", color = Neon.Muted, fontSize = 12.sp)
            Toggle("Rip hidden track one audio", p.ripHtoa, "Audio hidden before track 1 is saved as track 00") { p.ripHtoa = it; p.save() }
            Toggle("Create a zip", p.zipRip, "Each rip goes into one zip named after the disc image") { p.zipRip = it; p.save() }
            Toggle("Whole disc as one file + cue", p.singleFile) { p.singleFile = it; p.save() }
            Toggle("Write cue sheet", p.writeCue) { p.writeCue = it; p.save() }
            Toggle("Write rip log", p.writeLog, "EAC-style log with CRCs and AccurateRip results") { p.writeLog = it; p.save() }
            Toggle("Save cover.jpg", p.saveCover) { p.saveCover = it; p.save() }
            Toggle("Embed cover in files", p.embedCover) { p.embedCover = it; p.save() }
            Toggle("Look up album info when mounting", p.autoLookup) { p.autoLookup = it; p.save() }
            Toggle("Check AccurateRip when mounting", p.autoAccurateRip, "Reads the whole image once") { p.autoAccurateRip = it; p.save() }
        }

        Section("Album info sources") {
            Toggle("MusicBrainz + Cover Art Archive", p.useMusicBrainz, "Matches the exact disc layout") { p.useMusicBrainz = it; p.save() }
            Toggle("CDDB (GnuDB / freedb)", p.useGnudb) { p.useGnudb = it; p.save() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = p.cddbServer == "gnudb.gnudb.org", onClick = { p.cddbServer = "gnudb.gnudb.org"; p.save() }, label = { Text("gnudb.org") })
                FilterChip(selected = p.cddbServer == "freedb.dbpoweramp.com", onClick = { p.cddbServer = "freedb.dbpoweramp.com"; p.save() }, label = { Text("freedb.dbpoweramp.com") })
            }
            OutlinedTextField(p.gnudbEmail, { p.gnudbEmail = it.trim(); p.save() }, label = { Text("Your email (GnuDB requires it)") },
                singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
            Toggle("VGMdb", p.useVgmdb, "Game soundtracks: by disc (vgmdb.net) and by name (vgmdb.info)") { p.useVgmdb = it; p.save() }
            Toggle("Discogs", p.useDiscogs, "Searches by barcode or name. Needs the free token below") { p.useDiscogs = it; p.save() }
            OutlinedTextField(p.discogsToken, { p.discogsToken = it.trim(); p.save() }, label = { Text("Discogs personal access token") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = { open("https://www.discogs.com/settings/developers") }) { Text("Get a free Discogs token") }
        }

        Section("Updates") {
            Toggle("Check GitHub for updates at start", p.autoUpdate) { p.autoUpdate = it; p.save() }
            OutlinedButton(onClick = onCheckUpdate) { Text("Check now") }
        }

        Section("About") {
            Text("Virtual Disc Ripper ${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold, fontSize = 17.sp,
                style = androidx.compose.ui.text.TextStyle(brush = Neon.Headline))
            Text("Coded by Claude & Emmanuel Hoachlander", fontSize = 14.sp)
            Text("Mount CD images as virtual drives and rip them like real discs.", color = Neon.Muted, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            Text("Open-source code used", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(
                "• libFLAC 1.5.0 — Xiph.Org Foundation (BSD)\n" +
                "• LAME 3.99.5 MP3 encoder (LGPL)\n" +
                "• vgmstream — game audio preview (ISC licence, vgmstream contributors)\n" +
                "• libchdr 0.3.0 — Romain Tisserand & MAME contributors (BSD), with LZMA SDK, zstd and miniz\n" +
                "• Jetpack Compose & AndroidX — Google (Apache 2.0)\n" +
                "• Album data: MusicBrainz & Cover Art Archive (CC0), GnuDB / freedb, VGMdb (via vgmdb.info), Discogs API\n" +
                "• AccurateRip database by Illustrate (dBpoweramp)\n" +
                "• DiscJuggler layout based on the cdirip tool",
                color = Neon.Muted, fontSize = 12.sp
            )
            Spacer(Modifier.height(6.dp))
            Text("If this app is useful to you, a donation helps keep it going.", fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlossButton(onClick = { open(PAYPAL) }, color = Neon.Pink) { Text("Donate with PayPal") }
                OutlinedButton(onClick = { open("https://github.com/${BuildConfig.GITHUB_REPO}") }) { Text("GitHub") }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}
