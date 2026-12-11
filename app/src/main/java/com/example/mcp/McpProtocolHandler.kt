package com.example.mcp

import com.example.BuildConfig
import com.example.logging.DroidCtlLogger
import org.json.JSONArray
import org.json.JSONObject

sealed interface McpDispatchResponse {
    data class JsonBody(val statusCode: Int, val body: String) : McpDispatchResponse
    data class Empty(val statusCode: Int) : McpDispatchResponse
}

class McpProtocolHandler(
    private val toolExecutor: McpToolExecutor,
    private val logger: DroidCtlLogger
) {
    suspend fun handleJsonRpc(rawBody: String): McpDispatchResponse {
        val request = try {
            JSONObject(rawBody)
        } catch (e: Exception) {
            return McpDispatchResponse.JsonBody(
                statusCode = 200,
                body = jsonRpcError(JSONObject.NULL, -32700, "Parse error: ${e.message}").toString()
            )
        }

        val jsonrpc = request.optString("jsonrpc", "")
        val method = request.optString("method", "")
        val hasId = request.has("id") && !request.isNull("id")
        val id: Any = if (hasId) request.get("id") else JSONObject.NULL

        if (jsonrpc != "2.0" || method.isEmpty()) {
            return McpDispatchResponse.JsonBody(
                statusCode = 200,
                body = jsonRpcError(id, -32600, "Invalid Request: expected jsonrpc='2.0' and non-empty method").toString()
            )
        }

        logger.mcp("JSON-RPC $method (id=${if (hasId) id else "notification"})")

        // Notifications without an id must not return a JSON-RPC result payload
        if (method == "notifications/initialized" || (!hasId && method.startsWith("notifications/"))) {
            return McpDispatchResponse.Empty(statusCode = 202)
        }

        val responseJson = when (method) {
            "initialize" -> handleInitialize(id)
            "ping" -> jsonRpcResult(id, JSONObject())
            "tools/list" -> handleToolsList(id)
            "tools/call" -> handleToolsCall(id, request.optJSONObject("params"))
            else -> jsonRpcError(id, -32601, "Method not found: $method")
        }

        return McpDispatchResponse.JsonBody(statusCode = 200, body = responseJson.toString())
    }

    private fun handleInitialize(id: Any): JSONObject {
        val result = JSONObject().apply {
            put("protocolVersion", PROTOCOL_VERSION)
            put("capabilities", JSONObject().put("tools", JSONObject()))
            put(
                "serverInfo",
                JSONObject().apply {
                    put("name", SERVER_NAME)
                    put("version", BuildConfig.VERSION_NAME)
                }
            )
        }
        return jsonRpcResult(id, result)
    }

    private fun handleToolsList(id: Any): JSONObject {
        val toolsArray = JSONArray()
        for (spec in McpToolDefinitions.allTools()) {
            toolsArray.put(spec.toMcpJson())
        }
        return jsonRpcResult(id, JSONObject().put("tools", toolsArray))
    }

    private suspend fun handleToolsCall(id: Any, params: JSONObject?): JSONObject {
        if (params == null) {
            return jsonRpcError(id, -32602, "Invalid params: missing params object")
        }
        val toolName = params.optString("name", "").trim()
        if (toolName.isEmpty()) {
            return jsonRpcError(id, -32602, "Invalid params: missing tool 'name'")
        }
        val arguments = params.optJSONObject("arguments") ?: JSONObject()
        val execution = toolExecutor.execute(toolName, arguments)

        val contentArray = JSONArray().put(
            JSONObject().apply {
                put("type", "text")
                put("text", execution.text)
            }
        )
        val result = JSONObject().apply {
            put("content", contentArray)
            put("isError", execution.isError)
        }
        return jsonRpcResult(id, result)
    }

    private fun jsonRpcResult(id: Any, result: JSONObject): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }

    private fun jsonRpcError(id: Any, code: Int, message: String): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put(
            "error",
            JSONObject().apply {
                put("code", code)
                put("message", message)
            }
        )
    }

    companion object {
        const val PROTOCOL_VERSION = "2025-06-18"
        const val SERVER_NAME = "droidctl"
    }
}
