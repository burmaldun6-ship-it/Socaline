package com.socaline.app.core.storage

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.socaline.app.core.logging.AppLogger
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption

/**
 * Общие операции безопасного сохранения медиафайлов (MediaStore на API 29+ и
 * CREATE_NEW + NOFOLLOW_LINKS на более старых версиях/приватных каталогах)
 * и единая валидация разрешённых путей загрузки.
 */
internal object MediaStorageHelper {
    private const val TAG = "MediaStorage"

    enum class MediaCollection { AUDIO, IMAGE }

    fun externalPublicDir(type: String): File? {
        if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) return null
        return Environment.getExternalStoragePublicDirectory(type)
    }

    fun defaultDownloadPath(context: Context): String {
        val musicRoot = externalPublicDir(Environment.DIRECTORY_MUSIC)?.absolutePath
        return if (musicRoot != null) {
            File(musicRoot, "Socaline").absolutePath
        } else {
            File(context.filesDir, "Music/Socaline").absolutePath
        }
    }

    fun isAllowedDownloadPath(context: Context, value: String): Boolean {
        if (value.isBlank() || value.contains("..")) return false
        val candidate = value.trim().trimEnd(File.separatorChar)
        if (candidate.isBlank()) return false
        val musicRoot = externalPublicDir(Environment.DIRECTORY_MUSIC)?.absolutePath
            ?: File(Environment.getExternalStorageDirectory(), Environment.DIRECTORY_MUSIC).absolutePath
        val appRoot = context.getExternalFilesDir(null)?.absolutePath
        val filesRoot = context.filesDir.absolutePath
        return isUnder(musicRoot, candidate) ||
            isUnder(appRoot, candidate) ||
            isUnder(filesRoot, candidate)
    }

    fun sanitizeDownloadPath(context: Context, value: String): String {
        val candidate = value.trim().trimEnd(File.separatorChar)
        return if (isAllowedDownloadPath(context, candidate)) candidate else defaultDownloadPath(context)
    }

    private fun isUnder(root: String?, path: String): Boolean {
        if (root.isNullOrBlank()) return false
        return path.equals(root, ignoreCase = true) ||
            path.startsWith(root + File.separator, ignoreCase = true)
    }

    fun sanitizeFileName(raw: String, fallback: String, maxLength: Int = 76): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .trim(' ', '.')
            .take(maxLength)
            .trim(' ', '.')
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") fallback else cleaned
    }

    /**
     * Записывает поток [input] в целевой файл (через MediaStore на API 29+ для публичных
     * директорий Music/ или Pictures/, иначе напрямую через NIO CREATE_NEW + NOFOLLOW_LINKS).
     * Гарантированно закрывает [input] и удаляет pending-запись/битый файл при ошибке.
     * Возвращает фактическое имя сохранённого файла или null при ошибке.
     */
    fun saveStream(
        context: Context,
        collection: MediaCollection,
        targetDir: File,
        displayName: String,
        mimeType: String,
        input: InputStream,
        onError: (String) -> Unit = {},
        writer: (InputStream, OutputStream) -> Boolean
    ): String? {
        input.use { stream ->
            val appDir = context.getExternalFilesDir(null)?.absolutePath
            val filesDir = context.filesDir.absolutePath
            val inAppDir = isUnder(appDir, targetDir.absolutePath) || isUnder(filesDir, targetDir.absolutePath)
            val relative = mediaStoreRelativePath(collection, targetDir)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !inAppDir && relative != null) {
                val contentUri = when (collection) {
                    MediaCollection.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                    MediaCollection.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(contentUri, values)
                if (uri == null) {
                    onError("MediaStore insert returned null")
                    AppLogger.e(TAG, "MediaStore insert failed relative=$relative mime=$mimeType")
                    return null
                }
                try {
                    val output = context.contentResolver.openOutputStream(uri)
                    if (output == null) {
                        onError("MediaStore openOutputStream returned null")
                        AppLogger.e(TAG, "MediaStore openOutputStream failed uri=$uri")
                        context.contentResolver.delete(uri, null, null)
                        return null
                    }
                    val ok = output.use { writer(stream, it) }
                    if (!ok) {
                        onError("write aborted or exceeded limit")
                        context.contentResolver.delete(uri, null, null)
                        return null
                    }
                    val complete = ContentValues().apply {
                        put(MediaStore.MediaColumns.IS_PENDING, 0)
                    }
                    context.contentResolver.update(uri, complete, null, null)
                    val actualName = queryDisplayName(context, uri) ?: displayName
                    AppLogger.i(TAG, "MediaStore write complete relative=$relative mime=$mimeType")
                    return actualName
                } catch (e: CancellationException) {
                    runCatching { context.contentResolver.delete(uri, null, null) }
                    throw e
                } catch (e: Exception) {
                    onError("MediaStore write failed: ${e.message}")
                    AppLogger.e(TAG, "MediaStore write failed uri=$uri", e)
                    runCatching { context.contentResolver.delete(uri, null, null) }
                    return null
                }
            }

            if (!targetDir.isDirectory && !targetDir.mkdirs()) {
                onError("cannot create target directory")
                AppLogger.e(TAG, "Cannot create target directory")
                return null
            }
            val destFile = File(targetDir, displayName)
            val path = destFile.toPath()
            if (Files.isSymbolicLink(path)) {
                onError("refusing symlink destination")
                AppLogger.e(TAG, "Refusing to write through symlink")
                return null
            }
            return try {
                if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
                    Files.deleteIfExists(path)
                }
                val ok = Files.newOutputStream(
                    path,
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS
                ).use { writer(stream, it) }
                if (!ok) {
                    runCatching { Files.deleteIfExists(path) }
                    onError("write aborted or exceeded limit")
                    null
                } else {
                    AppLogger.i(TAG, "Direct write complete bytes=${destFile.length()}")
                    displayName
                }
            } catch (e: CancellationException) {
                runCatching { Files.deleteIfExists(path) }
                throw e
            } catch (e: Exception) {
                onError("direct write failed: ${e.message}")
                AppLogger.e(TAG, "Direct write failed", e)
                runCatching { Files.deleteIfExists(path) }
                null
            }
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        val cursor = context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null
        ) ?: return null
        return cursor.use {
            val column = it.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            if (column >= 0 && it.moveToFirst()) it.getString(column) else null
        }
    }

    private fun mediaStoreRelativePath(collection: MediaCollection, targetDir: File): String? {
        val externalRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/') + "/"
        if (!targetDir.absolutePath.startsWith(externalRoot, ignoreCase = true)) return null
        val relative = targetDir.absolutePath.removePrefix(externalRoot).trimEnd('/')
        val expectedPrefix = when (collection) {
            MediaCollection.AUDIO -> Environment.DIRECTORY_MUSIC
            MediaCollection.IMAGE -> Environment.DIRECTORY_PICTURES
        }
        return if (relative.equals(expectedPrefix, ignoreCase = true) ||
            relative.startsWith("$expectedPrefix/", ignoreCase = true)
        ) {
            "$relative/"
        } else {
            null
        }
    }
}
