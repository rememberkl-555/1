package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Screenshot
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DroidCtlConfig
import com.example.logging.LogCategory
import com.example.logging.LogEntry
import com.example.service.RuntimeSnapshot
import com.example.service.ServerPhase
import com.example.service.TunnelPhase
import com.example.ui.PermissionStatus
import com.example.ui.SelfTestState
import com.example.ui.theme.DroidCtlThemeTokens
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun StatusScreen(
    config: DroidCtlConfig,
    runtime: RuntimeSnapshot,
    permissions: PermissionStatus,
    recentLogs: List<LogEntry>,
    selfTestState: SelfTestState,
    onStartService: () -> Unit,
    onRestartService: () -> Unit,
    onStopService: () -> Unit,
    onRunSelfTest: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenAllFilesSettings: () -> Unit,
    onRequestBatteryWhitelist: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onOpenFullLogs: () -> Unit,
    onOpenConfig: () -> Unit
) {
    val ext = DroidCtlThemeTokens.extended
    val isRunning = runtime.serverPhase == ServerPhase.RUNNING || runtime.serverPhase == ServerPhase.STARTING

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            TelemetryHeroCard(
                config = config,
                runtime = runtime,
                isRunning = isRunning,
                selfTestState = selfTestState,
                onStartService = onStartService,
                onRestartService = onRestartService,
                onStopService = onStopService,
                onRunSelfTest = onRunSelfTest,
                onOpenConfig = onOpenConfig
            )
        }

        item {
            Text(
                text = "权限与后台运行就绪状态",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ReadinessTile(
                        title = "通知权限",
                        subtitle = if (permissions.notificationsGranted) "已授予" else "点击授权",
                        granted = permissions.notificationsGranted,
                        icon = Icons.Filled.NotificationsActive,
                        tag = "perm_notifications_card",
                        onClick = onRequestNotifications,
                        modifier = Modifier.weight(1f)
                    )
                    ReadinessTile(
                        title = "所有文件 (/sdcard)",
                        subtitle = if (permissions.allFilesAccessGranted) "已允许读写" else "仅限私有目录",
                        granted = permissions.allFilesAccessGranted,
                        icon = Icons.Filled.FolderOpen,
                        tag = "perm_storage_card",
                        onClick = onOpenAllFilesSettings,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ReadinessTile(
                        title = "电池优化白名单",
                        subtitle = if (permissions.batteryOptimizationIgnored) "已无限制" else "点击加白名单",
                        granted = permissions.batteryOptimizationIgnored,
                        icon = Icons.Filled.BatteryChargingFull,
                        tag = "perm_battery_card",
                        onClick = onRequestBatteryWhitelist,
                        modifier = Modifier.weight(1f)
                    )
                    ReadinessTile(
                        title = "屏幕截图授权",
                        subtitle = if (permissions.screenshotAuthorized) "投屏截图已就绪" else "未授权 · 点此开启",
                        granted = permissions.screenshotAuthorized,
                        urgentAlert = !permissions.screenshotAuthorized,
                        icon = Icons.Filled.Screenshot,
                        tag = "perm_screenshot_card",
                        onClick = onRequestScreenCapture,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = ext.terminalSurface),
                border = BorderStroke(1.dp, ext.subtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "最近运行日志（${recentLogs.size}/50）",
                            style = MaterialTheme.typography.titleSmall,
                            color = ext.terminalText
                        )
                        TextButton(
                            onClick = onOpenFullLogs,
                            modifier = Modifier.testTag("status_open_full_logs")
                        ) {
                            Text("全部日志")
                        }
                    }
                    HorizontalDivider(color = ext.subtleBorder)
                    Spacer(Modifier.height(8.dp))
                    if (recentLogs.isEmpty()) {
                        Text(
                            text = "暂无运行日志。点击「启动服务」即可监听 127.0.0.1:${config.localMcpPort}/mcp。",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.bodySmall,
                            color = ext.terminalMuted
                        )
                    } else {
                        val preview = recentLogs.takeLast(14)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            preview.forEach { entry ->
                                val tagColor = when (entry.category) {
                                    LogCategory.ERROR -> MaterialTheme.colorScheme.error
                                    LogCategory.TUNNEL -> ext.infoCyan
                                    LogCategory.MCP -> ext.liveGreen
                                    LogCategory.TOOL -> ext.warningAmber
                                    LogCategory.SYSTEM -> ext.terminalMuted
                                }
                                Text(
                                    text = entry.formatLine(),
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.category == LogCategory.ERROR) tagColor else ext.terminalText,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryHeroCard(
    config: DroidCtlConfig,
    runtime: RuntimeSnapshot,
    isRunning: Boolean,
    selfTestState: SelfTestState,
    onStartService: () -> Unit,
    onRestartService: () -> Unit,
    onStopService: () -> Unit,
    onRunSelfTest: () -> Unit,
    onOpenConfig: () -> Unit
) {
    val ext = DroidCtlThemeTokens.extended
    val accentColor = when {
        runtime.serverPhase == ServerPhase.ERROR -> MaterialTheme.colorScheme.error
        runtime.serverPhase == ServerPhase.RUNNING && runtime.tunnelPhase == TunnelPhase.CONNECTED -> ext.liveGreen
        runtime.serverPhase == ServerPhase.RUNNING -> ext.infoCyan
        else -> MaterialTheme.colorScheme.outline
    }

    val pulseTransition = rememberInfiniteTransition(label = "live_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.14f),
                                Color.Transparent
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(size.width, size.height * 0.75f)
                        )
                    )
                }
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 顶部状态栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .alpha(if (isRunning) pulseAlpha else 0.5f)
                            .background(accentColor, CircleShape)
                    )
                    Column {
                        Text(
                            text = when (runtime.serverPhase) {
                                ServerPhase.RUNNING -> "MCP 服务运行中"
                                ServerPhase.STARTING -> "正在启动服务..."
                                ServerPhase.ERROR -> "服务运行异常"
                                ServerPhase.STOPPED -> "MCP 服务已停止"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "进程 PID ${runtime.pid} · 已处理 ${runtime.requestCount} 次请求",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                StatusPill(
                    text = if (runtime.networkValidated) "网络就绪" else "离线",
                    color = if (runtime.networkValidated) ext.liveGreen else ext.warningAmber
                )
            }

            // 本地服务与隧道状态行
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val serverBadge = when (runtime.serverPhase) {
                    ServerPhase.RUNNING -> "运行中"
                    ServerPhase.STARTING -> "启动中"
                    ServerPhase.ERROR -> "异常"
                    ServerPhase.STOPPED -> "已停止"
                }
                EndpointStatusRow(
                    icon = Icons.Filled.Dns,
                    label = "本地 Streamable HTTP",
                    value = "http://${runtime.localBindAddress}/mcp",
                    badgeText = serverBadge,
                    badgeColor = if (runtime.serverPhase == ServerPhase.RUNNING) ext.liveGreen else MaterialTheme.colorScheme.onSurfaceVariant
                )

                val tunnelBadgeColor = when (runtime.tunnelPhase) {
                    TunnelPhase.CONNECTED -> ext.liveGreen
                    TunnelPhase.CONNECTING, TunnelPhase.WAITING_LOCAL_MCP -> ext.infoCyan
                    TunnelPhase.RECONNECTING, TunnelPhase.WAITING_NETWORK -> ext.warningAmber
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val tunnelLabel = when (runtime.tunnelPhase) {
                    TunnelPhase.CONNECTED -> "已连接"
                    TunnelPhase.CONNECTING -> "连接中"
                    TunnelPhase.WAITING_NETWORK -> "等网络"
                    TunnelPhase.WAITING_LOCAL_MCP -> "探测中"
                    TunnelPhase.RECONNECTING -> "重试 ${runtime.tunnelNextRetrySeconds ?: 0}s"
                    TunnelPhase.NOT_CONFIGURED -> "仅本地"
                    TunnelPhase.STOPPED -> "已停止"
                }
                EndpointStatusRow(
                    icon = Icons.Filled.Hub,
                    label = "SSH 反向隧道",
                    value = if (config.isTunnelConfigured()) {
                        "${config.relayUser}@${config.relayHost}:${config.relayPort} · 远端:${config.remoteBindPort}"
                    } else {
                        "点击前往配置中转机与 SSH 密钥"
                    },
                    badgeText = tunnelLabel,
                    badgeColor = tunnelBadgeColor,
                    onClick = if (!config.isTunnelConfigured()) onOpenConfig else null
                )

                if (config.publicMcpUrl.isNotBlank()) {
                    Text(
                        text = "公网入口：${config.maskedPublicUrl()}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.infoCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                runtime.lastTunnelError?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = "隧道提示：$err",
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.warningAmber,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                runtime.lastServerError?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = "服务错误：$err",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            // 控制按钮区
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isRunning) {
                    Button(
                        onClick = onRestartService,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("status_restart_button")
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = "重启服务", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("一键重启")
                    }
                    OutlinedButton(
                        onClick = onStopService,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("status_stop_button")
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = "停止服务", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("停止")
                    }
                } else {
                    Button(
                        onClick = onStartService,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("status_start_button")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = "启动服务", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("启动服务")
                    }
                }

                FilledTonalButton(
                    onClick = onRunSelfTest,
                    enabled = selfTestState !is SelfTestState.Running,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("status_self_test_button")
                ) {
                    if (selfTestState is SelfTestState.Running) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Speed, contentDescription = "本地自检", modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text("自检")
                }
            }

            AnimatedVisibility(visible = selfTestState is SelfTestState.Success || selfTestState is SelfTestState.Failure) {
                when (selfTestState) {
                    is SelfTestState.Success -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = ext.liveGreenContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "本地自检通过（${selfTestState.latencyMs}ms）· 协议 ${selfTestState.protocolVersion} · ${selfTestState.toolCount} 个工具 · ${selfTestState.deviceModel}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = ext.liveGreen,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    is SelfTestState.Failure -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "自检失败：${selfTestState.reason}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun EndpointStatusRow(
    icon: ImageVector,
    label: String,
    value: String,
    badgeText: String,
    badgeColor: Color,
    onClick: (() -> Unit)? = null
) {
    val ext = DroidCtlThemeTokens.extended
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
        border = BorderStroke(1.dp, ext.subtleBorder),
        modifier = Modifier
            .fillMaxWidth()
            .let { mod -> if (onClick != null) mod.clickable(onClick = onClick) else mod }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = badgeColor,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = value,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StatusPill(text = badgeText, color = badgeColor)
        }
    }
}

@Composable
private fun StatusPill(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = color,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ReadinessTile(
    title: String,
    subtitle: String,
    granted: Boolean,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    urgentAlert: Boolean = false
) {
    val ext = DroidCtlThemeTokens.extended
    val statusColor = if (granted) ext.liveGreen else ext.warningAmber
    val containerColor = when {
        urgentAlert && !granted -> ext.warningAmberContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val borderColor = when {
        granted -> ext.liveGreen.copy(alpha = 0.3f)
        urgentAlert -> ext.warningAmber
        else -> ext.subtleBorder
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(if (urgentAlert && !granted) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .testTag(tag)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = statusColor,
                    modifier = Modifier.size(22.dp)
                )
                Icon(
                    imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                    contentDescription = if (granted) "已就绪" else "待授权",
                    tint = statusColor,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (urgentAlert && !granted) ext.warningAmber else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (urgentAlert && !granted) ext.warningAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
