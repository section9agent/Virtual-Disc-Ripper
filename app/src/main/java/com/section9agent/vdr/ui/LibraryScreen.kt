package com.section9agent.vdr.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.section9agent.vdr.Saf
import com.section9agent.vdr.Storage
import com.section9agent.vdr.VdrApp
import com.section9agent.vdr.engine.FileResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private val scanCache = mutableStateMapOf<String, List<Saf.FoundImage>>()

@Composable
fun LibraryScreen(app: VdrApp, onMount: (String, FileResolver) -> Unit, onOpenFiles: () -> Unit, busy: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var scanning by remember { mutableStateOf(setOf<String>()) }

    fun rescan(folder: String) {
        scope.launch {
            scanning = scanning + folder
            val found = withContext(Dispatchers.IO) { runCatching { Storage.scan(ctx, folder) }.getOrDefault(emptyList()) }
            scanCache[folder] = found
            scanning = scanning - folder
        }
    }

    val addFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            val s = uri.toString()
            if (s !in app.prefs.libraryFolders) {
                app.prefs.libraryFolders = (app.prefs.libraryFolders + s).sorted()
                app.prefs.save()
            }
            rescan(s)
        }
    }

    val (allFiles, requestAllFiles) = rememberAllFilesAccess()
    fun addPath(dir: java.io.File) {
        val s = dir.absolutePath
        if (s !in app.prefs.libraryFolders) {
            app.prefs.libraryFolders = (app.prefs.libraryFolders + s).sorted()
            app.prefs.save()
        }
        rescan(s)
    }
    // Rescan plain folders when access is turned on (they read as empty without it)
    LaunchedEffect(allFiles) {
        if (allFiles) for (f in app.prefs.libraryFolders) if (Storage.isPath(f) && scanCache[f].isNullOrEmpty()) rescan(f)
    }

    LaunchedEffect(app.prefs.libraryFolders) {
        for (f in app.prefs.libraryFolders) if (!scanCache.containsKey(f)) rescan(f)
    }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("VIRTUAL DISC RIPPER", style = androidx.compose.ui.text.TextStyle(brush = Neon.Sunset, fontSize = 24.sp,
                fontWeight = FontWeight.Black, letterSpacing = 2.sp))
            Text("Mount CD images and rip them like real discs", color = Neon.Muted, fontSize = 13.sp)
            Spacer(Modifier.size(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { addFolder.launch(null) }, colors = ButtonDefaults.buttonColors(containerColor = Neon.Blue)) {
                    Icon(Icons.Filled.CreateNewFolder, null); Spacer(Modifier.width(6.dp)); Text("Add folder")
                }
                OutlinedButton(onClick = onOpenFiles) {
                    Icon(Icons.Filled.FileOpen, null); Spacer(Modifier.width(6.dp)); Text("Open files")
                }
            }
            if (busy) { Spacer(Modifier.size(8.dp)); LinearProgressIndicator(Modifier.fillMaxWidth(), color = Neon.Pink) }
            Spacer(Modifier.size(10.dp))
            Card(colors = CardDefaults.cardColors(containerColor = Neon.SurfaceHi)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Downloads folder", fontWeight = FontWeight.Bold)
                    if (!allFiles) {
                        Text("Android's folder picker won't open Downloads. Turn on \"All files access\" for this app " +
                                "(the switch opens in Android settings, then come back here).", color = Neon.Muted, fontSize = 13.sp)
                        Spacer(Modifier.size(6.dp))
                        Button(onClick = requestAllFiles, colors = ButtonDefaults.buttonColors(containerColor = Neon.Pink)) { Text("Allow all files access") }
                    } else {
                        val dl = Storage.downloads.absolutePath
                        if (dl in app.prefs.libraryFolders) Text("Downloads is in your library ✓", color = Neon.Good, fontSize = 13.sp)
                        else {
                            Text("All files access is on.", color = Neon.Good, fontSize = 13.sp)
                            Spacer(Modifier.size(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { addPath(Storage.downloads) }, colors = ButtonDefaults.buttonColors(containerColor = Neon.Blue)) { Text("Add Downloads") }
                                OutlinedButton(onClick = { addPath(Storage.root) }) { Text("Whole phone storage") }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.size(4.dp))
            Text("Supports CUE (BIN/WAV/FLAC), CCD/IMG, MDS/MDF, NRG, CDI, TOC, GDI, CHD, ISO and BIN/IMG.",
                color = Neon.Muted, fontSize = 12.sp)
        }
        if (app.prefs.libraryFolders.isEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Neon.Surface)) {
                    Text("Add a folder that holds your disc images and they'll show up here, ready to mount. " +
                            "Or use Open files to pick a cue sheet together with its .bin files.",
                        Modifier.padding(16.dp), color = Neon.Text)
                }
            }
        }
        for (folder in app.prefs.libraryFolders) {
            val isPath = Storage.isPath(folder)
            val uri = Uri.parse(folder)
            val images = scanCache[folder]
            item(key = "h$folder") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Icon(Icons.Filled.Folder, null, tint = Neon.Cyan)
                    Spacer(Modifier.width(8.dp))
                    Text(Storage.label(ctx, folder), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (folder in scanning) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    IconButton(onClick = { rescan(folder) }) { Icon(Icons.Filled.Refresh, "Rescan") }
                    IconButton(onClick = {
                        app.prefs.libraryFolders = app.prefs.libraryFolders - folder
                        app.prefs.save()
                        scanCache.remove(folder)
                        if (!isPath) runCatching { ctx.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                    }) { Icon(Icons.Filled.Close, "Remove folder") }
                }
                if (images != null && images.isEmpty())
                    Text(if (isPath && !allFiles) "Turn on all files access to read this folder." else "No disc images found here.",
                        color = Neon.Muted, fontSize = 13.sp)
            }
            if (images != null) items(images, key = { folder + it.folderDocId + it.name }) { img ->
                ImageCard(img) { onMount(img.name, Storage.resolver(ctx, img)) }
            }
        }
    }
}

@Composable
private fun ImageCard(img: Saf.FoundImage, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Neon.Surface)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Album, null, tint = Neon.Pink, modifier = Modifier.size(32.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(img.name.substringBeforeLast('.'), maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                if (img.folderPath.isNotEmpty())
                    Text(img.folderPath, color = Neon.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.background(Neon.SurfaceHi, RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(FileResolver.ext(img.name).uppercase(Locale.ROOT), color = Neon.Cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
