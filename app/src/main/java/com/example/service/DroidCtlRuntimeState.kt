package com.example.service

import android.content.Intent
import android.os.Process
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicBoolean

enum class ServerPhase {
    STOPPED,
    STARTING,
    RUNNING,
    ERROR
}

enum class TunnelPhase {
    NOT_CONFIGURED,
    STOPPED,
    WAITING_LOCAL_MCP,
    WAITING_NETWORK,
    CONNECTING,
    CONNECTED,
    RECONNECTING
}

data class RuntimeSnapshot(
    val serverPhase: ServerPhase = ServerPhase.STOPPED,
    val localBindAddress: String = "127.0.0.1:8767",
    val pid: Int = Process.myPid(),
    val startedAtEpochMs: Long? = null,
    val requestCount: Long = 0L,
    val lastServerError: String? = null,
    val tunnelPhase: TunnelPhase = TunnelPhase.STOPPED,
    val tunnelTarget: String = "",
    val tunnelRemoteBind: String = "",
    val tunnelConnectedSinceMs: Long? = null,
    val tunnelNextRetrySeconds: Int? = null,
    val tunnelReconnectCount: Int = 0,
    val lastTunnelError: String? = null,
    val networkValidated: Boolean = false,
    val screenshotAuthorized: Boolean = false
)

object DroidCtlRuntimeState {
    private val _snapshot = MutableStateFlow(RuntimeSnapshot())
    val snapshot: StateFlow<RuntimeSnapshot> = _snapshot.asStateFlow()

    private val appForegroundFlag = AtomicBoolean(false)

    @Volatile
    private var mediaProjectionResultCode: Int? = null

    @Volatile
    private var mediaProjectionData: Intent? = null

    fun setAppInForeground(inForeground: Boolean) {
        appForegroundFlag.set(inForeground)
    }

    fun isAppInForeground(): Boolean = appForegroundFlag.get()

    fun setMediaProjectionConsent(resultCode: Int, data: Intent) {
        mediaProjectionResultCode = resultCode
        mediaProjectionData = Intent(data)
        _snapshot.update { it.copy(screenshotAuthorized = true) }
    }

    fun clearMediaProjectionConsent() {
        mediaProjectionResultCode = null
        mediaProjectionData = null
        _snapshot.update { it.copy(screenshotAuthorized = false) }
    }

    fun getMediaProjectionConsent(): Pair<Int, Intent>? {
        val code = mediaProjectionResultCode ?: return null
        val intent = mediaProjectionData ?: return null
        return code to Intent(intent)
    }

    fun update(transform: (RuntimeSnapshot) -> RuntimeSnapshot) {
        _snapshot.update(transform)
    }

    fun incrementRequestCount() {
        _snapshot.update { it.copy(requestCount = it.requestCount + 1) }
    }
}
