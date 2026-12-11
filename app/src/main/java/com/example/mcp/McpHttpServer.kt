package com.example.mcp

import com.example.logging.DroidCtlLogger
import com.example.service.DroidCtlRuntimeState
import com.example.service.ServerPhase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.nio.charset.StandardCharsets
import java.util.UUID

class McpHttpServer(
    private val port: Int,
    private val protocolHandler: McpProtocolHandler,
    private val logger: DroidCtlLogger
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

            // Note (§8.2): Do NOT reject Host headers (nginx rewrites Host: 127.0.0.1:8767).
            when {
                path == "/health" && request.method == "GET" -> {
                    val snap = DroidCtlRuntimeState.snapshot.value
                    val health = JSONObject().apply {
                        put("status", "ok")
                        put("server", McpProtocolHandler.SERVER_NAME)
                        put("pid", snap.pid)
                        put("tunnel_phase", snap.tunnelPhase.name)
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
                            "Allow" to "POST, OPTIONS",
                            "Access-Control-Allow-Methods" to "POST, OPTIONS",
                            "Access-Control-Allow-Headers" to "Content-Type, Accept, Mcp-Session-Id"
                        )
                    )
                }

                path == "/mcp" && request.method == "GET" -> {
                    val err = JSONObject().apply {
                        put("jsonrpc", "2.0")
                        put("id", JSONObject.NULL)
                        put(
                            "error",
                            JSONObject().apply {
                                put("code", -32600)
                                put("message", "Method Not Allowed: use POST /mcp with application/json")
                            }
                        )
                    }.toString()
                    writeResponse(
                        output = output,
                        statusCode = 405,
                        reason = "Method Not Allowed",
                        body = err,
                        extraHeaders = mapOf("Allow" to "POST, OPTIONS")
                    )
                }

                path == "/mcp" && request.method == "POST" -> {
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
                                put("message", "Endpoint not found: ${request.method} $path (expected POST /mcp)")
                            }
                        )
                    }.toString()
                    writeResponse(output, 404, "Not Found", err)
                }
            }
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
            readLineCrlf(input) // trailing CRLF after chunk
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
    }
}
