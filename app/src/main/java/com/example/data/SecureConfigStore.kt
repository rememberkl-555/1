package com.example.data

import android.content.Context
import com.example.logging.DroidCtlLogger
import com.example.service.DroidCtlRuntimeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

class SecureConfigStore(
    private val storageFile: File,
    private val cipher: KeyCipher
) {
    private val lock = Any()
    private val _config = MutableStateFlow(loadInternal().also(::syncRuntimeConfig))
    val config: StateFlow<DroidCtlConfig> = _config.asStateFlow()

    fun current(): DroidCtlConfig = _config.value

    fun save(newConfig: DroidCtlConfig) {
        synchronized(lock) {
            storageFile.parentFile?.mkdirs()
            val plaintext = newConfig.toJson().toString().toByteArray(StandardCharsets.UTF_8)
            val encrypted = cipher.encrypt(plaintext)
            val tmpFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmpFile.writeBytes(encrypted)
            if (!tmpFile.renameTo(storageFile)) {
                storageFile.writeBytes(encrypted)
                tmpFile.delete()
            }
            _config.value = newConfig
            syncRuntimeConfig(newConfig)
        }
    }

    fun reload(): DroidCtlConfig {
        val loaded = loadInternal()
        _config.value = loaded
        syncRuntimeConfig(loaded)
        return loaded
    }

    private fun syncRuntimeConfig(cfg: DroidCtlConfig) {
        DroidCtlRuntimeState.updateCurrentConfig(cfg)
        DroidCtlLogger.setSensitiveAuthToken(cfg.authToken)
    }

    private fun loadInternal(): DroidCtlConfig {
        synchronized(lock) {
            if (!storageFile.exists() || storageFile.length() == 0L) {
                return DroidCtlConfig()
            }
            return try {
                val decrypted = cipher.decrypt(storageFile.readBytes())
                val json = JSONObject(String(decrypted, StandardCharsets.UTF_8))
                DroidCtlConfig.fromJson(json)
            } catch (_: Exception) {
                DroidCtlConfig()
            }
        }
    }

    companion object {
        private const val CONFIG_FILE_NAME = "droidctl_config.enc"

        @Volatile
        private var instance: SecureConfigStore? = null

        fun getInstance(context: Context): SecureConfigStore {
            return instance ?: synchronized(this) {
                instance ?: SecureConfigStore(
                    storageFile = File(context.applicationContext.filesDir, CONFIG_FILE_NAME),
                    cipher = AndroidKeyStoreCipher()
                ).also { instance = it }
            }
        }
    }
}
