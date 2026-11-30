package io.github.melos.pulse.notify

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.pm.ApplicationInfo
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 上岛相关的诊断日志，固定写到「下载/pulse-focus.txt」，不用连 adb。
 *
 * 只有一个文件：创建时把 URI 存进 SharedPreferences，之后一直追加；
 * 文件名后缀用 .txt 是因为 MediaStore 会把未知后缀（.log）改成 .txt，
 * 导致按名字查不到旧文件、每次都新建（踩过）。
 *
 * 升级后第一次写入会合并旧的分片文件（pulse-focus.log.txt / (1).txt …）再删掉它们。
 *
 * 日志里 **不写验证码原文**，只留首字符和长度。
 *
 * 只在可调试包（debug）里导出：release 包 [isEnabled] 为 false，一个字节都不写。
 */
object FocusLog {

    const val FILE_NAME = "pulse-focus.txt"

    private const val PREFIX = "pulse-focus"
    private const val PREFS = "focus_diag"
    private const val KEY_URI = "log_uri"
    private const val KEY_SESSION_ALIVE = "session_alive"
    private const val TAG = "FocusLog"
    private const val MAX_CHARS = 200_000

    private val io = Executors.newSingleThreadExecutor { r ->
        Thread(r, "focus-log").apply { isDaemon = true }
    }
    private val timeFormat = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    /** 诊断用的环形缓冲：trace 只写 logcat + 这里，崩溃时一次性带进报告，避免频繁写文件 */
    private const val RING_SIZE = 600
    private val ring = ArrayDeque<String>()
    private val ringLock = Any()

    /** 进程级 context，让 net/data 这类拿不到 Context 的层也能记日志 */
    @Volatile
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun trace(area: String, message: String) {
        val ctx = appContext ?: return
        trace(ctx, area, message)
    }

    fun log(message: String) {
        val ctx = appContext ?: return
        log(ctx, message)
    }

    fun error(message: String, error: Throwable) {
        val ctx = appContext ?: return
        error(ctx, message, error)
    }

    /** 只有可调试包才导出日志，release 包完全静默 */
    fun isEnabled(context: Context): Boolean =
        (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    fun log(context: Context, message: String) = write(context, "I", message, null)

    /**
     * 全量过程日志：进 logcat（tag Pulse/<area>）并留在内存环里。
     * 不直接写文件——每次落盘都要整文件读写，高频调用会把主线程之外的 IO 拖垮。
     */
    fun trace(context: Context, area: String, message: String) {
        if (!isEnabled(context)) return
        val line = timeFormat.format(Date()) + " " + area + " " + message
        synchronized(ringLock) {
            ring.addLast(line)
            while (ring.size > RING_SIZE) ring.removeFirst()
        }
        Log.d("Pulse/$area", message)
    }

    /** remember { } 里必须返回非 Unit（lint RememberReturnType），用它包一层 */
    object TraceMark

    fun traceMark(area: String, message: String): TraceMark {
        trace(area, message)
        return TraceMark
    }

    private fun dumpRing(): String = synchronized(ringLock) { ring.joinToString("\n") }

    /**
     * 会话标记：进程正常退到后台时清掉，闪退后下次启动就能看出「上次没走完」。
     * 原生崩溃（hwui/skia）留不下 Java 栈，这个标记是唯一能自动识别的证据。
     */
    fun markSessionStart(context: Context) {
        if (!isEnabled(context)) return
        val prefs = prefs(context)
        if (prefs.getBoolean(KEY_SESSION_ALIVE, false)) {
            log(context, "上次会话异常结束（没有 Java 崩溃记录即为原生崩溃：hwui/skia/glass）")
        }
        prefs.edit().putBoolean(KEY_SESSION_ALIVE, true).apply()
    }

    fun markSessionHealthy(context: Context) {
        if (!isEnabled(context)) return
        prefs(context).edit().putBoolean(KEY_SESSION_ALIVE, false).apply()
    }

    /**
     * 未捕获异常兜底：把栈、线程、最近 trace 一次性写进下载目录。
     * 只在可调试包安装，release 包保持静默（ADR-017）。
     */
    fun installCrashHandler(context: Context) {
        if (!isEnabled(context)) return
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                Log.e(TAG, "崩溃 thread=${thread.name}", throwable)
                // 崩溃现场必须同步落盘：异步队列随进程一起消失
                append(
                    app,
                    buildLine(
                        "E",
                        "崩溃 thread=${thread.name} ${deviceInfo(app)}\n最近日志:\n" + dumpRing(),
                        throwable
                    )
                )
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun error(context: Context, message: String, error: Throwable) =
        write(context, "E", message, error)

    /** 验证码脱敏：保留首字符与长度，足够排查「有没有识别」，又不会把码写进文件 */
    fun masked(code: String): String =
        if (code.length <= 2) "**(${code.length}位)" else "${code.first()}**(${code.length}位)"

    fun maskedJson(json: String, code: String): String = json.replace(code, masked(code))

    fun deviceInfo(context: Context): String {
        val versionName = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "?"
        val rom = listOf("ro.mi.os.version.name", "ro.miui.ui.version.name", "ro.build.version.incremental")
            .mapNotNull { prop -> systemProperty(prop)?.let { "$prop=$it" } }
            .joinToString(", ")
        return "v$versionName ${Build.MANUFACTURER} ${Build.MODEL} SDK=${Build.VERSION.SDK_INT} $rom"
    }

    @SuppressLint("PrivateApi")
    private fun systemProperty(key: String): String? = runCatching {
        val clazz = Class.forName("android.os.SystemProperties")
        clazz.getMethod("get", String::class.java).invoke(null, key) as? String
    }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun buildLine(level: String, message: String, error: Throwable?): String = buildString {
        append(timeFormat.format(Date())).append(' ').append(level).append(' ').append(message)
        if (error != null) append('\n').append(Log.getStackTraceString(error))
        append('\n')
    }

    private fun write(context: Context, level: String, message: String, error: Throwable?) {
        if (!isEnabled(context)) return
        val app = context.applicationContext
        val line = buildLine(level, message, error)
        io.execute {
            runCatching { append(app, line) }
                .onFailure { Log.w(TAG, "写诊断日志失败", it) }
        }
    }

    private fun append(context: Context, line: String) {
        val existing = read(context).orEmpty()
        val merged = (existing + line).let { if (it.length > MAX_CHARS) it.takeLast(MAX_CHARS) else it }
        writeAll(context, merged)
    }

    private fun read(context: Context): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val file = privateFile(context) ?: return null
            return runCatching { if (file.exists()) file.readText() else null }.getOrNull()
        }
        val uri = resolveUri(context) ?: return null
        return runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
    }

