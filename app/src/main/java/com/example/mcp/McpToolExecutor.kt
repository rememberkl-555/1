package com.example.mcp

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.util.Base64
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.logging.DroidCtlLogger
import com.example.service.DroidCtlRuntimeState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Headers.Companion.toHeaders
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

data class ToolExecutionResult(
    val text: String,
    val isError: Boolean = false
)

class McpToolExecutor(
    private val context: Context,
    private val logger: DroidCtlLogger,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val clipForegroundWaitAttempts: Int = 20,
    private val clipForegroundWaitDelayMs: Long = 100L
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val notificationCounter = AtomicInteger(2000)

    suspend fun execute(name: String, arguments: JSONObject): ToolExecutionResult {
        logger.tool("tools/call -> $name")
        return try {
            when (name) {
                "env_check" -> execEnvCheck()
                "sh_exec" -> execShell(arguments)
                "fs_list" -> execFsList(arguments)
                "fs_read" -> execFsRead(arguments)
                "fs_write" -> execFsWrite(arguments)
                "http_fetch" -> execHttpFetch(arguments)
                "clip_get" -> execClipGet()
                "clip_set" -> execClipSet(arguments)
                "app_launch" -> execAppLaunch(arguments)
                "notify" -> execNotify(arguments)
                "screenshot" -> execScreenshot()
                else -> ToolExecutionResult("未知工具：$name", isError = true)
            }
        } catch (e: Exception) {
            logger.error("工具 $name 执行失败", e)
            ToolExecutionResult("工具 '$name' 执行出错：${e.message ?: e::class.java.simpleName}", isError = true)
        }
    }

    private fun execEnvCheck(): ToolExecutionResult {
        val snap = DroidCtlRuntimeState.snapshot.value
        val storageGranted = runCatching { hasAllFilesAccess() }.getOrDefault(false)
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryOptIgnored = runCatching {
            pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false
        }.getOrDefault(false)
        val notifGranted = runCatching { hasNotificationPermission() }.getOrDefault(false)
        val screenshotReady = snap.screenshotAuthorized && DroidCtlRuntimeState.getMediaProjectionConsent() != null
        val uid = Process.myUid()
        val abis = JSONArray((Build.SUPPORTED_ABIS ?: emptyArray()).toList())

        val deviceObj = JSONObject().apply {
            put("android_version", Build.VERSION.RELEASE ?: "unknown")
            put("sdk_int", Build.VERSION.SDK_INT)
            put("manufacturer", Build.MANUFACTURER ?: "unknown")
            put("model", Build.MODEL ?: "unknown")
            put("device_name", Build.DEVICE ?: "unknown")
            put("abis", abis)
        }

        val processObj = JSONObject().apply {
            put("uid", uid)
            put("package", appContext.packageName)
            put("is_shell_uid", uid == 2000)
            put("is_root", uid == 0)
            put("shizuku_available", false)
        }

        val capabilitiesObj = JSONObject().apply {
            put("shell_echo", true)
            put("read_own_sandbox", true)
            put("read_sdcard", storageGranted)
            put("app_launch_intent", true)
            put("clipboard_read_fg_only", true)
            put("screenshot_media_projection", screenshotReady)
            put("pm_install", false)
            put("input_tap", false)
            put("uiautomator_dump", false)
            put("termux_pkg_pip", false)
        }

        val notesArr = JSONArray().apply {
            put("sh_exec 运行在应用沙箱 uid，非 shell uid、非 root")
            put("需要 pm/input/uiautomator 请等待 Phase 2 的 Shizuku 接入")
        }

        val payload = JSONObject().apply {
            put("android_version", Build.VERSION.RELEASE ?: "unknown")
            put("sdk_int", Build.VERSION.SDK_INT)
            put("manufacturer", Build.MANUFACTURER ?: "unknown")
            put("model", Build.MODEL ?: "unknown")
            put("abis", abis)
            put("device", deviceObj)
            put("process", processObj)
            put("capabilities", capabilitiesObj)
            put("auth_mode", DroidCtlRuntimeState.currentConfig().authMode())
            put("notes", notesArr)
            put("pid", Process.myPid())
            put("server_phase", snap.serverPhase.name)
            put("server_bind", snap.localBindAddress)
            put("tunnel_phase", snap.tunnelPhase.name)
            put("tunnel_target", snap.tunnelTarget)
            put("network_validated", snap.networkValidated)
            put("storage_all_files_granted", storageGranted)
            put("battery_optimization_ignored", batteryOptIgnored)
            put("notification_permission_granted", notifGranted)
            put("screenshot_authorized", screenshotReady)
            put("app_private_dir", appContext.filesDir.absolutePath)
        }
        return ToolExecutionResult(payload.toString(2))
    }

    private suspend fun execShell(args: JSONObject): ToolExecutionResult = withContext(Dispatchers.IO) {
        val cmd = args.optString("cmd", "").trim()
        if (cmd.isEmpty()) {
            return@withContext ToolExecutionResult("缺少必填参数：cmd", isError = true)
        }
        val timeoutSeconds = args.optInt("timeout_s", 20).coerceIn(1, 120)
        val startMs = System.currentTimeMillis()

        val process = ProcessBuilder(listOf("/system/bin/sh", "-c", cmd))
            .directory(appContext.filesDir)
            .start()

        val stdoutBuf = ByteArrayOutputStream()
        val stderrBuf = ByteArrayOutputStream()
        val outThread = Thread { readBounded(process.inputStream, stdoutBuf, MAX_SHELL_OUTPUT_BYTES) }.apply { start() }
        val errThread = Thread { readBounded(process.errorStream, stderrBuf, MAX_SHELL_OUTPUT_BYTES) }.apply { start() }

        val finished = process.waitFor(timeoutSeconds.toLong(), TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
        }
        outThread.join(1_000L)
        errThread.join(1_000L)

        val exitCode = if (finished) process.exitValue() else -1
        val durationMs = System.currentTimeMillis() - startMs

        val result = JSONObject().apply {
            put("exit_code", exitCode)
            put("timed_out", !finished)
            put("duration_ms", durationMs)
            put("stdout", stdoutBuf.toString(StandardCharsets.UTF_8.name()))
            put("stderr", stderrBuf.toString(StandardCharsets.UTF_8.name()))
        }
        ToolExecutionResult(result.toString(2), isError = !finished)
    }

    private suspend fun execFsList(args: JSONObject): ToolExecutionResult = withContext(Dispatchers.IO) {
        val rawPath = args.optString("path", "").trim()
        if (rawPath.isEmpty()) {
            return@withContext ToolExecutionResult("缺少必填参数：path", isError = true)
        }
        val (target, denialMessage) = resolvePathWithAccessCheck(rawPath)
        if (denialMessage != null) {
            return@withContext ToolExecutionResult(denialMessage, isError = true)
        }
        if (!target.exists()) {
            return@withContext ToolExecutionResult("路径不存在：${target.absolutePath}", isError = true)
        }
        if (!target.isDirectory) {
            return@withContext ToolExecutionResult("目标不是目录：${target.absolutePath}", isError = true)
        }
        val entries = target.listFiles()?.sortedBy { it.name.lowercase() }
            ?: return@withContext ToolExecutionResult("无权列出目录：${target.absolutePath}", isError = true)

        val arr = JSONArray()
        for (entry in entries) {
            arr.put(
                JSONObject().apply {
                    put("name", entry.name)
                    put("size", if (entry.isDirectory) 0L else entry.length())
                    put("mtime_ms", entry.lastModified())
                    put("mtime_iso", Instant.ofEpochMilli(entry.lastModified()).toString())
                    put("is_dir", entry.isDirectory)
                }
            )
        }
        val out = JSONObject().apply {
            put("path", target.absolutePath)
            put("count", entries.size)
            put("entries", arr)
        }
        ToolExecutionResult(out.toString(2))
    }

    private suspend fun execFsRead(args: JSONObject): ToolExecutionResult = withContext(Dispatchers.IO) {
        val rawPath = args.optString("path", "").trim()
        if (rawPath.isEmpty()) {
            return@withContext ToolExecutionResult("缺少必填参数：path", isError = true)
        }
        val maxBytes = args.optInt("max_bytes", 65_536).coerceIn(1, 1_048_576)
        val (target, denialMessage) = resolvePathWithAccessCheck(rawPath)
        if (denialMessage != null) {
            return@withContext ToolExecutionResult(denialMessage, isError = true)
        }
        if (!target.exists() || !target.isFile) {
            return@withContext ToolExecutionResult("文件不存在：${target.absolutePath}", isError = true)
        }

        val totalBytes = target.length()
        val buf = ByteArrayOutputStream()
        target.inputStream().use { input ->
            readBounded(input, buf, maxBytes)
        }
        val bytes = buf.toByteArray()
        val isBinary = looksBinary(bytes)

        val out = JSONObject().apply {
            put("path", target.absolutePath)
            put("total_bytes", totalBytes)
            put("read_bytes", bytes.size)
            put("truncated", totalBytes > bytes.size)
            put("encoding", if (isBinary) "base64" else "utf-8")
            put(
                "content",
                if (isBinary) Base64.encodeToString(bytes, Base64.NO_WRAP)
                else String(bytes, StandardCharsets.UTF_8)
            )
        }
        ToolExecutionResult(out.toString(2))
    }

    private suspend fun execFsWrite(args: JSONObject): ToolExecutionResult = withContext(Dispatchers.IO) {
        val rawPath = args.optString("path", "").trim()
        if (rawPath.isEmpty()) {
            return@withContext ToolExecutionResult("缺少必填参数：path", isError = true)
        }
        if (!args.has("content")) {
            return@withContext ToolExecutionResult("缺少必填参数：content", isError = true)
        }
        val content = args.optString("content", "")
        val append = args.optBoolean("append", false)
        val (target, denialMessage) = resolvePathWithAccessCheck(rawPath)
        if (denialMessage != null) {
            return@withContext ToolExecutionResult(denialMessage, isError = true)
        }
        target.parentFile?.mkdirs()
        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        if (append) {
            target.appendBytes(bytes)
        } else {
            target.writeBytes(bytes)
        }
        val out = JSONObject().apply {
            put("path", target.absolutePath)
            put("bytes_written", bytes.size)
            put("append", append)
            put("total_bytes", target.length())
        }
        ToolExecutionResult(out.toString(2))
    }

    private suspend fun execHttpFetch(args: JSONObject): ToolExecutionResult = withContext(Dispatchers.IO) {
        val url = args.optString("url", "").trim()
        if (url.isEmpty()) {
            return@withContext ToolExecutionResult("缺少必填参数：url", isError = true)
        }
        val scheme = runCatching { URI(url).scheme?.lowercase() }.getOrNull()
        if (scheme != "http" && scheme != "https") {
            return@withContext ToolExecutionResult("仅允许请求 http:// 或 https:// 地址。", isError = true)
        }
        val method = args.optString("method", "GET").trim().uppercase()
        val allowedMethods = setOf("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD")
        if (method !in allowedMethods) {
            return@withContext ToolExecutionResult("不支持的 HTTP 方法：$method", isError = true)
        }

        val headerMap = mutableMapOf<String, String>()
        val headersObj = args.optJSONObject("headers")
        if (headersObj != null) {
            val keys = headersObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                headerMap[key] = headersObj.optString(key, "")
            }
        }

        val bodyText = if (args.has("body") && !args.isNull("body")) args.optString("body") else null
        val contentType = headerMap.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }?.value
            ?: "text/plain; charset=utf-8"
        val reqBody = when {
            method == "GET" || method == "HEAD" -> null
            bodyText != null -> bodyText.toRequestBody(contentType.toMediaTypeOrNull())
            method == "POST" || method == "PUT" || method == "PATCH" -> ByteArray(0).toRequestBody(null)
            else -> null
        }

        val request = Request.Builder()
            .url(url)
            .headers(headerMap.toHeaders())
            .method(method, reqBody)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val rawBytes = ByteArrayOutputStream()
            var truncated = false
            response.body?.byteStream()?.use { stream ->
                val chunk = ByteArray(8192)
                var total = 0
                while (true) {
                    val read = stream.read(chunk)
                    if (read <= 0) break
                    if (total + read > MAX_HTTP_BODY_BYTES) {
                        val remaining = MAX_HTTP_BODY_BYTES - total
                        if (remaining > 0) rawBytes.write(chunk, 0, remaining)
                        truncated = true
                        break
                    }
                    rawBytes.write(chunk, 0, read)
                    total += read
                }
            }
            val bodyBytes = rawBytes.toByteArray()
            val isBinary = looksBinary(bodyBytes)
            val respHeaders = JSONObject()
            for (name in response.headers.names()) {
                respHeaders.put(name, response.headers.values(name).joinToString(", "))
            }
            val out = JSONObject().apply {
                put("status_code", response.code)
                put("message", response.message)
                put("final_url", response.request.url.toString())
                put("headers", respHeaders)
                put("encoding", if (isBinary) "base64" else "utf-8")
                put("truncated", truncated)
                put(
                    "body",
                    if (isBinary) Base64.encodeToString(bodyBytes, Base64.NO_WRAP)
                    else String(bodyBytes, StandardCharsets.UTF_8)
                )
            }
            ToolExecutionResult(out.toString(2))
        }
    }

    private suspend fun execClipGet(): ToolExecutionResult {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !DroidCtlRuntimeState.isAppInForeground()) {
            // 尝试将 DroidCtl 自动拉起到前台，最多等待 2 秒（受系统后台启动限制，部分 ROM 可能拦截）
            mainHandler.post {
                val bringToFront = Intent(appContext, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                }
                runCatching { appContext.startActivity(bringToFront) }
            }
            val attempts = clipForegroundWaitAttempts.coerceAtLeast(1)
            for (i in 0 until attempts) {
                if (DroidCtlRuntimeState.isAppInForeground()) break
                delay(clipForegroundWaitDelayMs.coerceAtLeast(1L))
            }
            if (!DroidCtlRuntimeState.isAppInForeground()) {
                val errJson = JSONObject().apply {
                    put("error", "clipboard_needs_foreground")
                    put("hint", "Android 10+ 限制，读剪贴板需要 App 在前台；已尝试自动前置但失败，请手动打开 DroidCtl")
                    put("auto_tried", true)
                }
                return ToolExecutionResult(errJson.toString(2), isError = true)
            }
        }
        val deferred = CompletableDeferred<ToolExecutionResult>()
        mainHandler.post {
            try {
                val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                if (cm == null) {
                    deferred.complete(ToolExecutionResult("系统剪贴板服务不可用。", isError = true))
                    return@post
                }
                val clip = cm.primaryClip
                val text = if (clip != null && clip.itemCount > 0) {
                    clip.getItemAt(0).coerceToText(appContext)?.toString() ?: ""
                } else {
                    ""
                }
                val payload = JSONObject().apply {
                    put("has_clip", clip != null && clip.itemCount > 0)
                    put("text", text)
                }
                deferred.complete(ToolExecutionResult(payload.toString(2)))
            } catch (e: Exception) {
                deferred.complete(ToolExecutionResult("读取剪贴板失败：${e.message}", isError = true))
            }
        }
        return deferred.await()
    }

    private suspend fun execClipSet(args: JSONObject): ToolExecutionResult {
        if (!args.has("text")) {
            return ToolExecutionResult("缺少必填参数：text", isError = true)
        }
        val text = args.optString("text", "")
        val deferred = CompletableDeferred<ToolExecutionResult>()
        mainHandler.post {
            try {
                val cm = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                if (cm == null) {
                    deferred.complete(ToolExecutionResult("系统剪贴板服务不可用。", isError = true))
                    return@post
                }
                cm.setPrimaryClip(ClipData.newPlainText("droidctl", text))
                val payload = JSONObject().apply {
                    put("status", "ok")
                    put("length", text.length)
                }
                deferred.complete(ToolExecutionResult(payload.toString(2)))
            } catch (e: Exception) {
                deferred.complete(ToolExecutionResult("写入剪贴板失败：${e.message}", isError = true))
            }
        }
        return deferred.await()
    }

    private suspend fun execAppLaunch(args: JSONObject): ToolExecutionResult = withContext(Dispatchers.Main) {
        val pkg = args.optString("package", "").trim()
        if (pkg.isEmpty()) {
            return@withContext ToolExecutionResult("缺少必填参数：package", isError = true)
        }
        val activity = args.optString("activity", "").trim()
        val intent = if (activity.isNotEmpty()) {
            Intent().apply {
                component = ComponentName(pkg, activity)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            appContext.packageManager.getLaunchIntentForPackage(pkg)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } ?: return@withContext ToolExecutionResult(
            "找不到包名 '$pkg' 对应的可启动页面，请确认该应用已安装。",
            isError = true
        )

        appContext.startActivity(intent)
        val out = JSONObject().apply {
            put("launched", true)
            put("package", pkg)
            if (activity.isNotEmpty()) put("activity", activity)
        }
        ToolExecutionResult(out.toString(2))
    }

    private fun execNotify(args: JSONObject): ToolExecutionResult {
        val title = args.optString("title", "").trim()
        val body = args.optString("body", "").trim()
        if (title.isEmpty() && body.isEmpty()) {
            return ToolExecutionResult("请至少提供 title 或 body 参数。", isError = true)
        }
        if (!hasNotificationPermission()) {
            return ToolExecutionResult(
                "Android 13+ 尚未授予通知权限（POST_NOTIFICATIONS），请打开 DroidCtl -> 状态页开启通知权限。",
                isError = true
            )
        }
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            TOOL_ALERT_CHANNEL_ID,
            appContext.getString(R.string.notification_channel_tool_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = appContext.getString(R.string.notification_channel_tool_desc)
        }
        nm.createNotificationChannel(channel)

        val notifId = notificationCounter.incrementAndGet()
        val notification = NotificationCompat.Builder(appContext, TOOL_ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title.ifEmpty { "DroidCtl" })
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        nm.notify(notifId, notification)

        val out = JSONObject().apply {
            put("delivered", true)
            put("notification_id", notifId)
            put("title", title)
        }
        return ToolExecutionResult(out.toString(2))
    }

    private suspend fun execScreenshot(): ToolExecutionResult {
        val captureResult = ScreenCaptureHelper.capture(appContext)
        return captureResult.fold(
            onSuccess = { shot ->
                val out = JSONObject().apply {
                    put("mime_type", "image/png")
                    put("width", shot.width)
                    put("height", shot.height)
                    put("bytes", shot.byteSize)
                    put("base64_png", shot.base64Png)
                }
                ToolExecutionResult(out.toString())
            },
            onFailure = { err ->
                val payload = if (err is ScreenshotUnauthorizedException) {
                    JSONObject().apply {
                        put("error", "media_projection_not_authorized")
                        put("hint", "打开 DroidCtl → 状态页 → 点击「屏幕截图授权」")
                        put("auto_resolvable", false)
                        put("since_boot", err.sinceBoot)
                    }
                } else {
                    JSONObject().apply {
                        put("error", "screenshot_capture_failed")
                        put("hint", err.message ?: "截屏失败，请先在 DroidCtl → 状态页完成 MediaProjection 屏幕截图授权。")
                        put("auto_resolvable", false)
                        put("since_boot", DroidCtlRuntimeState.isScreenshotUnauthorizedSinceBoot())
                    }
                }
                ToolExecutionResult(payload.toString(2), isError = true)
            }
        )
    }

    private fun resolvePathWithAccessCheck(rawPath: String): Pair<File, String?> {
        val privateRoot = appContext.filesDir.canonicalFile
        val resolved = if (rawPath.startsWith("/")) {
            File(rawPath).canonicalFile
        } else {
            File(privateRoot, rawPath).canonicalFile
        }
        val inAppPrivate = resolved.path == privateRoot.path ||
            resolved.path.startsWith(privateRoot.path + File.separator) ||
            resolved.path.startsWith(appContext.cacheDir.canonicalPath + File.separator)

        if (!inAppPrivate && isExternalStoragePath(resolved.path) && !hasAllFilesAccess()) {
            val guidance =
                "尚未授予所有文件访问权限（MANAGE_EXTERNAL_STORAGE），无法访问 '${resolved.path}'。" +
                    "请前往 DroidCtl -> 状态页开启「所有文件访问」，或改用应用私有降级目录：'${privateRoot.absolutePath}'。"
            return resolved to guidance
        }
        return resolved to null
    }

    private fun isExternalStoragePath(path: String): Boolean {
        val extRoot = runCatching { Environment.getExternalStorageDirectory().canonicalPath }.getOrNull()
        return path.startsWith("/sdcard") ||
            path.startsWith("/storage/emulated") ||
            (extRoot != null && (path == extRoot || path.startsWith("$extRoot/")))
    }

    private fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    private fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun looksBinary(bytes: ByteArray): Boolean {
        val sampleLen = minOf(bytes.size, 4096)
        var nonPrintable = 0
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return true
            if (b < 0x09 || (b in 0x0E..0x1F)) nonPrintable++
        }
        return sampleLen > 0 && (nonPrintable.toFloat() / sampleLen) > 0.15f
    }

    private fun readBounded(stream: InputStream, target: ByteArrayOutputStream, maxBytes: Int) {
        val buf = ByteArray(4096)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            target.write(buf, 0, n)
            total += n
        }
    }

    companion object {
        const val TOOL_ALERT_CHANNEL_ID = "droidctl_tool_alerts"
        private const val MAX_SHELL_OUTPUT_BYTES = 256 * 1024
        private const val MAX_HTTP_BODY_BYTES = 512 * 1024

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}
