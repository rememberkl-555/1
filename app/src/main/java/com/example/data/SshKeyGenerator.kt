package com.example.data

import com.jcraft.jsch.JSch
import com.jcraft.jsch.KeyPair
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

enum class SshKeyType(val label: String, val jschType: Int, val keySize: Int) {
    ECDSA_256("ECDSA-256（推荐）", KeyPair.ECDSA, 256),
    RSA_4096("RSA 4096 位", KeyPair.RSA, 4096)
}

data class GeneratedSshKeyPair(
    val privateKeyPem: String,
    val publicKeyOpenSsh: String,
    val sha256Fingerprint: String,
    val keyTypeLabel: String
)

object SshKeyGenerator {

    fun generate(
        type: SshKeyType = SshKeyType.ECDSA_256,
        comment: String = "droidctl@android"
    ): GeneratedSshKeyPair {
        val jsch = JSch()
        val keyPair = KeyPair.genKeyPair(jsch, type.jschType, type.keySize)
        return try {
            extractPair(keyPair, comment, type.label)
        } finally {
            keyPair.dispose()
        }
    }

    fun inspectPrivateKey(
        privateKeyPem: String,
        comment: String = "droidctl@android"
    ): GeneratedSshKeyPair {
        val trimmed = privateKeyPem.trim()
        require(trimmed.isNotEmpty()) { "私钥内容不能为空" }
        val jsch = JSch()
        val keyPair = KeyPair.load(jsch, trimmed.toByteArray(StandardCharsets.UTF_8), null)
        return try {
            require(!keyPair.isEncrypted) {
                "无人值守自动重连暂不支持带口令加密的私钥，请使用无口令私钥。"
            }
            val typeName = when (keyPair.keyType) {
                KeyPair.ED25519 -> "Ed25519"
                KeyPair.RSA -> "RSA"
                KeyPair.ECDSA -> "ECDSA"
                else -> "SSH 密钥"
            }
            val pubOut = ByteArrayOutputStream()
            keyPair.writePublicKey(pubOut, comment)
            val publicKeyLine = pubOut.toString(StandardCharsets.UTF_8.name()).trim()
            val fingerprint = computeSha256Fingerprint(keyPair.publicKeyBlob)
            GeneratedSshKeyPair(
                privateKeyPem = trimmed,
                publicKeyOpenSsh = publicKeyLine,
                sha256Fingerprint = fingerprint,
                keyTypeLabel = typeName
            )
        } finally {
            keyPair.dispose()
        }
    }

    private fun extractPair(
        keyPair: KeyPair,
        comment: String,
        label: String
    ): GeneratedSshKeyPair {
        val privOut = ByteArrayOutputStream()
        val pubOut = ByteArrayOutputStream()
        keyPair.writePrivateKey(privOut)
        keyPair.writePublicKey(pubOut, comment)
        val privateKeyPem = privOut.toString(StandardCharsets.UTF_8.name()).trim()
        val publicKeyLine = pubOut.toString(StandardCharsets.UTF_8.name()).trim()
        val fingerprint = computeSha256Fingerprint(keyPair.publicKeyBlob)
        return GeneratedSshKeyPair(
            privateKeyPem = privateKeyPem,
            publicKeyOpenSsh = publicKeyLine,
            sha256Fingerprint = fingerprint,
            keyTypeLabel = label
        )
    }

    private fun computeSha256Fingerprint(publicKeyBlob: ByteArray?): String {
        if (publicKeyBlob == null || publicKeyBlob.isEmpty()) return "SHA256:unknown"
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBlob)
        val encoded = Base64.getEncoder().withoutPadding().encodeToString(digest)
        return "SHA256:$encoded"
    }
}