    private fun writeAll(context: Context, content: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            privateFile(context)?.let { file -> runCatching { file.writeText(content) } }
            return
        }
        val uri = resolveUri(context) ?: return
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(content.toByteArray()) }
        }.onFailure {
            // URI 失效（被用户删掉/媒体库重建）：丢掉缓存，下次重新创建
            prefs(context).edit().remove(KEY_URI).apply()
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun resolveUri(context: Context): Uri? {
        val saved = prefs(context).getString(KEY_URI, null)
        if (saved != null) {
            val uri = Uri.parse(saved)
            val readable = runCatching {
                context.contentResolver.openInputStream(uri)?.use { true } ?: false
            }.getOrDefault(false)
            if (readable) return uri
        }
        return adoptOrCreate(context)
    }

    /**
     * 找现有的 pulse-focus* 文件：合并内容到一个文件，删掉其余分片。
     * 这些都只可能是本应用写的诊断日志。
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun adoptOrCreate(context: Context): Uri? {
        val resolver = context.contentResolver
        val existing = queryAll(resolver)
        val uri: Uri
        if (existing.isEmpty()) {
            uri = insertNew(resolver) ?: return null
        } else {
            uri = existing.first().first
            val merged = buildString {
                existing.forEach { (u, _) ->
                    runCatching {
                        resolver.openInputStream(u)?.bufferedReader()?.use { append(it.readText()) }
                    }
                }
            }
            writeRaw(resolver, uri, merged.takeLast(MAX_CHARS))
            existing.drop(1).forEach { (extra, _) -> runCatching { resolver.delete(extra, null, null) } }
        }
        prefs(context).edit().putString(KEY_URI, uri.toString()).apply()
        return uri
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun insertNew(resolver: ContentResolver): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, FILE_NAME)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(downloadsCollection(), values) ?: return null
        runCatching {
            resolver.openOutputStream(uri, "wt")?.use { it.write(ByteArray(0)) }
        }
        resolver.update(uri, ContentValues().apply {
            put(MediaStore.Downloads.IS_PENDING, 0)
        }, null, null)
        return uri
    }

    private fun writeRaw(resolver: ContentResolver, uri: Uri, content: String) {
        runCatching {
            resolver.openOutputStream(uri, "wt")?.use { it.write(content.toByteArray()) }
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun downloadsCollection(): Uri =
        MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** 按 id 升序返回所有历史分片（旧版本创建的 .log.txt / (1).txt 也会命中） */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun queryAll(resolver: ContentResolver): List<Pair<Uri, Long>> = runCatching {
        val collection = downloadsCollection()
        val result = mutableListOf<Pair<Uri, Long>>()
        resolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.DISPLAY_NAME),
            "${MediaStore.Downloads.DISPLAY_NAME} LIKE ?",
            arrayOf("$PREFIX%"),
            "${MediaStore.Downloads._ID} ASC"
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                result += ContentUris.withAppendedId(collection, cursor.getLong(0)) to cursor.getLong(0)
            }
        }
        result
    }.getOrDefault(emptyList())

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun privateFile(context: Context): File? =
        context.getExternalFilesDir(null)?.resolve(FILE_NAME)
}
