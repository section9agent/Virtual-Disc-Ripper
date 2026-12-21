package com.section9agent.vdr.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.section9agent.vdr.Storage

/**
 * Whether "All files access" is on, plus a function that asks for it.
 * Android 11+: opens the system switch (the user flips it, then comes back — we re-check on resume).
 * Android 8-10: a normal storage permission prompt.
 */
@Composable
fun rememberAllFilesAccess(): Pair<Boolean, () -> Unit> {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(Storage.hasAllFiles(ctx)) }
    LifecycleResumeEffect(Unit) {
        granted = Storage.hasAllFiles(ctx)
        onPauseOrDispose { }
    }
    val perm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = Storage.hasAllFiles(ctx)
    }
    return granted to {
        if (Build.VERSION.SDK_INT >= 30) Storage.openAllFilesSettings(ctx)
        else perm.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }
}
