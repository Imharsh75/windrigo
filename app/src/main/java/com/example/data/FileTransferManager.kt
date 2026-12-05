package com.example.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.Locale

data class ResolvedPhoneFile(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long
)

/**
 * Zero-permission Android storage helper for Local Wi-Fi File Transfers:
 * - Reads user-picked SAF / Photo Picker URIs via ContentResolver (no broad storage permissions)
 * - Saves files downloaded from PC directly into Android's Downloads folder via MediaStore.Downloads (API 29+)
 */
class FileTransferManager(private val context: Context) {

    fun inspectPickedUri(uri: Uri): ResolvedPhoneFile {
        var name = "windrigo_file_${System.currentTimeMillis()}"
        var size = -1L

        try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) {
                        cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { name = it }
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx)
                    }
                }
            }
        } catch (_: Exception) {
        }

        // Sanitize filename to prevent path separators
        val safeName = name.substringAfterLast('/').substringAfterLast('\\').ifBlank { "file.bin" }
        return ResolvedPhoneFile(uri = uri, displayName = safeName, sizeBytes = size)
    }

    fun openInputStream(uri: Uri) = try {
        context.contentResolver.openInputStream(uri)
    } catch (_: Exception) {
        null
    }

    /**
     * Opens a writeable OutputStream inside the phone's Downloads folder without broad storage permissions.
     * Returns a handle whose finish(success) commits (or deletes on failure) the pending MediaStore entry.
     */
    fun createDownloadTarget(fileName: String): DownloadTarget? {
        val safeName = fileName.substringAfterLast('/').substringAfterLast('\\').ifBlank { "download.bin" }
        val ext = safeName.substringAfterLast('.', "").lowercase(Locale.US)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Windrigo")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return null
                val stream = resolver.openOutputStream(itemUri) ?: run {
                    resolver.delete(itemUri, null, null)
                    return null
                }
                DownloadTarget(
                    outputStream = stream,
                    locationLabel = "Downloads/Windrigo/$safeName",
                    onFinalize = { success ->
                        if (success) {
                            val ready = ContentValues().apply {
                                put(MediaStore.Downloads.IS_PENDING, 0)
                            }
                            resolver.update(itemUri, ready, null, null)
                        } else {
                            resolver.delete(itemUri, null, null)
                        }
                    }
                )
            } catch (_: Exception) {
                null
            }
        } else {
            try {
                val dir = File(
                    context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                    "Windrigo"
                ).apply { mkdirs() }
                val dest = uniqueFile(dir, safeName)
                DownloadTarget(
                    outputStream = FileOutputStream(dest),
                    locationLabel = "Downloads/Windrigo/${dest.name}",
                    onFinalize = { success ->
                        if (!success && dest.exists()) {
                            dest.delete()
                        }
                    }
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) ".${name.substringAfterLast('.')}" else ""
        var index = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_($index)$ext")
            index++
        }
        return candidate
    }

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes < 1024L) return "$bytes B"
            val kb = bytes / 1024.0
            if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
            val mb = kb / 1024.0
            if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
            return String.format(Locale.US, "%.2f GB", mb / 1024.0)
        }
    }
}

class DownloadTarget(
    val outputStream: OutputStream,
    val locationLabel: String,
    private val onFinalize: (success: Boolean) -> Unit
) {
    fun finish(success: Boolean) {
        try {
            onFinalize(success)
        } catch (_: Exception) {
        }
    }
}
