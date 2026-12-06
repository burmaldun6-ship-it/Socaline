package com.socaline.app.core.logging

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import com.socaline.app.core.storage.SettingsRepository
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

enum class LogLevel(val priority: Int) {
    OFF(0),
    VERBOSE(2),
    DEBUG(3),
    INFO(4),
    WARN(5),
    ERROR(6);

    companion object {
        fun from(value: String?): LogLevel =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: INFO
    }
}

object AppLogger {
    private const val FILE_PREFIX = "socaline-"
    private const val PENDING_CRASH_FILE = ".pending_crash"
    private const val MAX_LOG_BYTES = 1024L * 1024L
    private const val MAX_ARCHIVES = 3
    private val lock = Any()
    private val timestampFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd[ HH:mm:ss.SSS]", Locale.ROOT)
    private val archiveFormatter = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.ROOT)
    private val ioExecutor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "SocalineLogger").apply { isDaemon = true }
    }

    private val CLIENT_ID_KV = Regex("""(?i)(client_id\s*[=:]\s*)[^&\s"',}]+""")
    private val CLIENT_ID_JSON = Regex("""(?i)("client_id"\s*:\s*")[^"]+(")""")
    private val AUTHORIZATION = Regex("""(?i)(authorization\s*[:=]\s*)[^\s,;}]+""")
    private val BEARER = Regex("""(?i)\bBearer\s+[A-Za-z0-9._~+/=-]+""")
    private val ACCESS_KEY = Regex("""(?i)(\baccess_?key["']?\s*[=:]\s*["']?)[^&\s"',}]+""")
    private val ACCESS_TOKEN = Regex("""(?i)(\baccess_?token["']?\s*[=:]\s*["']?)[^&\s"',}]+""")
    private val USER_TOKEN = Regex("""(?i)(\buser_?token["']?\s*[=:]\s*["']?)[^&\s"',}]+""")
    private val SECRET = Regex("""(?i)(\b(?:client[_-])?secret["']?\s*[=:]\s*["']?)[^&\s"',}]+""")
    private val SIGNATURE = Regex("""(?i)(\bsig(?:nature)?["']?\s*[=:]\s*["']?)[^&\s"',}]+""")
    private val CID = Regex("""(?i)(\bcid\s*[=:]\s*)[^&\s"',}]+""")
    private val VIDEO_ID = Regex("""(?i)(\bvideoId\s*[=:]\s*"?)[^&\s"',}]+""")
    private val ISRC = Regex("""(?i)(\bisrc\s*[=:]\s*"?)[^&\s"',}]+""")
    private val API_KEY = Regex("""(?i)(\bapi_?key\s*[=:]\s*)[^&\s"',}]+""")
    private val TRACK_URL = Regex("""(?i)(https?://[^\s"]*?/(?:tracks?|users?)/)[^\s"?&]+""")
    private val TRACK_ID = Regex("""(?i)(\btrack[_ -]?id\s*[=:]\s*)[^&\s,}]+""")
    private val TITLE_FIELD = Regex("""(?i)(\b(?:q_)?track["']?\s*[=:]\s*"|\btitle\s*[=:]\s*")[^&\r\n]*?(?="|\s+\w+=|$)""")
    private val ARTIST_FIELD = Regex("""(?i)(\b(?:q_)?artist["']?\s*[=:]\s*"|\bartist\s*[=:]\s*")[^&\r\n]*?(?="|\s+\w+=|$)""")
    private val SEARCH_QUERY = Regex("""(?i)(\bq\s*[=:]\s*)[^&\s]+""")
    private val BARE_TOKEN = Regex("""(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{32,128}(?![A-Za-z0-9_-])""")

    @Volatile
    private var logsDir: File? = null
    @Volatile
    private var isDebuggable: Boolean = false
    @Volatile
    private var level: LogLevel = LogLevel.INFO

    fun init(appContext: Context) {
        val app = appContext.applicationContext
        logsDir = File(app.filesDir, "logs")
        isDebuggable = (app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        level = LogLevel.from(SettingsRepository(app).logLevel)
        installCrashHandler()
        i("AppLogger", "Logger started at $level")
    }

    fun setLevel(context: Context, value: LogLevel) {
        level = value
        SettingsRepository(context.applicationContext).logLevel = value.name
        i("AppLogger", "Log level set to ${value.name}")
    }

    fun d(tag: String, message: String) = log(LogLevel.DEBUG, tag, message, null)
    fun i(tag: String, message: String) = log(LogLevel.INFO, tag, message, null)
    fun w(tag: String, message: String) = log(LogLevel.WARN, tag, message, null)
    fun e(tag: String, message: String, throwable: Throwable? = null) =
        log(LogLevel.ERROR, tag, message, throwable)

    private fun callerInfo(): String {
        val frame = Throwable().stackTrace.firstOrNull {
            !it.className.startsWith("com.socaline.app.core.logging.AppLogger")
        } ?: return "unknown"
        val owner = frame.className.substringAfterLast('.')
        return "$owner.${frame.methodName}(${frame.fileName}:${frame.lineNumber})"
    }

    /** Пользовательские строки в логах не пишутся: только [REDACTED]. */
    fun short(value: String?): String = if (value.isNullOrBlank()) "—" else "[REDACTED]"

    /** «Название — исполнитель» обе части заменены на [REDACTED]. */
    fun media(): String = "«[REDACTED]» — [REDACTED]"

    fun currentLogFile(): File? {
        val dir = logsDir ?: return null
        return dir.listFiles { file ->
            file.isFile && file.name.startsWith(FILE_PREFIX) && file.name.endsWith(".log")
        }?.sortedByDescending { it.lastModified() }?.firstOrNull()
    }

    fun clearLogs() {
        val dir = logsDir ?: return
        synchronized(lock) {
            dir.listFiles()?.forEach {
                if (it.isFile && (it.name.startsWith(FILE_PREFIX) && it.name.endsWith(".log") || it.name == PENDING_CRASH_FILE)) {
                    it.delete()
                }
            }
        }
        i("AppLogger", "Log files cleared")
    }

    /** Проверяет наличие валидного маркера предыдущего краша (создаётся без startActivity). */
    fun pendingCrashLog(): File? {
        val dir = logsDir ?: return null
        val marker = File(dir, PENDING_CRASH_FILE)
        if (!marker.isFile) return null
        return try {
            val fileName = marker.readText(Charsets.UTF_8).trim()
            if (!fileName.startsWith(FILE_PREFIX) || !fileName.endsWith(".log")) {
                marker.delete()
                return null
            }
            val canonicalDir = dir.canonicalFile
            val target = File(dir, fileName).canonicalFile
            if (target.isFile && target.parentFile?.canonicalFile == canonicalDir) {
                target
            } else {
                marker.delete()
                null
            }
        } catch (_: Exception) {
            runCatching { marker.delete() }
            null
        }
    }

    fun clearPendingCrash() {
        val dir = logsDir ?: return
        synchronized(lock) {
            runCatching { File(dir, PENDING_CRASH_FILE).delete() }
        }
    }

    fun redact(input: String): String {
        var out = input
        out = CLIENT_ID_JSON.replace(out, "\"client_id\":\"[REDACTED]\"")
        out = CLIENT_ID_KV.replace(out, "${'$'}1[REDACTED]")
        out = AUTHORIZATION.replace(out, "${'$'}1[REDACTED]")
        out = BEARER.replace(out, "[REDACTED]")
        out = ACCESS_KEY.replace(out, "${'$'}1[REDACTED]")
        out = ACCESS_TOKEN.replace(out, "${'$'}1[REDACTED]")
        out = USER_TOKEN.replace(out, "${'$'}1[REDACTED]")
        out = SECRET.replace(out, "${'$'}1[REDACTED]")
        out = SIGNATURE.replace(out, "${'$'}1[REDACTED]")
        out = CID.replace(out, "${'$'}1[REDACTED]")
        out = VIDEO_ID.replace(out, "${'$'}1[REDACTED]")
        out = ISRC.replace(out, "${'$'}1[REDACTED]")
        out = API_KEY.replace(out, "${'$'}1[REDACTED]")
        out = TRACK_URL.replace(out, "${'$'}1[REDACTED]")
        out = TRACK_ID.replace(out, "${'$'}1[REDACTED]")
        out = TITLE_FIELD.replace(out, "${'$'}1[REDACTED]")
        out = ARTIST_FIELD.replace(out, "${'$'}1[REDACTED]")
        out = SEARCH_QUERY.replace(out, "${'$'}1[REDACTED]")
        out = BARE_TOKEN.replace(out, "[REDACTED]")
        return out
    }

    private fun singleLine(value: String): String =
        value.replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t")

    private fun activeLogFile(dir: File): File =
        File(dir, "$FILE_PREFIX${timestampFormatter.format(LocalDate.now())}.log")

    private fun rotateIfNeeded(dir: File, file: File) {
        if (!file.isFile || file.length() <= MAX_LOG_BYTES) return
        val suffix = archiveFormatter.format(LocalDateTime.now())
        var archive = File(dir, "${file.nameWithoutExtension}_ARCHIVE_$suffix.log")
        var counter = 1
        while (archive.exists()) {
            archive = File(dir, "${file.nameWithoutExtension}_ARCHIVE_$suffix-$counter.log")
            counter++
        }
        if (file.renameTo(archive)) pruneArchives(dir)
    }

    private fun pruneArchives(dir: File) {
        val archives = dir.listFiles { file ->
            file.isFile && file.name.startsWith(FILE_PREFIX) &&
                file.name.contains("_ARCHIVE_") && file.name.endsWith(".log")
        }?.sortedByDescending { it.name } ?: return
        archives.drop(MAX_ARCHIVES).forEach { it.delete() }
    }

    private fun log(logLevel: LogLevel, tag: String, rawMessage: String, throwable: Throwable?) {
        if (level == LogLevel.OFF || logLevel.priority < level.priority) return
        val safeTag = singleLine(tag)
        val detail = throwable?.let { "${it.javaClass.simpleName}: ${it.message.orEmpty()}" }
        val message = if (detail.isNullOrEmpty()) rawMessage else "$rawMessage | $detail"
        val threadName = Thread.currentThread().name
        val location = "[$threadName] [${callerInfo()}]"
        val safeMessage = singleLine(redact(message))
        val trace = throwable?.let { redact(it.stackTraceToString()) }
        val line = "$location $safeMessage"

        if (isDebuggable) {
            when (logLevel) {
                LogLevel.VERBOSE -> Log.v(safeTag, line)
                LogLevel.DEBUG -> Log.d(safeTag, line)
                LogLevel.INFO -> Log.i(safeTag, line)
                LogLevel.WARN -> Log.w(safeTag, line)
                LogLevel.ERROR -> {
                    Log.e(safeTag, line)
                    if (trace != null) Log.e(safeTag, singleLine(trace))
                }
                LogLevel.OFF -> Unit
            }
        } else if (logLevel == LogLevel.ERROR) {
            Log.e(safeTag, line)
        }

        val dir = logsDir ?: return
        val stamp = timestampFormatter.format(LocalDateTime.now())
        val header = "[$stamp] [${logLevel.name}] [$safeTag] $line\n"
        ioExecutor.execute {
            appendToDisk(dir, header, trace)
        }
    }

    private fun appendToDisk(dir: File, header: String, trace: String?) {
        synchronized(lock) {
            try {
                if (!dir.exists()) dir.mkdirs()
                val file = activeLogFile(dir)
                rotateIfNeeded(dir, file)
                FileOutputStream(file, true).use {
                    it.write(header.toByteArray(Charsets.UTF_8))
                    if (trace != null) it.write((trace + "\n").toByteArray(Charsets.UTF_8))
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun writeCrashReport(thread: Thread, throwable: Throwable) {
        val dir = logsDir ?: return
        val stamp = timestampFormatter.format(LocalDateTime.now())
        val redactedTrace = redact(throwable.stackTraceToString())
        val body = "[$stamp] [FATAL] [Crash] Thread ${singleLine(thread.name)}\n$redactedTrace\n"
        synchronized(lock) {
            try {
                if (!dir.exists()) dir.mkdirs()
                val file = activeLogFile(dir)
                rotateIfNeeded(dir, file)
                FileOutputStream(file, true).use {
                    it.write(body.toByteArray(Charsets.UTF_8))
                    it.fd.sync()
                }
                // Записываем маркер для показа диалога при следующем старте (без startActivity из фона).
                File(dir, PENDING_CRASH_FILE).writeText(file.name, Charsets.UTF_8)
            } catch (_: Exception) {
            }
        }
        Log.e("SocalineCrash", "Thread ${singleLine(thread.name)} crashed: ${singleLine(redactedTrace)}")
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (level != LogLevel.OFF) {
                writeCrashReport(thread, throwable)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
