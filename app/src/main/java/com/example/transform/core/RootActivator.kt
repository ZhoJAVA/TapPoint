package com.example.transform.core

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import com.example.transform.click.AutoClickAccessibilityService

/**
 * One-tap activation for rooted devices. Uses one su session to enable this app's
 * accessibility service (preserving all other enabled services), allow overlays,
 * and grant the notification permission where applicable.
 */
object RootActivator {

    data class Result(
        val rootAvailable: Boolean,
        val accessibilityEnabled: Boolean,
        val overlayGranted: Boolean,
        val message: String,
    ) {
        val success: Boolean
            get() = rootAvailable && accessibilityEnabled && overlayGranted
    }

    private data class SuOutput(val exitCode: Int, val output: String)

    fun activate(context: Context): Result {
        val app = context.applicationContext
        val component = ComponentName(app, AutoClickAccessibilityService::class.java)
        val packageName = app.packageName

        val existing = Settings.Secure.getString(
            app.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: ""
        val entries = existing.split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toMutableList()
        if (entries.none { ComponentName.unflattenFromString(it) == component }) {
            entries.add(component.flattenToString())
        }
        val servicesValue = entries.joinToString(":")

        val coreCommands = listOf(
            "settings put secure enabled_accessibility_services ${shellQuote(servicesValue)}",
            "settings put secure accessibility_enabled 1",
            "appops set ${shellQuote(packageName)} SYSTEM_ALERT_WINDOW allow",
        )
        val script = buildString {
            append(coreCommands.joinToString(" && "))
            if (Build.VERSION.SDK_INT >= 33) {
                append(" && (pm grant ")
                append(shellQuote(packageName))
                append(" android.permission.POST_NOTIFICATIONS || true)")
            }
        }

        val su = runSu(script)
        if (su == null) {
            return Result(
                rootAvailable = false,
                accessibilityEnabled = PermissionUtils.isAccessibilityEnabled(app),
                overlayGranted = PermissionUtils.canDrawOverlays(app),
                message = "未获取到 Root 权限：su 不可用或已被拒绝",
            )
        }

        // Let SettingsProvider/accessibility manager apply the changes before checking.
        try {
            Thread.sleep(350)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        val accessibility = PermissionUtils.isAccessibilityEnabled(app)
        val overlay = PermissionUtils.canDrawOverlays(app)

        val message = when {
            su.exitCode != 0 -> {
                val tail = su.output.lineSequence().lastOrNull { it.isNotBlank() }?.take(120)
                if (tail.isNullOrBlank()) "Root 命令执行失败" else "Root 命令执行失败：$tail"
            }
            accessibility && overlay -> "Root 激活成功：悬浮窗与无障碍服务已开启"
            accessibility -> "Root 已开启无障碍服务；悬浮窗权限仍需手动确认（小米/Redmi 可在应用信息的权限管理中开启「显示悬浮窗」）"
            !accessibility -> "Root 命令已执行，但无障碍服务尚未生效，请稍后重试或手动开启"
            else -> "Root 命令已执行，但权限校验未全部通过，请手动确认剩余权限"
        }
        return Result(
            rootAvailable = true,
            accessibilityEnabled = accessibility,
            overlayGranted = overlay,
            message = message,
        )
    }

    private fun runSu(script: String): SuOutput? {
        return try {
            val process = ProcessBuilder("su", "-c", script)
                .redirectErrorStream(true)
                .start()
            process.outputStream.close()
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val exitCode = process.waitFor()
            SuOutput(exitCode, output.trim())
        } catch (_: Exception) {
            null
        }
    }

    private fun shellQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"
}
