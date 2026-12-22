package com.section9agent.vdr

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.section9agent.vdr.ui.Backdrop
import com.section9agent.vdr.ui.DrivesScreen
import com.section9agent.vdr.ui.GameMusicScreen
import com.section9agent.vdr.ui.LibraryScreen
import com.section9agent.vdr.ui.Neon
import com.section9agent.vdr.ui.SettingsScreen
import com.section9agent.vdr.ui.VdrTheme
import com.section9agent.vdr.ui.isDarkMode
import com.section9agent.vdr.ui.gloss
import com.section9agent.vdr.ui.LocalPalette
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewIntent = mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        val app = application as VdrApp
        setContent {
            val dark = isDarkMode(app.prefs.themeMode)
            LaunchedEffect(dark) {
                // status/navigation bar icons follow the app's own light/dark choice
                enableEdgeToEdge(
                    statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
                    navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                )
            }
            VdrTheme(dark) { Root(app) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) i.data?.let { viewIntent.value = it }
    }

    /** UI-wide mounting logic, including asking for files a cue sheet needs. */
    class Mounter(val app: VdrApp) {
        var busy by mutableStateOf(false)
        var error by mutableStateOf<String?>(null)
        var missing by mutableStateOf<String?>(null)
        var pending: Pair<String, PickedResolver>? = null
    }

    @Composable
    private fun Root(app: VdrApp) {
        var tab by remember { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        val mounter = remember { Mounter(app) }
        var update by remember { mutableStateOf<Updater.Release?>(null) }
        var updateProgress by remember { mutableStateOf(-1f) }

        val notifPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        LaunchedEffect(Unit) {
            if (Build.VERSION.SDK_INT >= 33) notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
            if (app.prefs.autoUpdate) update = Updater.check()
        }

        fun tryMount(name: String, res: PickedResolver) {
            scope.launch {
                mounter.busy = true
                try {
                    val d = app.drives.mount(name, res)
                    mounter.pending = null
                    if (tab != 2) tab = 1
                    if (app.prefs.autoLookup && d.disc.hasAudio()) launch { app.drives.lookup(d, autoApplyExact = true) }
                    if (app.prefs.autoAccurateRip && d.disc.hasAudio()) launch { app.drives.accurateRip(d) }
                } catch (e: Exception) {
                    val m = DriveManager.missingName(e)
                    if (m != null) {
                        mounter.pending = name to res
                        mounter.missing = m
                    } else mounter.error = "Couldn't mount $name:\n${e.message ?: e.javaClass.simpleName}"
                } finally {
                    mounter.busy = false
                }
            }
        }

        val locate = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            val p = mounter.pending ?: return@rememberLauncherForActivityResult
            mounter.missing = null
            if (uris.isEmpty()) { mounter.pending = null; return@rememberLauncherForActivityResult }
            for (u in uris) {
                runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                p.second.add(u)
            }
            tryMount(p.first, p.second)
        }

        val openFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            if (uris.isEmpty()) return@rememberLauncherForActivityResult
            val res = PickedResolver(this@MainActivity)
            val names = uris.map { u ->
                runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                res.add(u)
            }
            // Mount each descriptor picked (or the lone image)
            val entries = com.section9agent.vdr.engine.ImageOpener.libraryEntries(names)
            val toMount = entries.ifEmpty { names.take(1) }
            for (n in toMount) {
                val single = PickedResolver(this@MainActivity)
                res.files.forEach { (k, v) -> single.files[k] = v }
                tryMount(n, single)
            }
        }

        LaunchedEffect(viewIntent.value) {
            val u = viewIntent.value ?: return@LaunchedEffect
            viewIntent.value = null
            val res = PickedResolver(this@MainActivity)
            val n = res.add(u)
            tryMount(n, res)
        }

        Backdrop {
            Scaffold(
                containerColor = Color.Transparent,
                contentColor = Neon.Text,
                bottomBar = {
                    NavigationBar(containerColor = Neon.Surface, modifier = Modifier.gloss(LocalPalette.current.gloss * 0.8f)) {
                        val colors = NavigationBarItemDefaults.colors(indicatorColor = Neon.SurfaceHi, selectedIconColor = Neon.Cyan, selectedTextColor = Neon.Cyan)
                        NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, colors = colors,
                            icon = { Icon(Icons.Filled.LibraryMusic, null) }, label = { Text("Library") })
                        NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, colors = colors,
                            icon = {
                                BadgedBox(badge = { if (app.drives.drives.isNotEmpty()) Badge { Text("${app.drives.drives.size}") } }) {
                                    Icon(Icons.Filled.Album, null)
                                }
                            }, label = { Text("Drives") })
                        NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, colors = colors,
                            icon = { Icon(Icons.Filled.SportsEsports, null) }, label = { Text("Game Music") })
                        NavigationBarItem(selected = tab == 3, onClick = { tab = 3 }, colors = colors,
                            icon = { Icon(Icons.Filled.Settings, null) }, label = { Text("Settings") })
                    }
                }
            ) { pad ->
                Box(Modifier.padding(pad)) {
                    when (tab) {
                        0 -> LibraryScreen(app, onMount = { name, resolver -> tryMount(name, PickedResolver(this@MainActivity, resolver)) },
                            onOpenFiles = { openFiles.launch(arrayOf("*/*")) }, busy = mounter.busy)
                        1 -> DrivesScreen(app, onOpenFiles = { openFiles.launch(arrayOf("*/*")) }, onGoLibrary = { tab = 0 })
                        2 -> GameMusicScreen(app, onOpenFiles = { openFiles.launch(arrayOf("*/*")) }, onGoLibrary = { tab = 0 })
                        else -> SettingsScreen(app, onCheckUpdate = {
                            scope.launch {
                                val r = Updater.check()
                                if (r != null) update = r else mounter.error = "You have the latest version (${BuildConfig.VERSION_NAME})."
                            }
                        })
                    }
                }
            }
        }

        mounter.missing?.let { m ->
            AlertDialog(
                onDismissRequest = { mounter.missing = null; mounter.pending = null },
                title = { Text("One more file needed") },
                text = { Text("This image points to \"$m\", which Android didn't give the app access to.\n\nPick it now (you can select several files at once, e.g. all the .bin files).") },
                confirmButton = { TextButton(onClick = { locate.launch(arrayOf("*/*")) }) { Text("Pick file") } },
                dismissButton = { TextButton(onClick = { mounter.missing = null; mounter.pending = null }) { Text("Cancel") } }
            )
        }
        mounter.error?.let { e ->
            AlertDialog(onDismissRequest = { mounter.error = null }, title = { Text("Virtual Disc Ripper") }, text = { Text(e) },
                confirmButton = { TextButton(onClick = { mounter.error = null }) { Text("OK") } })
        }
        update?.let { rel ->
            AlertDialog(
                onDismissRequest = { if (updateProgress < 0) update = null },
                title = { Text("Update available: ${rel.version}") },
                text = {
                    if (updateProgress >= 0) LinearProgressIndicator(progress = { updateProgress })
                    else Text("You have ${BuildConfig.VERSION_NAME}.\n\n" + rel.notes.take(800))
                },
                confirmButton = {
                    TextButton(enabled = updateProgress < 0, onClick = {
                        updateProgress = 0f
                        scope.launch {
                            try {
                                Updater.downloadAndInstall(this@MainActivity, rel) { updateProgress = it }
                            } catch (e: Exception) {
                                mounter.error = "Update download failed: ${e.message}"
                            }
                            updateProgress = -1f
                            update = null
                        }
                    }) { Text("Download & install") }
                },
                dismissButton = { TextButton(onClick = { update = null }) { Text("Later") } }
            )
        }
    }
}
