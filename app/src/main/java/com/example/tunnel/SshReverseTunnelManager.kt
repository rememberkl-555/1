package com.example.tunnel

import com.example.data.DroidCtlConfig
import com.example.logging.DroidCtlLogger
import com.example.service.DroidCtlRuntimeState
import com.example.service.TunnelPhase
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.Properties

class SshReverseTunnelManager(
    private val config: DroidCtlConfig,
    private val networkValidated: StateFlow<Boolean>,
    private val logger: DroidCtlLogger
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunnelJob: Job? = null

    @Volatile
    private var activeSession: Session? = null

    fun start() {
        if (tunnelJob?.isActive == true) return
        if (!config.isTunnelConfigured()) {
            DroidCtlRuntimeState.update {
                it.copy(
                    tunnelPhase = TunnelPhase.NOT_CONFIGURED,
                    tunnelTarget = "",
                    tunnelRemoteBind = "",
                    tunnelConnectedSinceMs = null,
                    tunnelNextRetrySeconds = null,
                    lastTunnelError = null
                )
            }
            logger.tunnel("已跳过 SSH 隧道：尚未配置中转机地址或私钥。")
            return
        }

        val targetLabel = "${config.relayUser}@${config.relayHost}:${config.relayPort}"
        val remoteBindLabel = "127.0.0.1:${config.remoteBindPort} -> 127.0.0.1:${config.localMcpPort}"

        tunnelJob = scope.launch {
            var backoffSec = INITIAL_BACKOFF_SECONDS
            var reconnects = 0

            while (isActive) {
                // Step 1 (§8.3): Wait until local MCP port is accepting connections
                DroidCtlRuntimeState.update {
                    it.copy(
                        tunnelPhase = TunnelPhase.WAITING_LOCAL_MCP,
                        tunnelTarget = targetLabel,
                        tunnelRemoteBind = remoteBindLabel,
                        tunnelNextRetrySeconds = null
                    )
                }
                val localReady = awaitLocalMcpReady(config.localMcpPort)
                if (!localReady) {
                    if (!isActive) break
                    logger.tunnel("本地 MCP 127.0.0.1:${config.localMcpPort} 尚未就绪，3 秒后重试")
                    delay(3_000L)
                    continue
                }

                // Step 2 (§8.9): Wait until Android reports a validated default network
                if (!networkValidated.value) {
                    DroidCtlRuntimeState.update {
                        it.copy(
                            tunnelPhase = TunnelPhase.WAITING_NETWORK,
                            tunnelConnectedSinceMs = null,
                            tunnelNextRetrySeconds = null
                        )
                    }
                    logger.tunnel("正在等待网络就绪（NET_CAPABILITY_VALIDATED）...")
                    networkValidated.first { it }
                    backoffSec = INITIAL_BACKOFF_SECONDS
                    logger.tunnel("检测到网络已连通，开始建立 SSH 反向隧道。")
                }

                // Step 3: Dial SSH and bind remote loopback port
                DroidCtlRuntimeState.update {
                    it.copy(
                        tunnelPhase = TunnelPhase.CONNECTING,
                        tunnelTarget = targetLabel,
                        tunnelRemoteBind = remoteBindLabel,
                        tunnelNextRetrySeconds = null,
                        lastTunnelError = null
                    )
                }
                logger.tunnel("正在连接 SSH：$targetLabel（远端转发 $remoteBindLabel）...")

                val connectedAt = System.currentTimeMillis()
                try {
                    val session = openTunnelSession()
                    activeSession = session
                    DroidCtlRuntimeState.update {
                        it.copy(
                            tunnelPhase = TunnelPhase.CONNECTED,
                            tunnelConnectedSinceMs = System.currentTimeMillis(),
                            tunnelNextRetrySeconds = null,
                            tunnelReconnectCount = reconnects,
                            lastTunnelError = null
                        )
                    }
                    logger.tunnel("SSH 反向隧道已建立：$remoteBindLabel")

                    // Monitor session health & send 20s keepalives until disconnected or network drops
                    var elapsedSinceKeepaliveMs = 0L
                    while (isActive && session.isConnected) {
                        if (!networkValidated.value) {
                            logger.tunnel("网络已断开，立即关闭失效的 SSH 会话。")
                            break
                        }
                        delay(POLL_INTERVAL_MS)
                        elapsedSinceKeepaliveMs += POLL_INTERVAL_MS
                        if (elapsedSinceKeepaliveMs >= KEEPALIVE_INTERVAL_MS) {
                            elapsedSinceKeepaliveMs = 0L
                            session.sendKeepAliveMsg()
                        }
                    }

                    val uptimeMs = System.currentTimeMillis() - connectedAt
                    if (uptimeMs >= STABLE_SESSION_RESET_MS) {
                        backoffSec = INITIAL_BACKOFF_SECONDS
                    }
                    logger.tunnel("SSH 隧道已断开（本次持续 ${uptimeMs / 1000} 秒）。")
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    val msg = e.message ?: e::class.java.simpleName
                    logger.error("SSH 隧道异常（$targetLabel）", e)
                    DroidCtlRuntimeState.update {
                        it.copy(
                            tunnelConnectedSinceMs = null,
                            lastTunnelError = msg
                        )
                    }
                } finally {
                    disconnectActiveSession()
                }

                if (!isActive) break
                reconnects++

                // If network is down, skip backoff and immediately wait for validated network
                if (!networkValidated.value) {
                    backoffSec = INITIAL_BACKOFF_SECONDS
                    continue
                }

                // Exponential backoff: 3s -> 6s -> 12s -> 24s -> 48s -> 60s max
                logger.tunnel("将在 ${backoffSec} 秒后尝试重连 SSH 隧道（第 $reconnects 次）...")
                for (remaining in backoffSec downTo 1) {
                    if (!isActive || !networkValidated.value) break
                    DroidCtlRuntimeState.update {
                        it.copy(
                            tunnelPhase = TunnelPhase.RECONNECTING,
                            tunnelConnectedSinceMs = null,
                            tunnelNextRetrySeconds = remaining,
                            tunnelReconnectCount = reconnects
                        )
                    }
                    delay(1_000L)
                }
                backoffSec = (backoffSec * 2).coerceAtMost(MAX_BACKOFF_SECONDS)
            }
        }
    }

    fun stop() {
        tunnelJob?.cancel()
        tunnelJob = null
        disconnectActiveSession()
        scope.cancel()
        DroidCtlRuntimeState.update {
            it.copy(
                tunnelPhase = TunnelPhase.STOPPED,
                tunnelConnectedSinceMs = null,
                tunnelNextRetrySeconds = null
            )
        }
        logger.tunnel("SSH 反向隧道管理器已停止。")
    }

    private fun openTunnelSession(): Session {
        val jsch = JSch()
        val keyBytes = config.sshPrivateKeyPem.trim().toByteArray(StandardCharsets.UTF_8)
        jsch.addIdentity("droidctl-key", keyBytes, null, null)

        val session = jsch.getSession(config.relayUser, config.relayHost, config.relayPort)
        val props = Properties().apply {
            put("StrictHostKeyChecking", "no")
            put("PreferredAuthentications", "publickey")
            put("PubkeyAuthentication", "yes")
            put("PasswordAuthentication", "no")
            put("TCPKeepAlive", "yes")
        }
        session.setConfig(props)
        session.serverAliveInterval = KEEPALIVE_INTERVAL_MS.toInt()
        session.serverAliveCountMax = 3
        session.connect(CONNECT_TIMEOUT_MS)

        // Bind only loopback on relay (127.0.0.1:<remoteBindPort> -> 127.0.0.1:<localMcpPort>)
        session.setPortForwardingR(
            "127.0.0.1",
            config.remoteBindPort,
            "127.0.0.1",
            config.localMcpPort
        )
        return session
    }

    private fun disconnectActiveSession() {
        val session = activeSession
        activeSession = null
        if (session != null) {
            runCatching {
                if (session.isConnected) {
                    session.delPortForwardingR("127.0.0.1", config.remoteBindPort)
                }
            }
            runCatching { session.disconnect() }
        }
    }

    private suspend fun awaitLocalMcpReady(port: Int): Boolean {
        repeat(20) {
            if (isTcpPortOpen("127.0.0.1", port)) return true
            delay(300L)
        }
        return false
    }

    private fun isTcpPortOpen(host: String, port: Int): Boolean {
        return try {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 800)
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    companion object {
        private const val INITIAL_BACKOFF_SECONDS = 3
        private const val MAX_BACKOFF_SECONDS = 60
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val KEEPALIVE_INTERVAL_MS = 20_000L
        private const val POLL_INTERVAL_MS = 2_000L
        private const val STABLE_SESSION_RESET_MS = 30_000L
    }
}
