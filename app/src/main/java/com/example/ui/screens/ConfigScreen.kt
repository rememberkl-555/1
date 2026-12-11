package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DroidCtlConfig
import com.example.data.GeneratedSshKeyPair
import com.example.data.SshKeyType
import com.example.ui.theme.DroidCtlThemeTokens
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun ConfigScreen(
    config: DroidCtlConfig,
    onSaveConfig: (DroidCtlConfig) -> Unit,
    onGenerateKey: (SshKeyType, (GeneratedSshKeyPair) -> Unit) -> Unit,
    onImportPrivateKey: (String, (GeneratedSshKeyPair) -> Unit, (String) -> Unit) -> Unit
) {
    val ext = DroidCtlThemeTokens.extended
    val clipboard = LocalClipboardManager.current

    var relayHost by rememberSaveable { mutableStateOf(config.relayHost) }
    var relayPort by rememberSaveable { mutableStateOf(config.relayPort.toString()) }
    var relayUser by rememberSaveable { mutableStateOf(config.relayUser) }
    var remoteBindPort by rememberSaveable { mutableStateOf(config.remoteBindPort.toString()) }
    var localMcpPort by rememberSaveable { mutableStateOf(config.localMcpPort.toString()) }
    var publicMcpUrl by rememberSaveable { mutableStateOf(config.publicMcpUrl) }
    var privateKeyPem by rememberSaveable { mutableStateOf(config.sshPrivateKeyPem) }
    var publicKeyOpenSsh by rememberSaveable { mutableStateOf(config.sshPublicKeyOpenSsh) }
    var fingerprint by rememberSaveable { mutableStateOf(config.sshKeyFingerprint) }
    var autoStartOnBoot by rememberSaveable { mutableStateOf(config.autoStartOnBoot) }
    var keepWakeLock by rememberSaveable { mutableStateOf(config.keepWakeLock) }
    var showImport by rememberSaveable { mutableStateOf(false) }
    var importPemInput by rememberSaveable { mutableStateOf("") }
    var feedback by rememberSaveable { mutableStateOf<String?>(null) }
    var errorMsg by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(config) {
        if (privateKeyPem.isEmpty() && config.sshPrivateKeyPem.isNotEmpty()) {
            privateKeyPem = config.sshPrivateKeyPem
            publicKeyOpenSsh = config.sshPublicKeyOpenSsh
            fingerprint = config.sshKeyFingerprint
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            ConfigCard(title = "中转机与本地 MCP 端点") {
                OutlinedTextField(
                    value = relayHost,
                    onValueChange = { relayHost = it },
                    label = { Text("中转机 SSH 主机 / IP") },
                    placeholder = { Text("例如 178.239.117.71") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("config_relay_host")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = relayUser,
                        onValueChange = { relayUser = it },
                        label = { Text("SSH 用户名") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("config_relay_user")
                    )
                    OutlinedTextField(
                        value = relayPort,
                        onValueChange = { relayPort = it.filter(Char::isDigit) },
                        label = { Text("SSH 端口") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("config_relay_port")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = remoteBindPort,
                        onValueChange = { remoteBindPort = it.filter(Char::isDigit) },
                        label = { Text("远端落点端口") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("config_remote_bind_port")
                    )
                    OutlinedTextField(
                        value = localMcpPort,
                        onValueChange = { localMcpPort = it.filter(Char::isDigit) },
                        label = { Text("本地 MCP 端口") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("config_local_mcp_port")
                    )
                }
                OutlinedTextField(
                    value = publicMcpUrl,
                    onValueChange = { publicMcpUrl = it },
                    label = { Text("公网 MCP 连接器 URL") },
                    placeholder = { Text("https://mcp.example.com/phone-<TOKEN>/mcp") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("config_public_url")
                )
            }
        }

        item {
            ConfigCard(title = "SSH 密钥库（Keystore AES-256-GCM 加密）") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            onGenerateKey(SshKeyType.ECDSA_256) { pair ->
                                privateKeyPem = pair.privateKeyPem
                                publicKeyOpenSsh = pair.publicKeyOpenSsh
                                fingerprint = pair.sha256Fingerprint
                                feedback = "已生成新的 ECDSA-256 密钥对。请保存配置并更新中转机 authorized_keys。"
                                errorMsg = null
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("config_gen_ecdsa")
                    ) {
                        Icon(Icons.Filled.VpnKey, contentDescription = "生成 ECDSA-256 密钥", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("生成 ECDSA")
                    }
                    OutlinedButton(
                        onClick = {
                            onGenerateKey(SshKeyType.RSA_4096) { pair ->
                                privateKeyPem = pair.privateKeyPem
                                publicKeyOpenSsh = pair.publicKeyOpenSsh
                                fingerprint = pair.sha256Fingerprint
                                feedback = "已生成新的 RSA-4096 密钥对。请保存配置并更新中转机 authorized_keys。"
                                errorMsg = null
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("config_gen_rsa")
                    ) {
                        Text("生成 RSA")
                    }
                    OutlinedButton(
                        onClick = { showImport = !showImport },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("config_toggle_import")
                    ) {
                        Icon(Icons.Filled.Key, contentDescription = "导入私钥", modifier = Modifier.size(18.dp))
                    }
                }

                if (showImport) {
                    OutlinedTextField(
                        value = importPemInput,
                        onValueChange = { importPemInput = it },
                        label = { Text("粘贴 OpenSSH / PEM 私钥") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            onImportPrivateKey(
                                importPemInput,
                                { pair ->
                                    privateKeyPem = pair.privateKeyPem
                                    publicKeyOpenSsh = pair.publicKeyOpenSsh
                                    fingerprint = pair.sha256Fingerprint
                                    importPemInput = ""
                                    showImport = false
                                    feedback = "私钥校验通过，请点击底部「加密保存并重启服务」。"
                                    errorMsg = null
                                },
                                { err -> errorMsg = err }
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                    ) {
                        Text("校验导入的私钥")
                    }
                }

                if (publicKeyOpenSsh.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ext.terminalSurface,
                        border = BorderStroke(1.dp, ext.subtleBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Lock, contentDescription = "已加密存储", tint = ext.liveGreen, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = fingerprint.ifBlank { "密钥已加密存储" },
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.liveGreen
                                )
                            }
                            Text(
                                text = publicKeyOpenSsh,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.terminalText,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            FilledTonalButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(publicKeyOpenSsh))
                                    feedback = "公钥已复制到剪贴板。"
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .testTag("config_copy_public_key")
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "复制公钥", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("复制公钥（写入 authorized_keys）")
                            }
                        }
                    }
                }
            }
        }

        item {
            ConfigCard(title = "后台保活与开机自启") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("手机重启后自动启动", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "监听 BOOT_COMPLETED 广播，并等待网络就绪后再建立 SSH 隧道。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoStartOnBoot,
                        onCheckedChange = { autoStartOnBoot = it },
                        modifier = Modifier.testTag("config_boot_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("持有 PARTIAL_WAKE_LOCK 唤醒锁", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "防止锁屏休眠后 CPU 挂起导致 20 秒 SSH 心跳中断。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = keepWakeLock,
                        onCheckedChange = { keepWakeLock = it },
                        modifier = Modifier.testTag("config_wakelock_switch")
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "国产厂商后台自启设置指引",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "• 小米 / 澎湃 OS：应用信息 -> 开启「自启动」，省电策略选「无限制」。\n" +
                                "• 华为 / 荣耀：设置 -> 电池 -> 应用启动管理 -> 改为「手动管理」（允许自启动、关联启动、后台活动）。\n" +
                                "• OPPO / 一加 / 真我：应用信息 -> 耗电管理 -> 允许完全后台行为与自启动。\n" +
                                "• vivo / iQOO：i 管家 -> 应用管理 -> 权限管理 -> 开启自启动与后台高耗电。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            val localCurl = "curl -sS -X POST http://127.0.0.1:${localMcpPort.ifBlank { "8767" }}/mcp " +
                "-H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' " +
                "-d '{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}'"

            ConfigCard(title = "接口验证命令（curl）") {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ext.terminalSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = localCurl,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = ext.terminalText,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(localCurl))
                            feedback = "已复制本地 curl 测试命令。"
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "复制本地 curl", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("复制本地命令")
                    }
                    if (publicMcpUrl.isNotBlank()) {
                        val pubCurl = "curl -sS -X POST ${publicMcpUrl.trim()} " +
                            "-H 'Content-Type: application/json' -H 'Accept: application/json, text/event-stream' " +
                            "-d '{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}'"
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(pubCurl))
                                feedback = "已复制公网 curl 测试命令。"
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                        ) {
                            Text("复制公网命令")
                        }
                    }
                }
            }
        }

        item {
            errorMsg?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            feedback?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = ext.liveGreen,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }

            Button(
                onClick = {
                    val parsedSshPort = relayPort.toIntOrNull()
                    val parsedRemote = remoteBindPort.toIntOrNull()
                    val parsedLocal = localMcpPort.toIntOrNull()
                    if (parsedSshPort == null || parsedSshPort !in 1..65535) {
                        errorMsg = "SSH 端口必须在 1 到 65535 之间。"
                        return@Button
                    }
                    if (parsedRemote == null || parsedRemote !in 1..65535) {
                        errorMsg = "远端落点端口必须在 1 到 65535 之间。"
                        return@Button
                    }
                    if (parsedLocal == null || parsedLocal !in 1024..65535) {
                        errorMsg = "本地 MCP 端口必须在 1024 到 65535 之间。"
                        return@Button
                    }
                    errorMsg = null
                    onSaveConfig(
                        config.copy(
                            relayHost = relayHost.trim(),
                            relayPort = parsedSshPort,
                            relayUser = relayUser.trim().ifEmpty { "root" },
                            remoteBindPort = parsedRemote,
                            localMcpPort = parsedLocal,
                            publicMcpUrl = publicMcpUrl.trim(),
                            sshPrivateKeyPem = privateKeyPem,
                            sshPublicKeyOpenSsh = publicKeyOpenSsh,
                            sshKeyFingerprint = fingerprint,
                            autoStartOnBoot = autoStartOnBoot,
                            keepWakeLock = keepWakeLock,
                            hasCompletedOnboarding = true
                        )
                    )
                    feedback = "配置已加密保存，服务正在重启。"
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("config_save_button")
            ) {
                Icon(Icons.Filled.Save, contentDescription = "保存配置", modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("加密保存并重启服务")
            }

            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Filled.Shield,
                    contentDescription = "本地隐私保护",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "不收集任何用户数据；私钥始终保存在本机 Android Keystore 加密存储中。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ConfigCard(
    title: String,
    content: @Composable () -> Unit
) {
    val ext = DroidCtlThemeTokens.extended
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ext.subtleBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            content()
        }
    }
}
