package com.example.data

import org.json.JSONObject
import java.security.SecureRandom

data class DroidCtlConfig(
    val relayHost: String = "",
    val relayPort: Int = 22,
    val relayUser: String = "root",
    val remoteBindPort: Int = DEFAULT_REMOTE_BIND_PORT,
    val localMcpPort: Int = 8767,
    val publicMcpUrl: String = "",
    val authToken: String = "",
    val sshPrivateKeyPem: String = "",
    val sshPublicKeyOpenSsh: String = "",
    val sshKeyFingerprint: String = "",
    val autoStartOnBoot: Boolean = true,
    val keepWakeLock: Boolean = true,
    val hasCompletedOnboarding: Boolean = false
) {
    fun isTunnelConfigured(): Boolean =
        relayHost.isNotBlank() &&
            relayPort in 1..65535 &&
            relayUser.isNotBlank() &&
            isValidRemoteBindPort(remoteBindPort) &&
            sshPrivateKeyPem.isNotBlank()

    fun authMode(): String =
        if (authToken.isNotBlank()) "bearer" else "path_token_only"

    fun maskedPublicUrl(): String {
        val raw = publicMcpUrl.trim()
        if (raw.isEmpty()) return ""
        return raw.replace(Regex("(/phone-)([^/?#]+)")) { match ->
            val token = match.groupValues[2]
            val prefix = if (token.length >= 4) token.take(2) else ""
            "${match.groupValues[1]}${prefix}••••"
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("relayHost", relayHost)
        put("relayPort", relayPort)
        put("relayUser", relayUser)
        put("remoteBindPort", remoteBindPort)
        put("localMcpPort", localMcpPort)
        put("publicMcpUrl", publicMcpUrl)
        put("authToken", authToken)
        put("sshPrivateKeyPem", sshPrivateKeyPem)
        put("sshPublicKeyOpenSsh", sshPublicKeyOpenSsh)
        put("sshKeyFingerprint", sshKeyFingerprint)
        put("autoStartOnBoot", autoStartOnBoot)
        put("keepWakeLock", keepWakeLock)
        put("hasCompletedOnboarding", hasCompletedOnboarding)
    }

    /**
     * 导出配置迁移 JSON（用于换机/重装恢复）。
     * 安全红线：绝不包含 sshPrivateKeyPem，私钥仅在本机 Keystore 加密留存。
     */
    fun toExportJson(): JSONObject = JSONObject().apply {
        put("format", "droidctl-config-v1")
        put("relayHost", relayHost)
        put("relayPort", relayPort)
        put("relayUser", relayUser)
        put("remoteBindPort", remoteBindPort)
        put("localMcpPort", localMcpPort)
        put("publicMcpUrl", publicMcpUrl)
        put("authToken", authToken)
        put("sshPublicKeyOpenSsh", sshPublicKeyOpenSsh)
    }

    companion object {
        const val DEFAULT_REMOTE_BIND_PORT = 18765
        const val REMOTE_BIND_PORT_MIN = 18765
        const val REMOTE_BIND_PORT_MAX = 18799

        private val secureRandom = SecureRandom()

        fun isValidRemoteBindPort(port: Int): Boolean =
            port in REMOTE_BIND_PORT_MIN..REMOTE_BIND_PORT_MAX

        fun generateRandomAuthToken(byteLength: Int = 24): String {
            val bytes = ByteArray(byteLength)
            secureRandom.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun fromJson(json: JSONObject): DroidCtlConfig = DroidCtlConfig(
            relayHost = json.optString("relayHost", ""),
            relayPort = json.optInt("relayPort", 22).coerceIn(1, 65535),
            relayUser = json.optString("relayUser", "root"),
            remoteBindPort = json.optInt("remoteBindPort", DEFAULT_REMOTE_BIND_PORT)
                .coerceIn(REMOTE_BIND_PORT_MIN, REMOTE_BIND_PORT_MAX),
            localMcpPort = json.optInt("localMcpPort", 8767).coerceIn(1024, 65535),
            publicMcpUrl = json.optString("publicMcpUrl", ""),
            authToken = json.optString("authToken", ""),
            sshPrivateKeyPem = json.optString("sshPrivateKeyPem", ""),
            sshPublicKeyOpenSsh = json.optString("sshPublicKeyOpenSsh", ""),
            sshKeyFingerprint = json.optString("sshKeyFingerprint", ""),
            autoStartOnBoot = json.optBoolean("autoStartOnBoot", true),
            keepWakeLock = json.optBoolean("keepWakeLock", true),
            hasCompletedOnboarding = json.optBoolean("hasCompletedOnboarding", false)
        )

        /**
         * 校验并导入 JSON 配置。
         * 私钥不会从 JSON 导入；若导入的公钥与当前本机公钥不一致，会清空本机私钥并提示用户重新生成。
         */
        fun importFromJson(current: DroidCtlConfig, rawJson: String): DroidCtlConfig {
            val json = try {
                JSONObject(rawJson)
            } catch (e: Exception) {
                throw IllegalArgumentException("无法解析 JSON 文件：${e.message}")
            }

            val hasAnyKnownField = listOf(
                "relayHost", "relayPort", "relayUser", "remoteBindPort",
                "localMcpPort", "publicMcpUrl", "authToken", "sshPublicKeyOpenSsh"
            ).any { json.has(it) }
            if (!hasAnyKnownField) {
                throw IllegalArgumentException("JSON 中未包含有效的 DroidCtl 配置字段。")
            }

            val relayPort = json.optInt("relayPort", current.relayPort)
            if (relayPort !in 1..65535) {
                throw IllegalArgumentException("SSH 端口 $relayPort 超出有效范围（1-65535）。")
            }

            val remoteBindPort = json.optInt("remoteBindPort", current.remoteBindPort)
            if (!isValidRemoteBindPort(remoteBindPort)) {
                throw IllegalArgumentException(
                    "远端落点端口 $remoteBindPort 超出允许范围（$REMOTE_BIND_PORT_MIN-$REMOTE_BIND_PORT_MAX）。"
                )
            }

            val localMcpPort = json.optInt("localMcpPort", current.localMcpPort)
            if (localMcpPort !in 1024..65535) {
                throw IllegalArgumentException("本地 MCP 端口 $localMcpPort 超出有效范围（1024-65535）。")
            }

            val importedPubKey = json.optString("sshPublicKeyOpenSsh", "").trim()
            val keepLocalKey = importedPubKey.isNotEmpty() && importedPubKey == current.sshPublicKeyOpenSsh

            return current.copy(
                relayHost = json.optString("relayHost", current.relayHost).trim(),
                relayPort = relayPort,
                relayUser = json.optString("relayUser", current.relayUser).trim().ifEmpty { "root" },
                remoteBindPort = remoteBindPort,
                localMcpPort = localMcpPort,
                publicMcpUrl = json.optString("publicMcpUrl", current.publicMcpUrl).trim(),
                authToken = json.optString("authToken", "").trim(),
                sshPrivateKeyPem = if (keepLocalKey) current.sshPrivateKeyPem else "",
                sshPublicKeyOpenSsh = if (keepLocalKey) current.sshPublicKeyOpenSsh else importedPubKey,
                sshKeyFingerprint = if (keepLocalKey) current.sshKeyFingerprint else "",
                hasCompletedOnboarding = true
            )
        }
    }
}
