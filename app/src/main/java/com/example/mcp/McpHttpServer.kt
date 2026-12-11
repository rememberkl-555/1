package com.example.mcp

import com.example.logging.DroidCtlLogger
import com.example.service.DroidCtlRuntimeState
import com.example.service.ServerPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

class McpHttpServer(
    private val port: Int,
    private val protocolHandler: McpProtocolHandler,
    private val logger: DroidCtlLogger,
    private val sseHeartbeatCount: Int = DEFAULT_SSE_HEARTBEAT_COUNT,
    private val sseHeartbeatIntervalMs: Long = DEFAULT_SSE_HEARTBEAT_INTERVAL_MS
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var serverSocket: ServerSocket? = null
    private var acceptJob: Job? = null

    val boundPort: Int
        get() = serverSocket?.localPort ?: port

    fun start() {
        if (acceptJob?.isActive == true) return
        DroidCtlRuntimeState.update {
            it.copy(
                serverPhase = ServerPhase.STARTING,
                localBindAddress = "127.0.0.1:$port",
                lastServerError = null
            )
        }
        try {
            val socket = ServerSocket(port, 64, InetAddress.getByName("127.0.0.1")).apply {
                reuseAddress = true
            }
            serverSocket = socket
            val actualPort = socket.localPort
            DroidCtlRuntimeState.update {
                it.copy(
                    serverPhase = ServerPhase.RUNNING,
                    localBindAddress = "127.0.0.1:$actualPort",
                    startedAtEpochMs = System.currentTimeMillis(),
                    lastServerError = null
                )
            }
            logger.mcp("MCP Streamable HTTP 服务已监听 http://127.0.0.1:$actualPort/mcp")

            acceptJob = scope.launch {
                while (isActive && !socket.isClosed) {
                    try {
                        val client = socket.accept()
                        // 每个连接独立协程并发处理，避免 GET /mcp SSE 长连接阻塞其他 POST 工具调用
                        launch { handleClient(client) }
                    } catch (_: SocketException) {
                        break
                    } catch (e: Exception) {
                        logger.error("HTTP 接收连接异常", e)
                    }
                }
            }
        } catch (e: Exception) {
            logger.error("绑定本地 MCP 端口 127.0.0.1:$port 失败", e)
            DroidCtlRuntimeState.update {
                it.copy(
                    serverPhase = ServerPhase.ERROR,
                    lastServerError = e.message ?: "绑定端口 $port 失败"
                )
            }
            throw e
        }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        acceptJob?.cancel()
        acceptJob = null
        scope.cancel()
        DroidCtlRuntimeState.update {
            it.copy(
                serverPhase = ServerPhase.STOPPED,
                startedAtEpochMs = null
            )
        }
        logger.mcp("本地 MCP HTTP 服务已停止。")
    }

    private suspend fun handleClient(socket: Socket) {
        socket.use { client ->
            client.soTimeout = 30_000
            val input = BufferedInputStream(client.getInputStream())
            val output = client.getOutputStream()

            val request = readHttpRequest(input) ?: return
            val path = request.target.substringBefore('?')
            val incomingSessionId = request.headers["mcp-session-id"]
            val sessionId = incomingSessionId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()

            // 注意：绝不拒绝 nginx 改写后的 Host 头（如 Host: 127.0.0.1:8767），避免误报 421。
            when {
                path == "/health" && request.method == "GET" -> {
                    val snap = DroidCtlRuntimeState.snapshot.value
                    val health = JSONObject().apply {
                        put("status", "ok")
                        put("server", McpProtocolHandler.SERVER_NAME)
                        put("pid", snap.pid)
                        put("tunnel_phase", snap.tunnelPhase.name)
                        put("auth_mode", DroidCtlRuntimeState.currentConfig().authMode())
                    }.toString()
                    writeResponse(output, 200, "OK", health, sessionId = null)
                }

                path == "/mcp" && request.method == "OPTIONS" -> {
                    writeResponse(
                        output = output,
                        statusCode = 204,
                        reason = "No Content",
                        body = null,
                        extraHeaders = mapOf(
                            "Allow" to "GET, POST, OPTIONS",
                            "Access-Control-Allow-Methods" to "GET, POST, OPTIONS",
                            "Access-Control-Allow-Headers" to "Content-Type, Accept, Authorization, Mcp-Session-Id"
                        )
                    )
                }

                path == "/mcp" && request.method == "GET" -> {
                    if (checkAuth(request) == 401) {
                        respondUnauthorized(output)
                        return
                    }
                    if (!acceptsEventStream(request)) {
                        val err = JSONObject().apply {
                            put("error", "Not Acceptable: Accept must allow text/event-stream")
                        }.toString()
                        writeResponse(
                            output = output,
                            statusCode = 406,
                            reason = "Not Acceptable",
                            body = err
                        )
                        return
                    }
                    // SSE 保活连接放宽 socket 读超时，允许 30 秒心跳窗口完整结束
                    runCatching { client.soTimeout = 0 }
                    respondEventStreamPing(output, sessionId)
                }

                path == "/mcp" && request.method == "POST" -> {
                    if (checkAuth(request) == 401) {
                        respondUnauthorized(output)
                        return
                    }
                    DroidCtlRuntimeState.incrementRequestCount()
                    when (val result = protocolHandler.handleJsonRpc(request.body)) {
                        is McpDispatchResponse.Empty -> {
                            val reason = if (result.statusCode == 202) "Accepted" else "No Content"
                            writeResponse(output, result.statusCode, reason, body = null, sessionId = sessionId)
                        }
                        is McpDispatchResponse.JsonBody -> {
                            writeResponse(output, result.statusCode, "OK", body = result.body, sessionId = sessionId)
                        }
                    }
                }

                else -> {
                    val err = JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("id", JSONObject.NULL)
                        put(
                            "error",
                            JSONObject().apply {
                                put("code", -32601)
                                put("message", "Endpoint not found: ${request.method} $path (expected POST or GET /mcp)")
                            }
                        )
                    }.toString()
                    writeResponse(output, 404, "Not Found", err)
                }
            }
        }
    }

    /**
     * 应用层 Bearer 鉴权（纵深防御）：
     * - authToken 为空时跳过校验，保持与仅路径令牌模式完全兼容；
     * - authToken 非空时使用恒定时间比对校验 `Authorization: Bearer <token>`，失败返回 401。
     */
    private fun checkAuth(request: HttpRequest): Int? {
        val expected = DroidCtlRuntimeState.currentConfig().authToken.trim()
        if (expected.isEmpty()) return null

        val header = request.headers["authorization"]?.trim() ?: return 401
        if (!header.regionMatches(0, "Bearer ", 0, 7, ignoreCase = true)) {
            return 401
        }
        val got = header.substring(7).trim()
        val matched = MessageDigest.isEqual(
            got.toByteArray(StandardCharsets.UTF_8),
            expected.toByteArray(StandardCharsets.UTF_8)
        )
        return if (matched) null else 401
    }

    private fun respondUnauthorized(output: OutputStream) {
        val err = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", JSONObject.NULL)
            put(
                "error",
                JSONObject().apply {
                    put("code", -32001)
                    put("message", "Unauthorized: missing or invalid Authorization: Bearer token")
                }
            )
        }.toString()
        writeResponse(
            output = output,
            statusCode = 401,
            reason = "Unauthorized",
            body = err,
            extraHeaders = mapOf("WWW-Authenticate" to "Bearer realm=\"droidctl\"")
        )
    }

    private fun acceptsEventStream(request: HttpRequest): Boolean {
        val accept = request.headers["accept"]?.lowercase() ?: return false
        return accept.contains("text/event-stream") || accept.contains("*/*")
    }

    /**
     * GET /mcp 合法空 SSE 流实现（MCP 2025-06-18 Streamable HTTP 兼容）：
     *
     * 设计取舍说明（请勿随意改动）：
     * 1. 不推送任何 JSON-RPC 消息：本服务端暂无主动下推事件，发送空 data 事件会导致客户端 JSON 解析报错，
     *    仅发送 SSE 规范允许的注释行 `: keepalive\n\n` 用于保活与探测确认。
     * 2. 默认 6 次 × 5 秒 = 30 秒后主动关闭：若客户端只是建连探测不会重连，相比无限挂起更省电且更易排障。
     * 3. 必须运行在每连接独立协程（launch { handleClient(client) }）中，防止长连接阻塞 POST /mcp 工具调用。
     */
    private suspend fun respondEventStreamPing(output: OutputStream, sessionId: String) {
        val header = buildString {
            append("HTTP/1.1 200 OK\r\n")
            append("Content-Type: text/event-stream; charset=utf-8\r\n")
            append("Cache-Control: no-store\r\n")
            append("Connection: keep-alive\r\n")
            append("X-Accel-Buffering: no\r\n")
            append("Mcp-Session-Id: ").append(sessionId).append("\r\n")
            append("\r\n")
        }
        try {
            output.write(header.toByteArray(StandardCharsets.US_ASCII))
            output.flush()

            val keepaliveBytes = ": keepalive\n\n".toByteArray(StandardCharsets.UTF_8)
            val count = sseHeartbeatCount.coerceAtLeast(1)
            for (i in 0 until count) {
                if (!currentCoroutineContext().isActive) break
                output.write(keepaliveBytes)
                output.flush()
                if (sseHeartbeatIntervalMs > 0L) {
                    delay(sseHeartbeatIntervalMs)
                }
            }
        } catch (_: IOException) {
            // 客户端已主动断开 SSE 流，静默退出
        }
    }

    private data class HttpRequest(
        val method: String,
        val target: String,
        val headers: Map<String, String>,
        val body: String
    )

    private fun readHttpRequest(input: BufferedInputStream): HttpRequest? {
        val requestLine = readLineCrlf(input) ?: return null
        if (requestLine.isBlank()) return null
        val parts = requestLine.split(" ")
        if (parts.size < 2) return null
        val method = parts[0].uppercase()
        val target = parts[1]

        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = readLineCrlf(input) ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) {
                val key = line.substring(0, idx).trim().lowercase()
                val value = line.substring(idx + 1).trim()
                headers[key] = value
            }
        }

        val bodyBytes = when {
            headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true -> {
                readChunkedBody(input)
            }
            headers["content-length"] != null -> {
                val len = headers["content-length"]?.toIntOrNull()?.coerceIn(0, MAX_REQUEST_BYTES) ?: 0
                readFixedBytes(input, len)
            }
            else -> ByteArray(0)
        }

        return HttpRequest(
            method = method,
            target = target,
            headers = headers,
            body = String(bodyBytes, StandardCharsets.UTF_8)
        )
    }

    private fun readLineCrlf(input: BufferedInputStream): String? {
        val out = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (out.size() == 0) null else out.toString(StandardCharsets.UTF_8.name())
            }
            if (b == '\n'.code) {
                val raw = out.toByteArray()
                val len = if (prev == '\r'.code && raw.isNotEmpty()) raw.size - 1 else raw.size
                return String(raw, 0, len, StandardCharsets.UTF_8)
            }
            out.write(b)
            prev = b
            if (out.size() > 16_384) break
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    private fun readFixedBytes(input: BufferedInputStream, length: Int): ByteArray {
        val buf = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(buf, offset, length - offset)
            if (read <= 0) break
            offset += read
        }
        return if (offset == length) buf else buf.copyOf(offset)
    }

    private fun readChunkedBody(input: BufferedInputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (out.size() < MAX_REQUEST_BYTES) {
            val sizeLine = readLineCrlf(input)?.substringBefore(';')?.trim() ?: break
            val chunkSize = sizeLine.toIntOrNull(16) ?: break
            if (chunkSize <= 0) {
                readLineCrlf(input)
                break
            }
            val allowed = minOf(chunkSize, MAX_REQUEST_BYTES - out.size())
            out.write(readFixedBytes(input, allowed))
            if (chunkSize > allowed) {
                readFixedBytes(input, chunkSize - allowed)
            }
            readLineCrlf(input)
        }
        return out.toByteArray()
    }

    private fun writeResponse(
        output: OutputStream,
        statusCode: Int,
        reason: String,
        body: String?,
        sessionId: String? = null,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val bodyBytes = body?.toByteArray(StandardCharsets.UTF_8) ?: ByteArray(0)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(statusCode).append(' ').append(reason).append("\r\n")
        if (body != null) {
            sb.append("Content-Type: application/json; charset=utf-8\r\n")
        }
        sb.append("Content-Length: ").append(bodyBytes.size).append("\r\n")
        sb.append("Cache-Control: no-store\r\n")
        sb.append("Connection: close\r\n")
        if (!sessionId.isNullOrBlank()) {
            sb.append("Mcp-Session-Id: ").append(sessionId).append("\r\n")
        }
        for ((k, v) in extraHeaders) {
            sb.append(k).append(": ").append(v).append("\r\n")
        }
        sb.append("\r\n")
        output.write(sb.toString().toByteArray(StandardCharsets.US_ASCII))
        if (bodyBytes.isNotEmpty()) {
            output.write(bodyBytes)
        }
        output.flush()
    }

    companion object {
        private const val MAX_REQUEST_BYTES = 2 * 1024 * 1024 // 2 MB max JSON-RPC payload
        const val DEFAULT_SSE_HEARTBEAT_COUNT = 6
        const val DEFAULT_SSE_HEARTBEAT_INTERVAL_MS = 5_000L
    }
}
