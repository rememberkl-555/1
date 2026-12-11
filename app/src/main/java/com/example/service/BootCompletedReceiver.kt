package com.example.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.SecureConfigStore
import com.example.logging.DroidCtlLogger

class BootCompletedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_LOCKED_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        // Credential-encrypted storage (filesDir + AndroidKeyStore) is unavailable during
        // LOCKED_BOOT_COMPLETED before the user unlocks the device; defer safely to BOOT_COMPLETED.
        val config = try {
            SecureConfigStore.getInstance(context).reload()
        } catch (_: IllegalStateException) {
            return
        } catch (_: Exception) {
            return
        }

        if (!config.autoStartOnBoot) return
        if (!config.hasCompletedOnboarding && !config.isTunnelConfigured()) return

        runCatching {
            DroidCtlLogger.getInstance(context).info("收到系统广播 $action，自动拉起 DroidCtl 后台服务")
            DroidCtlService.start(context)
        }
    }
}
