package com.webdav.music.util

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 调试日志系统：默认关闭，用户在设置中临时开启。
 *
 * 行为：
 * - 未开启时零开销（所有调用直接返回）
 * - 开启后：结构化埋点写入日志文件 + 后台抓取 logcat（含 Media3 / OkHttp 系统日志），完整复现问题
 * - 日志文件位于外部存储 logs 目录，无需权限，文件管理器可访问；并可一键分享或导出到公共下载目录
 * - 由 MainActivity 在启动/退出时强制重置为关闭，保证只在本次会话临时生效
 *
 * 隐私：写文件前会脱敏 Authorization 头，避免分享日志时泄露 WebDAV 密码。
 */
object DebugLog {

    private const val TAG = "DebugLog"
    private const val MAX_BYTES = 4L * 1024 * 1024L // 单文件 4MB
    private const val KEEP_FILES = 3
    private const val AUTH_MASK = "***"

    @Volatile private var enabled = false
    private var writer: BufferedWriter? = null
    private var logFile: File? = null
    private var logcatProcess: Process? = null
    private var readerThread: Thread? = null
    private val lock = Any()
    private val started = AtomicBoolean(false)
    private var unflushed = 0

    fun isEnabled(): Boolean = enabled

    fun currentFile(): File? = logFile

    fun logDir(context: Context): File {
        val base = context.getExternalFilesDir(null) ?: context.filesDir
        return File(base, "logs").apply { mkdirs() }
    }

    fun enable(context: Context): Boolean {
        if (started.getAndSet(true)) return enabled
        try {
            val dir = logDir(context)
            rotateIfNeeded(dir)
            val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
            val file = File(dir, "webdav-music-$stamp.log")
            val w = BufferedWriter(OutputStreamWriter(FileOutputStream(file, true), Charsets.UTF_8))
            synchronized(lock) {
                writer = w
                logFile = file
                unflushed = 0
            }
            writeHeader(context.applicationContext, file)
            startLogcat()
            enabled = true
            log(Log.INFO, TAG, "debug logging enabled → ${file.absolutePath}")
            return true
        } catch (t: Throwable) {
            Log.e(TAG, "enable failed", t)
            started.set(false)
            return false
        }
    }

    fun disable() {
        if (!started.getAndSet(false)) return
        log(Log.INFO, TAG, "debug logging disabled")
        stopLogcat()
        synchronized(lock) {
            try { writer?.flush() } catch (_: Exception) {}
            try { writer?.close() } catch (_: Exception) {}
            writer = null
            logFile = null
            unflushed = 0
        }
        enabled = false
    }

    fun flush() {
        synchronized(lock) {
            try { writer?.flush(); unflushed = 0 } catch (_: Exception) {}
        }
    }

