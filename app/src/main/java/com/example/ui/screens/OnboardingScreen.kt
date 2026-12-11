package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Terminal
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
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
fun OnboardingScreen(
    initialConfig: DroidCtlConfig,
    onGenerateKey: (SshKeyType, (GeneratedSshKeyPair) -> Unit) -> Unit,
    onImportPrivateKey: (String, (GeneratedSshKeyPair) -> Unit, (String) -> Unit) -> Unit,
    onCompleteSetup: (DroidCtlConfig) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val ext = DroidCtlThemeTokens.extended
    val primaryGlow = MaterialTheme.colorScheme.primary
    val secondaryGlow = MaterialTheme.colorScheme.secondary

    var relayHost by rememberSaveable { mutableStateOf(initialConfig.relayHost) }
    var relayPort by rememberSaveable { mutableStateOf(initialConfig.relayPort.toString()) }
    var relayUser by rememberSaveable { mutableStateOf(initialConfig.relayUser) }
    var remoteBindPort by rememberSaveable { mutableStateOf(initialConfig.remoteBindPort.toString()) }
    var publicUrl by rememberSaveable { mutableStateOf(initialConfig.publicMcpUrl) }
    var privateKeyPem by rememberSaveable { mutableStateOf(initialConfig.sshPrivateKeyPem) }
    var publicKeyOpenSsh by rememberSaveable { mutableStateOf(initialConfig.sshPublicKeyOpenSsh) }
    var fingerprint by rememberSaveable { mutableStateOf(initialConfig.sshKeyFingerprint) }
    var showImportKey by rememberSaveable { mutableStateOf(false) }
    var importInput by rememberSaveable { mutableStateOf("") }
    var keyFeedback by rememberSaveable { mutableStateOf<String?>(null) }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(primaryGlow.copy(alpha = 0.14f), primaryGlow.copy(alpha = 0f)),
                        center = Offset(size.width * 0.15f, size.height * 0.08f),
                        radius = size.width * 0.85f
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(secondaryGlow.copy(alpha = 0.10f), secondaryGlow.copy(alpha = 0f)),
                        center = Offset(size.width * 0.9f, size.height * 0.35f),
                        radius = size.width * 0.7f
                    )
                )
            }
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 顶部品牌标题
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                ) {
                    Icon(
                        imageVector = Icons.Filled.Terminal,
                        contentDescription = "DroidCtl 图标",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(12.dp)
                            .size(28.dp)
                    )
                }
                Column {
                    Text(
                        text = "DroidCtl 初始配置",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Android 一体化 MCP 服务端 + SSH 反向隧道",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 步骤 1：SSH 中转机
            SetupSectionCard(
                stepNumber = "1",
                title = "SSH 中转服务器",
                subtitle = "反向隧道将中转机 127.0.0.1:<远端端口> 转发至本机 127.0.0.1:8767。"
            ) {
                OutlinedTextField(
                    value = relayHost,
                    onValueChange = { relayHost = it },
                    label = { Text("中转机 IP / 域名") },
                    placeholder = { Text("例如 203.0.113.13") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_relay_host")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = relayUser,
                        onValueChange = { relayUser = it },
                        label = { Text("SSH 用户名") },
                        placeholder = { Text("root") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1.2f)
                            .testTag("onboarding_relay_user")
                    )
                    OutlinedTextField(
                        value = relayPort,
                        onValueChange = { relayPort = it.filter(Char::isDigit) },
                        label = { Text("SSH 端口") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(0.9f)
                            .testTag("onboarding_relay_port")
                    )
                    OutlinedTextField(
                        value = remoteBindPort,
                        onValueChange = { remoteBindPort = it.filter(Char::isDigit) },
                        label = { Text("远端落点端口") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1.1f)
                            .testTag("onboarding_remote_bind_port")
                    )
                }
            }

            // 步骤 2：公网 MCP 入口
            SetupSectionCard(
                stepNumber = "2",
                title = "公网 MCP 入口地址",
                subtitle = "用于状态展示与生成 curl 测试命令，日志中会自动脱敏路径令牌。"
            ) {
                OutlinedTextField(
                    value = publicUrl,
                    onValueChange = { publicUrl = it },
                    label = { Text("公网 MCP URL") },
                    placeholder = { Text("https://mcp.example.com/phone-<TOKEN>/mcp") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("onboarding_public_url")
                )
            }

            // 步骤 3：本机 SSH 密钥对
            SetupSectionCard(
                stepNumber = "3",
                title = "本机 SSH 密钥对",
                subtitle = "私钥在手机本地生成并通过 Android Keystore AES-256-GCM 加密保存，绝不外传。"
            ) {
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
                                showImportKey = false
                                keyFeedback = "已在本机生成 ECDSA-256 密钥对，请复制公钥添加到中转机。"
                                errorMessage = null
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("onboarding_generate_ecdsa")
                    ) {
                        Icon(Icons.Filled.VpnKey, contentDescription = "生成 SSH 密钥", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("生成 SSH 密钥")
                    }
                    OutlinedButton(
                        onClick = { showImportKey = !showImportKey },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("onboarding_toggle_import_key")
                    ) {
                        Icon(Icons.Filled.Key, contentDescription = "导入私钥", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (showImportKey) "收起" else "导入")
                    }
                }

                if (showImportKey) {
                    OutlinedTextField(
                        value = importInput,
                        onValueChange = { importInput = it },
                        label = { Text("粘贴 OpenSSH / PEM 私钥") },
                        placeholder = { Text("-----BEGIN OPENSSH PRIVATE KEY-----") },
                        minLines = 4,
                        maxLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("onboarding_import_key_input")
                    )
                    Button(
                        onClick = {
                            onImportPrivateKey(
                                importInput,
                                { pair ->
                                    privateKeyPem = pair.privateKeyPem
                                    publicKeyOpenSsh = pair.publicKeyOpenSsh
                                    fingerprint = pair.sha256Fingerprint
                                    importInput = ""
                                    showImportKey = false
                                    keyFeedback = "私钥校验通过，将在保存后加密存储。"
                                    errorMessage = null
                                },
                                { err -> errorMessage = err }
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("onboarding_validate_import_key")
                    ) {
                        Text("校验并加密保存私钥")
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
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.Lock,
                                        contentDescription = "Keystore 加密保护",
                                        tint = ext.liveGreen,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "公钥（请添加到中转机 authorized_keys）",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ext.liveGreen
                                    )
                                }
                            }
                            Text(
                                text = publicKeyOpenSsh,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.terminalText,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (fingerprint.isNotBlank()) {
                                Text(
                                    text = fingerprint,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.terminalMuted
                                )
                            }
                            FilledTonalButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(publicKeyOpenSsh))
                                    keyFeedback = "公钥已复制到剪贴板。"
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .testTag("onboarding_copy_public_key")
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "复制公钥", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("复制公钥")
                            }
                        }
                    }
                }

                keyFeedback?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.liveGreen
                    )
                }
            }

            errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            // 主启动按钮
            Button(
                onClick = {
                    val parsedPort = relayPort.toIntOrNull()
                    val parsedRemote = remoteBindPort.toIntOrNull()
                    if (relayHost.isBlank()) {
                        errorMessage = "请输入中转机 IP 或域名，或选择下方「仅启动本地 MCP」。"
                        return@Button
                    }
                    if (parsedPort == null || parsedPort !in 1..65535) {
                        errorMessage = "SSH 端口必须在 1 到 65535 之间。"
                        return@Button
                    }
                    if (parsedRemote == null || !DroidCtlConfig.isValidRemoteBindPort(parsedRemote)) {
                        errorMessage = "远端落点端口必须在 ${DroidCtlConfig.REMOTE_BIND_PORT_MIN}-${DroidCtlConfig.REMOTE_BIND_PORT_MAX} 之间。"
                        return@Button
                    }
                    if (privateKeyPem.isBlank()) {
                        errorMessage = "请先生成 SSH 密钥对或导入已有私钥。"
                        return@Button
                    }
                    onCompleteSetup(
                        initialConfig.copy(
                            relayHost = relayHost.trim(),
                            relayPort = parsedPort,
                            relayUser = relayUser.trim().ifEmpty { "root" },
                            remoteBindPort = parsedRemote,
                            publicMcpUrl = publicUrl.trim(),
                            sshPrivateKeyPem = privateKeyPem,
                            sshPublicKeyOpenSsh = publicKeyOpenSsh,
                            sshKeyFingerprint = fingerprint,
                            hasCompletedOnboarding = true
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("onboarding_save_and_start")
            ) {
                Icon(Icons.Filled.RocketLaunch, contentDescription = "保存并启动", modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text("保存并启动 MCP 与隧道", style = MaterialTheme.typography.titleSmall)
            }

            TextButton(
                onClick = {
                    onCompleteSetup(
                        initialConfig.copy(
                            relayHost = relayHost.trim(),
                            relayPort = relayPort.toIntOrNull()?.coerceIn(1, 65535) ?: 22,
                            relayUser = relayUser.trim().ifEmpty { "root" },
                            remoteBindPort = remoteBindPort.toIntOrNull()
                                ?.coerceIn(DroidCtlConfig.REMOTE_BIND_PORT_MIN, DroidCtlConfig.REMOTE_BIND_PORT_MAX)
                                ?: DroidCtlConfig.DEFAULT_REMOTE_BIND_PORT,
                            publicMcpUrl = publicUrl.trim(),
                            sshPrivateKeyPem = privateKeyPem,
                            sshPublicKeyOpenSsh = publicKeyOpenSsh,
                            sshKeyFingerprint = fingerprint,
                            hasCompletedOnboarding = true
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("onboarding_start_local_only")
            ) {
                Text("仅启动本地 MCP（127.0.0.1:8767），稍后再配隧道")
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SetupSectionCard(
    stepNumber: String,
    title: String,
    subtitle: String,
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
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stepNumber,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            content()
        }
    }
}
