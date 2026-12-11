package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DroidCtlConfig
import com.example.data.GeneratedSshKeyPair
import com.example.data.SecureConfigStore
import com.example.data.SshKeyGenerator
import com.example.data.SshKeyType
import com.example.logging.DroidCtlLogger
import com.example.logging.LogEntry
import com.example.service.DroidCtlRuntimeState
import com.example.service.DroidCtlService
import com.example.service.RuntimeSnapshot
import com.example.service.ServerPhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class PermissionStatus(
    val notificationsGranted: Boolean = false,
    val allFilesAccessGranted: Boolean = false,
    val batteryOptimizationIgnored: Boolean = false,
    val screenshotAuthorized: Boolean = false
)

sealed interface SelfTestState {
    data object Idle : SelfTestState
    data object Running : SelfTestState
    data class Success(
        val latencyMs: Long,
        val protocolVersion: String,
        val toolCount: Int,
        val deviceModel: String
    ) : SelfTestState
    data class Failure(val reason: String) : SelfTestState
}

sealed interface ToolRunState {
    data object Idle : ToolRunState
    data object Running : ToolRunState
    data class Completed(
        val toolName: String,
        val httpStatus: Int,
        val durationMs: Long,
        val isError: Boolean,
        val responseJson: String
    ) : ToolRunState
    data class Failed(val toolName: String, val message: String) : ToolRunState
}

class DroidCtlViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val configStore = SecureConfigStore.getInstance(appContext)
    private val logger = DroidCtlLogger.getInstance(appContext)
    private val localHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    val config: StateFlow<DroidCtlConfig> = configStore.config
    val runtime: StateFlow<RuntimeSnapshot> = DroidCtlRuntimeState.snapshot
    val logs: StateFlow<List<LogEntry>> = logger.entries

    private val _permissions = MutableStateFlow(computePermissions())
    val permissions: StateFlow<PermissionStatus> = _permissions.asStateFlow()

    private val _selfTestState = MutableStateFlow<SelfTestState>(SelfTestState.Idle)
    val selfTestState: StateFlow<SelfTestState> = _selfTestState.asStateFlow()

    private val _toolRunState = MutableStateFlow<ToolRunState>(ToolRunState.Idle)
    val toolRunState: StateFlow<ToolRunState> = _toolRunState.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    init {
        viewModelScope.launch {
            runtime.collect { snap ->
                _permissions.value = computePermissions(snap.screenshotAuthorized)
            }
        }
    }

    fun refreshPermissions() {
        _permissions.value = computePermissions(runtime.value.screenshotAuthorized)
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    fun saveConfig(updated: DroidCtlConfig, restartIfRunning: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            configStore.save(updated)
            logger.info("已加密保存配置（中转机=${updated.relayHost.ifBlank { "仅本地" }}:${updated.relayPort}，本地=127.0.0.1:${updated.localMcpPort}）。")
            withContext(Dispatchers.Main) {
                if (restartIfRunning) {
                    if (runtime.value.serverPhase == ServerPhase.RUNNING) {
                        DroidCtlService.restart(appContext)
                    } else {
                        DroidCtlService.start(appContext)
                    }
                }
                _statusBanner.value = "配置已加密保存。"
            }
        }
    }

    fun generateKeyPair(type: SshKeyType, onGenerated: (GeneratedSshKeyPair) -> Unit) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pair = SshKeyGenerator.generate(type)
                logger.info("已在本机生成 ${pair.keyTypeLabel} SSH 密钥对（${pair.sha256Fingerprint}）。")
                withContext(Dispatchers.Main) {
                    onGenerated(pair)
                }
            } catch (e: Exception) {
                logger.error("生成 SSH 密钥对失败", e)
                _statusBanner.value = "密钥生成失败：${e.message}"
            }
        }
    }

    fun importPrivateKey(
        privateKeyPem: String,
        onSuccess: (GeneratedSshKeyPair) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val pair = SshKeyGenerator.inspectPrivateKey(privateKeyPem)
                logger.info("已导入 ${pair.keyTypeLabel} SSH 私钥（${pair.sha256Fingerprint}）。")
                withContext(Dispatchers.Main) { onSuccess(pair) }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError(e.message ?: "无效的 SSH 私钥格式")
                }
            }
        }
    }

    fun startService() {
        DroidCtlService.start(appContext)
    }

    fun restartService() {
        DroidCtlService.restart(appContext)
    }

    fun stopService() {
        DroidCtlService.stop(appContext)
    }

    fun clearLogs() {
        logger.clear()
    }

    fun logFilePath(): String = logger.logFilePath()

    fun exportConfigJson(overrideConfig: DroidCtlConfig? = null): String {
        return (overrideConfig ?: config.value).toExportJson().toString(2)
    }

    fun importConfigJson(
        rawJson: String,
        onSuccess: (DroidCtlConfig) -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val merged = DroidCtlConfig.importFromJson(config.value, rawJson)
                configStore.save(merged)
                logger.info("已从 JSON 导入配置（远端端口=${merged.remoteBindPort}，鉴权模式=${merged.authMode()}；私钥未导入）。")
                withContext(Dispatchers.Main) {
                    if (runtime.value.serverPhase == ServerPhase.RUNNING) {
                        DroidCtlService.restart(appContext)
                    }
                    onSuccess(merged)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onError(e.message ?: "导入文件格式无效，请确认是 DroidCtl 导出的 JSON")
                }
            }
        }
    }

    fun resetToolRunState() {
        _toolRunState.value = ToolRunState.Idle
    }

    fun runLocalSelfTest() {
        viewModelScope.launch(Dispatchers.IO) {
            _selfTestState.value = SelfTestState.Running
            val port = config.value.localMcpPort
            val endpoint = "http://127.0.0.1:$port/mcp"
            val start = System.currentTimeMillis()
            try {
                // 1. initialize (also verifies Host: 127.0.0.1:8767 compatibility per §8.2)
                val initResp = postMcp(
                    endpoint,
                    """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"droidctl-selftest","version":"1.0"}}}"""
                )
                val initJson = JSONObject(initResp.second)
                val protocol = initJson.getJSONObject("result").getString("protocolVersion")

                // 2. notifications/initialized (expects 202)
                postMcp(endpoint, """{"jsonrpc":"2.0","method":"notifications/initialized"}""")

                // 3. tools/list
                val listResp = postMcp(endpoint, """{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
                val listJson = JSONObject(listResp.second)
                val toolsCount = listJson.getJSONObject("result").getJSONArray("tools").length()

                // 4. tools/call env_check
                val envResp = postMcp(
                    endpoint,
                    """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"env_check","arguments":{}}}"""
                )
                val envJson = JSONObject(envResp.second)
                val envText = envJson.getJSONObject("result")
                    .getJSONArray("content")
                    .getJSONObject(0)
                    .getString("text")
                val envPayload = JSONObject(envText)
                val model = envPayload.optString("model", Build.MODEL)

                val elapsed = System.currentTimeMillis() - start
                _selfTestState.value = SelfTestState.Success(
                    latencyMs = elapsed,
                    protocolVersion = protocol,
                    toolCount = toolsCount,
                    deviceModel = model
                )
            } catch (e: Exception) {
                _selfTestState.value = SelfTestState.Failure(
                    e.message ?: "无法连接到本地 MCP 端点 127.0.0.1:$port"
                )
            }
        }
    }

    fun invokeTool(toolName: String, argumentsJsonText: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _toolRunState.value = ToolRunState.Running
            val port = config.value.localMcpPort
            val endpoint = "http://127.0.0.1:$port/mcp"
            val start = System.currentTimeMillis()
            try {
                val argsObj = if (argumentsJsonText.isBlank()) JSONObject() else JSONObject(argumentsJsonText)
                val rpc = JSONObject().apply {
                    put("jsonrpc", "2.0")
                    put("id", System.currentTimeMillis())
                    put("method", "tools/call")
                    put(
                        "params",
                        JSONObject().apply {
                            put("name", toolName)
                            put("arguments", argsObj)
                        }
                    )
                }
                val (code, body) = postMcp(endpoint, rpc.toString())
                val duration = System.currentTimeMillis() - start
                val parsed = runCatching { JSONObject(body) }.getOrNull()
                val isErr = parsed?.optJSONObject("result")?.optBoolean("isError", false)
                    ?: parsed?.has("error")
                    ?: (code >= 400)
                val pretty = parsed?.toString(2) ?: body
                _toolRunState.value = ToolRunState.Completed(
                    toolName = toolName,
                    httpStatus = code,
                    durationMs = duration,
                    isError = isErr,
                    responseJson = pretty
                )
            } catch (e: Exception) {
                _toolRunState.value = ToolRunState.Failed(
                    toolName = toolName,
                    message = e.message ?: "调用失败（请确认本地 MCP 服务已启动）"
                )
            }
        }
    }

    private fun postMcp(url: String, jsonBody: String): Pair<Int, String> {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/json, text/event-stream")
            .post(jsonBody.toRequestBody(mediaType))
        val token = config.value.authToken.trim()
        if (token.isNotEmpty()) {
            builder.header("Authorization", "Bearer $token")
        }
        localHttpClient.newCall(builder.build()).execute().use { resp ->
            return resp.code to (resp.body?.string() ?: "")
        }
    }

    private fun computePermissions(screenshotAuth: Boolean = DroidCtlRuntimeState.snapshot.value.screenshotAuthorized): PermissionStatus {
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val storage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
        val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val battery = pm?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false
        return PermissionStatus(
            notificationsGranted = notif,
            allFilesAccessGranted = storage,
            batteryOptimizationIgnored = battery,
            screenshotAuthorized = screenshotAuth
        )
    }
}
