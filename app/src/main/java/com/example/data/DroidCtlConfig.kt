package com.example.data

import org.json.JSONObject

data class DroidCtlConfig(
    val relayHost: String = "",
    val relayPort: Int = 22,
    val relayUser: String = "root",
    val remoteBindPort: Int = 18765,
    val localMcpPort: Int = 8767,
    val publicMcpUrl: String = "",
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
            remoteBindPort in 1..65535 &&
            sshPrivateKeyPem.isNotBlank()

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
        put("sshPrivateKeyPem", sshPrivateKeyPem)
        put("sshPublicKeyOpenSsh", sshPublicKeyOpenSsh)
        put("sshKeyFingerprint", sshKeyFingerprint)
        put("autoStartOnBoot", autoStartOnBoot)
        put("keepWakeLock", keepWakeLock)
        put("hasCompletedOnboarding", hasCompletedOnboarding)
    }

    companion object {
        fun fromJson(json: JSONObject): DroidCtlConfig = DroidCtlConfig(
            relayHost = json.optString("relayHost", ""),
            relayPort = json.optInt("relayPort", 22).coerceIn(1, 65535),
            relayUser = json.optString("relayUser", "root"),
            remoteBindPort = json.optInt("remoteBindPort", 18765).coerceIn(1, 65535),
            localMcpPort = json.optInt("localMcpPort", 8767).coerceIn(1024, 65535),
            publicMcpUrl = json.optString("publicMcpUrl", ""),
            sshPrivateKeyPem = json.optString("sshPrivateKeyPem", ""),
            sshPublicKeyOpenSsh = json.optString("sshPublicKeyOpenSsh", ""),
            sshKeyFingerprint = json.optString("sshKeyFingerprint", ""),
            autoStartOnBoot = json.optBoolean("autoStartOnBoot", true),
            keepWakeLock = json.optBoolean("keepWakeLock", true),
            hasCompletedOnboarding = json.optBoolean("hasCompletedOnboarding", false)
        )
    }
}
