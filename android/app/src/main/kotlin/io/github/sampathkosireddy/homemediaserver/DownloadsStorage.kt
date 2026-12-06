package io.github.sampathkosireddy.homemediaserver

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.MediaStore
import io.github.sampathkosireddy.homemediaserver.dlna.Node
import io.github.sampathkosireddy.homemediaserver.dlna.NotFound
import io.github.sampathkosireddy.homemediaserver.dlna.OpenedFile
import io.github.sampathkosireddy.homemediaserver.dlna.Root
import io.github.sampathkosireddy.homemediaserver.dlna.Storage
import java.io.FileInputStream

/** How many of the phone's videos the user lets us read. */
enum class VideoAccess { ALL, SELECTED, NONE }

/**
 * The Download folder. Since Android 11 the folder picker refuses to choose
 * it, so instead we ask for access to videos and read the ones in Download
 * (and the folders inside it) from Android's media index. Only videos show.
 */
class DownloadsStorage(context: Context) : Storage {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    companion object {
        /** Stands for the Download folder in the list of shared folders. */
        const val KEY = "mediastore:download"
        const val NAME = DownloadTree.FOLDER

        private val COLUMNS = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.VOLUME_NAME,
            MediaStore.MediaColumns.RELATIVE_PATH,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
        )

        /** What to ask for: videos on Android 13 and newer, storage before that. */
        val permissions: Array<String>
            get() = when {
                Build.VERSION.SDK_INT >= 34 ->
                    arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
                else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
            }

        fun access(context: Context): VideoAccess {
            fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            return when {
                Build.VERSION.SDK_INT >= 33 && granted(Manifest.permission.READ_MEDIA_VIDEO) -> VideoAccess.ALL
                // Android 14+: the user picked "Select videos", so only those are visible.
                Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> VideoAccess.SELECTED
                Build.VERSION.SDK_INT < 33 && granted(Manifest.permission.READ_EXTERNAL_STORAGE) -> VideoAccess.ALL
                else -> VideoAccess.NONE
            }
        }
    }

    override fun stat(root: Root, parts: List<String>): Node? = runCatching {
        // Without access the folder is hidden from the TV, rather than shown empty.
        if (access(appContext) == VideoAccess.NONE) return null
        DownloadTree.stat(if (parts.isEmpty()) emptyList() else rows(), parts)
    }.getOrNull()

    override fun list(root: Root, parts: List<String>): List<Node>? = runCatching {
        DownloadTree.children(rows(), parts)
    }.getOrNull()

    override fun open(root: Root, parts: List<String>): OpenedFile {
        val row = DownloadTree.file(rows(), parts) ?: throw NotFound(parts.joinToString("/"))
        val uri = ContentUris.withAppendedId(MediaStore.Video.Media.getContentUri(row.volume), row.id)
        val pfd = resolver.openFileDescriptor(uri, "r") ?: throw NotFound(parts.joinToString("/"))
        val channel = FileInputStream(pfd.fileDescriptor).channel
        val size = pfd.statSize.takeIf { it >= 0 } ?: runCatching { channel.size() }.getOrDefault(-1L)
        return OpenedFile(size, channel, pfd)
    }

    /** Every video we may see in Download and the folders inside it, on the phone and any SD card. */
    private fun rows(): List<MediaRow> =
        resolver.query(
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL),
            COLUMNS,
            "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?",
            arrayOf(DownloadTree.PATTERN),
            null,
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(MediaRow(
                        id = c.getLong(0),
                        volume = c.getString(1) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY,
                        relativePath = c.getString(2) ?: continue,
                        name = c.getString(3) ?: continue,
                        size = if (c.isNull(4)) 0L else c.getLong(4),
                    ))
                }
            }
        }.orEmpty()
}
