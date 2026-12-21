package com.section9agent.vdr

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import com.section9agent.vdr.engine.ByteSource
import com.section9agent.vdr.engine.ChdFile
import com.section9agent.vdr.engine.FileResolver
import com.section9agent.vdr.engine.ImageOpener
import com.section9agent.vdr.engine.RipJob
import java.io.File
import java.util.Locale

/**
 * Direct file access ("All files access"). Android 11+ won't let the folder picker choose Downloads,
 * so apps that browse it (file managers, emulators) ask for this special permission instead.
 * Library folders and the output folder can then be plain paths like /storage/emulated/0/Download.
 */
object Storage {
    val root: File get() = Environment.getExternalStorageDirectory()
    val downloads: File get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
    val music: File get() = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)

    fun isPath(folder: String?) = folder != null && folder.startsWith("/")

    fun hasAllFiles(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= 30) Environment.isExternalStorageManager()
        else ctx.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    /** Android 11+: opens the "All files access" switch for this app. (Older Android uses a normal permission prompt.) */
    fun allFilesSettingsIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + ctx.packageName))

    fun openAllFilesSettings(ctx: Context) {
        try {
            ctx.startActivity(allFilesSettingsIntent(ctx).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Friendly name for a library/output folder (a path or a SAF tree). */
    fun label(ctx: Context, folder: String): String {
        if (!isPath(folder)) return Saf.treeName(ctx, Uri.parse(folder))
        val f = File(folder)
        val rootPath = root.absolutePath
        return if (f.absolutePath.startsWith(rootPath)) f.absolutePath.removePrefix(rootPath).trimStart('/').ifEmpty { "Phone storage" }
        else f.absolutePath
    }

    fun outputFolder(ctx: Context, folder: String): RipJob.OutputFolder =
        if (isPath(folder)) {
            val dir = File(folder)
            dir.mkdirs()
            RipJob.dir(dir)
        } else SafOutputFolder(ctx, Uri.parse(folder))

    /** Finds disc images in a plain folder (a few levels deep). */
    fun scanDir(top: File, maxDepth: Int = 5): List<Saf.FoundImage> {
        val found = ArrayList<Saf.FoundImage>()
        fun walk(dir: File, path: String, depth: Int) {
            val kids = dir.listFiles() ?: return
            val files = kids.filter { it.isFile }
            for (e in ImageOpener.libraryEntries(files.map { it.name })) {
                val f = files.first { it.name == e }
                found.add(Saf.FoundImage(f.name, null, null, dir, path, f.length()))
            }
            if (depth < maxDepth) for (k in kids.filter { it.isDirectory && !it.name.startsWith(".") }.sortedBy { it.name.lowercase(Locale.ROOT) })
                walk(k, if (path.isEmpty()) k.name else "$path/${k.name}", depth + 1)
        }
        walk(top, "", 0)
        return found
    }

    fun scan(ctx: Context, folder: String): List<Saf.FoundImage> =
        if (isPath(folder)) scanDir(File(folder)) else Saf.scan(ctx, Uri.parse(folder))

    fun resolver(ctx: Context, img: Saf.FoundImage): FileResolver =
        if (img.dir != null) FileDirResolver(ctx, img.dir) else TreeResolver(ctx, img.treeUri!!, img.folderDocId!!)
}

/** Resolver over a real directory (needs All files access for Downloads and other shared folders). */
class FileDirResolver(private val ctx: Context, dir: File) : FileResolver.DirResolver(dir) {
    private fun file(name: String) = File(dir, name)
    override fun openDecodedPcm(exactName: String): ByteSource = Saf.decodeToPcm(ctx, Uri.fromFile(file(exactName)), exactName)
    override fun openChd(exactName: String): ChdFile = Saf.openChd(ctx, Uri.fromFile(file(exactName)))
}