    /** 应用侧结构化埋点：写入文件并镜像到 logcat（未开启时直接返回）。 */
    fun log(level: Int, tag: String, message: String, tr: Throwable? = null) {
        if (!enabled) return
        val head = buildString {
            append(SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date()))
            append(' ').append(levelChar(level)).append('/').append(tag).append(": ").append(message)
            if (tr != null) append('\n').append(Log.getStackTraceString(tr))
        }
        // 同步输出到 logcat，方便 adb 查看；同时被抓取线程捕获
        when (level) {
            Log.VERBOSE -> Log.v(tag, message, tr)
            Log.DEBUG -> Log.d(tag, message, tr)
            Log.INFO -> Log.i(tag, message, tr)
            Log.WARN -> Log.w(tag, message, tr)
            else -> Log.e(tag, message, tr)
        }
        appendLine("[APP] $head")
    }

    // ---------- 内部 ----------

    private fun appendLine(raw: String) {
        val line = redact(raw)
        synchronized(lock) {
            val w = writer ?: return
            try {
                w.write(line)
                w.newLine()
                if (++unflushed >= 20) { w.flush(); unflushed = 0 }
            } catch (_: Exception) {}
        }
    }

    /** 脱敏 Authorization 头，防止日志分享时泄露密码。 */
    private fun redact(line: String): String {
        val idx = indexOfIgnoreCase(line, "authorization")
        if (idx < 0) return line
        val colon = line.indexOf(':', idx)
        if (colon < 0) return line
        return line.substring(0, colon + 1) + " " + AUTH_MASK
    }

    private fun indexOfIgnoreCase(haystack: String, needle: String): Int {
        if (needle.isEmpty()) return -1
        outer@ for (i in 0..haystack.length - needle.length) {
            for (j in needle.indices) {
                if (haystack[i + j].lowercaseChar() != needle[j].lowercaseChar()) continue@outer
            }
            return i
        }
        return -1
    }

    private fun levelChar(level: Int): Char = when (level) {
        Log.VERBOSE -> 'V'
        Log.DEBUG -> 'D'
        Log.INFO -> 'I'
        Log.WARN -> 'W'
        Log.ERROR -> 'E'
        Log.ASSERT -> 'A'
        else -> '?'
    }

    private fun writeHeader(context: Context, file: File) {
        val pi = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        @Suppress("DEPRECATION")
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pi?.longVersionCode
        } else {
            pi?.versionCode?.toLong()
        }
        val lines = arrayOf(
            "=== WebDavMusicPlayer debug log ===",
            "time    : ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}",
            "app     : ${context.packageName}  version=${pi?.versionName ?: "?"} (code=$versionCode)",
            "device  : ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})",
            "android : ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "abi     : ${Build.SUPPORTED_ABIS.joinToString()}",
            "file    : ${file.absolutePath}",
            "note    : Authorization headers are redacted with $AUTH_MASK",
            "--- log ---"
        )
        synchronized(lock) {
            writer?.apply {
                lines.forEach { write(it); newLine() }
                flush()
            }
        }
    }

    private fun rotateIfNeeded(dir: File) {
        val files = dir.listFiles { f -> f.isFile && f.name.startsWith("webdav-music-") && f.name.endsWith(".log") }
            ?.sortedByDescending { it.lastModified() } ?: return
        if (files.size >= KEEP_FILES) {
            files.drop(KEEP_FILES - 1).forEach { runCatching { it.delete() } }
        }
    }

    private fun startLogcat() {
        try {
            logcatProcess?.destroy()
            val p = Runtime.getRuntime().exec(arrayOf("logcat", "-v", "threadtime"))
            logcatProcess = p
            readerThread = Thread({
                try {
                    p.inputStream.bufferedReader().useLines { lines ->
                        for (line in lines) appendLine(line)
                    }
                } catch (_: Exception) { /* 进程被销毁时结束 */ }
            }, "logcat-reader").apply { isDaemon = true; start() }
        } catch (t: Throwable) {
            Log.w(TAG, "logcat capture unavailable (OEM restriction), app events still recorded", t)
        }
    }

    private fun stopLogcat() {
        try { logcatProcess?.destroy() } catch (_: Exception) {}
        logcatProcess = null
        readerThread?.interrupt()
        readerThread = null
    }

    /**
     * 将当前日志复制到公共下载目录，方便用户用文件管理器直接取出提交。
     * 返回对外可见的位置描述；无日志文件或失败返回 null。
     * API ≤28 需要 WRITE_EXTERNAL_STORAGE，未授权时返回 null，由调用方申请权限后重试。
     */
    fun exportToDownloads(context: Context): String? {
        val src = logFile ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exportViaMediaStore(context.applicationContext, src)
        } else {
            exportViaPublicDir(context.applicationContext, src)
        }
    }

    private fun exportViaMediaStore(context: Context, src: File): String? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, src.name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/WebDavMusicPlayer")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            resolver.openOutputStream(uri)?.use { out ->
                src.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Downloads/WebDavMusicPlayer/${src.name}"
        } catch (t: Throwable) {
            Log.w(TAG, "export to downloads failed", t)
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    private fun exportViaPublicDir(context: Context, src: File): String? {
        if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            != PackageManager.PERMISSION_GRANTED) return null
        return try {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "WebDavMusicPlayer"
            ).apply { mkdirs() }
            val dst = File(dir, src.name)
            src.copyTo(dst, overwrite = true)
            dst.absolutePath
        } catch (t: Throwable) {
            Log.w(TAG, "export to public dir failed", t)
            null
        }
    }
}
