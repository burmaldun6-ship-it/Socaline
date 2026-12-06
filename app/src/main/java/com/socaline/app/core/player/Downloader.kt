package com.socaline.app.core.player

import android.content.Context
import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.network.UrlValidator
import com.socaline.app.core.soundcloud.NetworkBodyReader
import com.socaline.app.core.soundcloud.SoundCloudClient
import com.socaline.app.core.soundcloud.models.AudioQuality
import com.socaline.app.core.soundcloud.models.Track
import com.socaline.app.core.storage.MediaStorageHelper
import com.socaline.app.core.storage.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

private const val MAX_FILE_NAME_LENGTH = 80
private const val MAX_HLS_SEGMENTS = 2000
private const val MAX_DOWNLOAD_BYTES = 250L * 1024 * 1024
private const val TAG = "Downloader"

class Downloader(
    context: Context,
    private val scClient: SoundCloudClient,
    private val httpClient: OkHttpClient
) {
    private val appContext = context.applicationContext
    private val settings = SettingsRepository(appContext)

    @Volatile
    var lastError: String? = null
        private set

    suspend fun downloadTrack(
        track: Track,
        onProgress: (Float) -> Unit = {}
    ): File? = withContext(Dispatchers.IO) {
        lastError = null
        val safeBase = MediaStorageHelper.sanitizeFileName(
            "${track.artist} - ${track.title}",
            fallback = "track_${track.id}",
            maxLength = MAX_FILE_NAME_LENGTH - 5
        )
        val targetDir = File(settings.downloadPath)
        AppLogger.i(
            TAG,
            "Download start id=${track.id} ${AppLogger.media()} durationMs=${track.durationMs} quality=${AudioQuality.HIGH_MP3}"
        )

        val streamUrl = try {
            scClient.resolveStreamUrl(track, AudioQuality.HIGH_MP3)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = "resolve failed: ${e.message}"
            AppLogger.e(TAG, "Stream URL resolve failed for id=${track.id}", e)
            null
        }
        if (streamUrl == null) {
            if (lastError == null) {
                lastError = "no playable transcoding"
                AppLogger.e(TAG, "No stream URL for id=${track.id} (no transcoding)")
            }
            return@withContext null
        }
        AppLogger.i(TAG, "Resolved stream id=${track.id} url=${safeUrl(streamUrl)}")

        val parsedStreamUrl = streamUrl.toHttpUrlOrNull()
        if (parsedStreamUrl == null) {
            lastError = "invalid stream URL"
            return@withContext null
        }

        try {
            val request = Request.Builder().url(parsedStreamUrl).build()
            httpClient.newCall(request).execute().use { response ->
                val contentType = response.header("Content-Type").orEmpty()
                val length = response.body?.contentLength() ?: -1L
                AppLogger.i(
                    TAG,
                    "Stream response id=${track.id} http=${response.code} contentType=\"$contentType\" length=$length"
                )
                if (!response.isSuccessful) {
                    lastError = "stream HTTP ${response.code}"
                    AppLogger.e(TAG, "Stream request failed id=${track.id} http=${response.code}")
                    return@withContext null
                }
                if (length > MAX_DOWNLOAD_BYTES) {
                    lastError = "file exceeds maximum size limit"
                    AppLogger.e(TAG, "Stream exceeds max bytes id=${track.id} length=$length")
                    return@withContext null
                }

                val isHls = streamUrl.contains(".m3u8", ignoreCase = true) ||
                    contentType.contains("mpegurl", ignoreCase = true)
                if (isHls) {
                    val playlist = NetworkBodyReader.readText(response)
                    if (playlist == null) {
                        lastError = "HLS playlist is empty or too large"
                        AppLogger.e(TAG, "HLS playlist invalid id=${track.id}")
                        return@withContext null
                    }
                    AppLogger.d(
                        TAG,
                        "HLS playlist id=${track.id} bytes=${playlist.length} " +
                            "master=${playlist.contains("#EXT-X-STREAM-INF")}"
                    )
                    val hls = downloadHls(playlist, parsedStreamUrl, track.id, onProgress) ?: return@withContext null
                    try {
                        val displayName = "$safeBase.${hls.extension}"
                        val hlsBytes = hls.file.length()
                        AppLogger.i(TAG, "Writing HLS download id=${track.id} tempBytes=$hlsBytes")
                        val actualName = MediaStorageHelper.saveStream(
                            context = appContext,
                            collection = MediaStorageHelper.MediaCollection.AUDIO,
                            targetDir = targetDir,
                            displayName = displayName,
                            mimeType = hls.mimeType,
                            input = hls.file.inputStream(),
                            onError = { reason -> lastError = reason },
                            writer = { input, output ->
                                copyWithProgress(input, output, hlsBytes) { p -> onProgress(0.9f + 0.1f * p) }
                            }
                        ) ?: return@withContext null
                        onProgress(1f)
                        AppLogger.i(TAG, "HLS download saved id=${track.id}")
                        File(targetDir, actualName)
                    } finally {
                        hls.file.delete()
                    }
                } else {
                    val body = response.body
                    if (body == null) {
                        lastError = "empty stream body"
                        AppLogger.e(TAG, "Stream body is null id=${track.id}")
                        return@withContext null
                    }
                    val (ext, mime) = progressiveFormat(contentType, streamUrl)
                    val displayName = "$safeBase.$ext"
                    AppLogger.i(TAG, "Writing progressive download id=${track.id} mime=$mime")
                    val actualName = MediaStorageHelper.saveStream(
                        context = appContext,
                        collection = MediaStorageHelper.MediaCollection.AUDIO,
                        targetDir = targetDir,
                        displayName = displayName,
                        mimeType = mime,
                        input = body.byteStream(),
                        onError = { reason -> lastError = reason },
                        writer = { input, output -> copyWithProgress(input, output, length, onProgress) }
                    ) ?: return@withContext null
                    onProgress(1f)
                    AppLogger.i(TAG, "Progressive download saved id=${track.id}")
                    File(targetDir, actualName)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            AppLogger.e(TAG, "Download failed id=${track.id}", e)
            null
        }
    }

    private fun progressiveFormat(contentType: String, streamUrl: String): Pair<String, String> {
        val ct = contentType.substringBefore(';').trim().lowercase()
        val lowerUrl = streamUrl.lowercase()
        return when {
            ct == "audio/ogg" || ct == "application/ogg" || ct.contains("opus") || lowerUrl.contains(".ogg") || lowerUrl.contains(".opus") ->
                "ogg" to "audio/ogg"
            ct == "audio/mp4" || ct == "audio/aac" || ct == "audio/x-m4a" || lowerUrl.contains(".m4a") ->
                "m4a" to "audio/mp4"
            ct == "audio/flac" || lowerUrl.contains(".flac") ->
                "flac" to "audio/flac"
            else -> "mp3" to "audio/mpeg"
        }
    }

    private data class HlsDownload(val file: File, val extension: String, val mimeType: String)

    private suspend fun downloadHls(
        playlistText: String,
        baseUrl: HttpUrl,
        trackId: Long,
        onProgress: (Float) -> Unit
    ): HlsDownload? {
        var mediaPlaylist = playlistText
        var mediaUrl = baseUrl
        if (playlistText.contains("#EXT-X-STREAM-INF")) {
            val lines = playlistText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            var bestUri: String? = null
            var bestBandwidth = -1L
            for (i in lines.indices) {
                if (!lines[i].startsWith("#EXT-X-STREAM-INF")) continue
                val bandwidth = Regex("BANDWIDTH=(\\d+)").find(lines[i])?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val uri = lines.getOrNull(i + 1)?.takeIf { !it.startsWith("#") } ?: continue
                if (bandwidth >= bestBandwidth) {
                    bestBandwidth = bandwidth
                    bestUri = uri
                }
            }
            val variant = bestUri
            if (variant == null) {
                lastError = "HLS master playlist has no variants"
                AppLogger.e(TAG, "HLS master playlist without variants id=$trackId")
                return null
            }
            val resolvedVariant = resolveSafeUrl(mediaUrl, variant)
            if (resolvedVariant == null) {
                lastError = "unsafe HLS variant URL"
                AppLogger.e(TAG, "Unsafe HLS variant URL id=$trackId")
                return null
            }
            mediaUrl = resolvedVariant
            AppLogger.d(TAG, "HLS variant id=$trackId bandwidth=$bestBandwidth url=${safeUrl(mediaUrl.toString())}")
            val request = Request.Builder().url(mediaUrl).build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    lastError = "HLS variant HTTP ${response.code}"
                    AppLogger.e(TAG, "HLS variant failed id=$trackId http=${response.code}")
                    return null
                }
                mediaPlaylist = NetworkBodyReader.readText(response) ?: run {
                    lastError = "empty or oversized HLS variant"
                    AppLogger.e(TAG, "HLS variant invalid id=$trackId")
                    return null
                }
            }
        }

        val hasUnsupportedEncryption = mediaPlaylist.lineSequence()
            .map { it.trim() }
            .any { it.startsWith("#EXT-X-KEY:") && !it.contains("METHOD=NONE", ignoreCase = true) }
        if (hasUnsupportedEncryption) {
            lastError = "encrypted HLS is not supported"
            AppLogger.e(TAG, "Encrypted HLS stream id=$trackId")
            return null
        }

        val mapUri = Regex("#EXT-X-MAP:URI=\"([^\"]+)\"").find(mediaPlaylist)?.groupValues?.getOrNull(1)
        val segments = mediaPlaylist.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toList()
        if (segments.isEmpty()) {
            lastError = "HLS playlist has no segments"
            AppLogger.e(TAG, "HLS playlist without segments id=$trackId")
            return null
        }
        if (segments.size > MAX_HLS_SEGMENTS) {
            lastError = "HLS playlist exceeds segment limit"
            AppLogger.e(TAG, "HLS segments exceed limit id=$trackId count=${segments.size}")
            return null
        }

        val extension = if (mapUri != null || segments.any { it.contains(".m4s") }) "m4a" else "ts"
        val mimeType = if (extension == "m4a") "audio/mp4" else "video/mp2t"
        val temp = File(appContext.cacheDir, "socaline-hls-$trackId-${System.nanoTime()}.$extension")
        AppLogger.d(TAG, "HLS media id=$trackId segments=${segments.size} init=${mapUri != null} extension=$extension")
        try {
            var cumulativeBytes = 0L
            temp.outputStream().use { output ->
                if (mapUri != null) {
                    val safeMap = resolveSafeUrl(mediaUrl, mapUri)
                        ?: throw IOException("unsafe HLS init segment URL")
                    val initBytes = fetchSegmentBytes(safeMap, "init")
                    cumulativeBytes += initBytes.size
                    if (cumulativeBytes > MAX_DOWNLOAD_BYTES) {
                        throw IOException("HLS download exceeds maximum byte limit")
                    }
                    output.write(initBytes)
                }

                val safeSegments = segments.map { segment ->
                    resolveSafeUrl(mediaUrl, segment)
                        ?: throw IOException("unsafe HLS segment URL")
                }

                var completed = 0
                for (batchStart in safeSegments.indices step 4) {
                    val batchEnd = (batchStart + 4).coerceAtMost(safeSegments.size)
                    val batchBytes = coroutineScope {
                        (batchStart until batchEnd).map { idx ->
                            async(Dispatchers.IO) {
                                fetchSegmentBytes(safeSegments[idx], "segment ${idx + 1}/${safeSegments.size}")
                            }
                        }.awaitAll()
                    }
                    for (bytes in batchBytes) {
                        cumulativeBytes += bytes.size
                        if (cumulativeBytes > MAX_DOWNLOAD_BYTES) {
                            throw IOException("HLS download exceeds maximum byte limit")
                        }
                        output.write(bytes)
                        completed++
                        onProgress(completed.toFloat() / safeSegments.size * 0.9f)
                    }
                }
            }
        } catch (e: CancellationException) {
            temp.delete()
            throw e
        } catch (e: Exception) {
            temp.delete()
            lastError = "HLS download failed: ${e.message}"
            AppLogger.e(TAG, "HLS download failed id=$trackId", e)
            return null
        }
        AppLogger.i(TAG, "HLS downloaded id=$trackId bytes=${temp.length()} segments=${segments.size}")
        return HlsDownload(temp, extension, mimeType)
    }

    private fun fetchSegmentBytes(url: HttpUrl, label: String): ByteArray {
        var lastEx: IOException? = null
        repeat(2) { attempt ->
            try {
                val request = Request.Builder().url(url).build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("$label HTTP ${response.code} ${safeUrl(url.toString())}")
                    }
                    val body = response.body ?: throw IOException("$label empty body")
                    return body.bytes()
                }
            } catch (e: IOException) {
                lastEx = e
                if (attempt == 0) Thread.sleep(250)
            }
        }
        throw lastEx ?: IOException("$label failed")
    }

    private fun resolveSafeUrl(base: HttpUrl, relative: String): HttpUrl? {
        val resolved = base.resolve(relative) ?: return null
        if (!base.isHttps) return resolved
        return if (UrlValidator.isSafeHlsResourceUrl(resolved.toString(), base)) resolved else null
    }

    private fun copyWithProgress(
        input: InputStream,
        output: OutputStream,
        totalBytes: Long,
        onProgress: (Float) -> Unit
    ): Boolean {
        val buffer = ByteArray(8192)
        var downloadedBytes = 0L
        var read: Int
        while (input.read(buffer).also { read = it } != -1) {
            downloadedBytes += read
            if (downloadedBytes > MAX_DOWNLOAD_BYTES) return false
            output.write(buffer, 0, read)
            if (totalBytes > 0) {
                onProgress((downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f))
            }
        }
        AppLogger.d(TAG, "Copied $downloadedBytes bytes (declared $totalBytes)")
        return true
    }

    private fun safeUrl(url: String): String =
        url.toHttpUrlOrNull()?.let { "${it.scheme}://${it.host}${it.encodedPath}" }
            ?: url.substringBefore('?')
}
