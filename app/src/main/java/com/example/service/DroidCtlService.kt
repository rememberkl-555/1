package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.SecureConfigStore
import com.example.logging.DroidCtlLogger
import com.example.mcp.McpHttpServer
import com.example.mcp.McpProtocolHandler
import com.example.mcp.McpToolExecutor
import com.example.tunnel.SshReverseTunnelManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class DroidCtlService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var logger: DroidCtlLogger
    private lateinit var configStore: SecureConfigStore

    private var mcpServer: McpHttpServer? = null
    private var tunnelManager: SshReverseTunnelManager? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var notificationObserverJob: Job? = null
    private var screenshotCheckJob: Job? = null

    private val networkValidated = MutableStateFlow(false)
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        logger = DroidCtlLogger.getInstance(this)
        configStore = SecureConfigStore.getInstance(this)
        ensureServiceNotificationChannel()
        ensureActionChannel(this)
        registerNetworkMonitor()
        observeRuntimeForNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                logger.info("收到停止请求，正在关闭 DroidCtl 服务。")
                stopEngine()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_RESTART -> {
                logger.info("正在重启 DroidCtl MCP 服务与 SSH 隧道...")
                promoteToForeground()
                stopEngine()
                startEngine()
                return START_STICKY
            }

            ACTION_REFRESH_PROJECTION_TYPE -> {
                promoteToForeground()
                return START_STICKY
            }

            else -> {
                promoteToForeground()
                if (mcpServer == null) {
                    startEngine()
                }
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        stopEngine()
        unregisterNetworkMonitor()
        notificationObserverJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startEngine() {
        val config = configStore.reload()
        manageWakeLock(config.keepWakeLock)

        val executor = McpToolExecutor(applicationContext, logger)
        val protocolHandler = McpProtocolHandler(executor, logger)
        val server = McpHttpServer(config.localMcpPort, protocolHandler, logger)
        try {
            server.start()
            mcpServer = server
        } catch (e: Exception) {
            logger.error("启动本地 MCP 服务失败", e)
            return
        }

        val tunnel = SshReverseTunnelManager(config, networkValidated, logger)
        tunnelManager = tunnel
        tunnel.start()

        scheduleScreenshotConsentReminder()
    }

    private fun scheduleScreenshotConsentReminder() {
        screenshotCheckJob?.cancel()
        screenshotCheckJob = serviceScope.launch {
            delay(3_000L)
            if (DroidCtlRuntimeState.getMediaProjectionConsent() == null) {
                logger.info("检测到 MediaProjection 截图尚未授权，已发送高优先级操作提醒通知。")
                notifyNeedsScreenshotConsent(this@DroidCtlService)
            }
        }
    }

    private fun stopEngine() {
        screenshotCheckJob?.cancel()
        screenshotCheckJob = null
        runCatching { tunnelManager?.stop() }
        tunnelManager = null
        runCatching { mcpServer?.stop() }
        mcpServer = null
        releaseWakeLock()
    }

    private fun manageWakeLock(enabled: Boolean) {
        if (!enabled) {
            releaseWakeLock()
            return
        }
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "droidctl:mcp_tunnel_wakelock").apply {
            setReferenceCounted(false)
            acquire()
        }
        logger.info("已获取 PARTIAL_WAKE_LOCK 唤醒锁，保障锁屏后台连接稳定。")
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        }
        wakeLock = null
    }

    private fun registerNetworkMonitor() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        updateInitialNetworkState(cm)
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                evaluateNetwork(cm, network)
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                publishNetworkValidated(validated)
            }

            override fun onLost(network: Network) {
                updateInitialNetworkState(cm)
            }
        }
        networkCallback = callback
        runCatching { cm.registerDefaultNetworkCallback(callback) }
    }

    private fun unregisterNetworkMonitor() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = networkCallback ?: return
        networkCallback = null
        runCatching { cm.unregisterNetworkCallback(cb) }
    }

    private fun updateInitialNetworkState(cm: ConnectivityManager) {
        val active = cm.activeNetwork
        if (active == null) {
            publishNetworkValidated(false)
            return
        }
        evaluateNetwork(cm, active)
    }

    private fun evaluateNetwork(cm: ConnectivityManager, network: Network) {
        val caps = cm.getNetworkCapabilities(network)
        val validated = caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        publishNetworkValidated(validated)
    }

    private fun publishNetworkValidated(validated: Boolean) {
        val prev = networkValidated.value
        networkValidated.value = validated
        DroidCtlRuntimeState.update { it.copy(networkValidated = validated) }
        if (prev != validated) {
            logger.info("默认网络状态变更：${if (validated) "已连通可用" else "离线"}")
        }
    }

    private fun ensureServiceNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            SERVICE_CHANNEL_ID,
            getString(R.string.notification_channel_service_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_service_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun promoteToForeground() {
        val notification = buildNotification(DroidCtlRuntimeState.snapshot.value)
        val fgsTypes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (DroidCtlRuntimeState.getMediaProjectionConsent() != null) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            }
        } else {
            0
        }
        try {
            ServiceCompat.startForeground(this, SERVICE_NOTIFICATION_ID, notification, fgsTypes)
        } catch (e: SecurityException) {
            // 若 MediaProjection 令牌已失效，回退到 specialUse 保持常驻不崩溃
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    SERVICE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                throw e
            }
        }
    }

    private fun observeRuntimeForNotification() {
        notificationObserverJob = serviceScope.launch {
            DroidCtlRuntimeState.snapshot.collect { snap ->
                if (snap.serverPhase != ServerPhase.STOPPED) {
                    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                    nm.notify(SERVICE_NOTIFICATION_ID, buildNotification(snap))
                }
            }
        }
    }

    private fun buildNotification(snap: RuntimeSnapshot): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val restartIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, DroidCtlService::class.java).setAction(ACTION_RESTART),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, DroidCtlService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val tunnelLabel = when (snap.tunnelPhase) {
            TunnelPhase.CONNECTED -> "隧道已连接"
            TunnelPhase.CONNECTING -> "隧道连接中..."
            TunnelPhase.WAITING_NETWORK -> "等待网络就绪"
            TunnelPhase.WAITING_LOCAL_MCP -> "探测本地 MCP"
            TunnelPhase.RECONNECTING -> "重连倒计时（${snap.tunnelNextRetrySeconds ?: 0}秒）"
            TunnelPhase.NOT_CONFIGURED -> "仅本地 MCP 模式"
            TunnelPhase.STOPPED -> "隧道已停止"
        }

        val mcpLabel = when (snap.serverPhase) {
            ServerPhase.RUNNING -> "MCP ${snap.localBindAddress}"
            ServerPhase.STARTING -> "MCP 启动中..."
            ServerPhase.ERROR -> "MCP 异常"
            ServerPhase.STOPPED -> "MCP 已停止"
        }

        return NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("DroidCtl · $tunnelLabel")
            .setContentText("$mcpLabel · 已处理 ${snap.requestCount} 次请求")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.action_restart), restartIntent)
            .addAction(0, getString(R.string.action_stop), stopIntent)
            .build()
    }

    companion object {
        const val SERVICE_CHANNEL_ID = "droidctl_service_channel"
        const val CHANNEL_ACTION = "droidctl_action"
        const val SERVICE_NOTIFICATION_ID = 1000
        const val NOTIF_ID_SCREENSHOT = 1001

        const val ACTION_START = "com.example.action.START_DROIDCTL"
        const val ACTION_RESTART = "com.example.action.RESTART_DROIDCTL"
        const val ACTION_STOP = "com.example.action.STOP_DROIDCTL"
        const val ACTION_REFRESH_PROJECTION_TYPE = "com.example.action.REFRESH_PROJECTION_TYPE"

        fun ensureActionChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val ch = NotificationChannel(
                    CHANNEL_ACTION,
                    "DroidCtl 需要你操作",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "截图授权、隧道断开等需要人工处理的事件"
                    setShowBadge(true)
                }
                nm.createNotificationChannel(ch)
            }
        }

        fun notifyNeedsScreenshotConsent(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            ensureActionChannel(context)
            val open = PendingIntent.getActivity(
                context,
                1001,
                Intent(context, MainActivity::class.java)
                    .putExtra("goto", "status")
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                    ),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ACTION)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle("截图功能待授权")
                .setContentText("手机重启后 MediaProjection 需要重新授权，点此前往状态页")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(open)
                .build()
            runCatching {
                NotificationManagerCompat.from(context).notify(NOTIF_ID_SCREENSHOT, notification)
            }
        }

        fun cancelScreenshotConsentNotification(context: Context) {
            runCatching {
                NotificationManagerCompat.from(context).cancel(NOTIF_ID_SCREENSHOT)
            }
        }

        fun start(context: Context) {
            val intent = Intent(context, DroidCtlService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun restart(context: Context) {
            val intent = Intent(context, DroidCtlService::class.java).setAction(ACTION_RESTART)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, DroidCtlService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun refreshProjectionForegroundType(context: Context) {
            val intent = Intent(context, DroidCtlService::class.java).setAction(ACTION_REFRESH_PROJECTION_TYPE)
            ContextCompat.startForegroundService(context, intent)
        }
    }
}
