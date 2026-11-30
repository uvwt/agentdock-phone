package com.uvwt.agentdock.permissions

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

internal data class OemPermissionGuide(
    val detail: String,
    val target: OemPermissionTarget,
)

internal enum class OemPermissionTarget {
    XIAOMI_MIUI,
}

internal fun oemPermissionGuide(manufacturer: String): OemPermissionGuide? =
    when {
        manufacturer.equals("Xiaomi", ignoreCase = true) -> {
            OemPermissionGuide(
                detail = "当前系统需要额外允许后台控制；请确认「锁屏显示」「后台弹出界面」为「始终允许」",
                target = OemPermissionTarget.XIAOMI_MIUI,
            )
        }

        else -> null
    }

internal fun OemPermissionGuide.openSettings(context: Context) {
    val opened = when (target) {
        OemPermissionTarget.XIAOMI_MIUI -> {
            val intent = Intent("miui.intent.action.APP_PERM_EDITOR")
                .setPackage("com.miui.securitycenter")
                .putExtra("extra_pkgname", context.packageName)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }.isSuccess
        }
    }
    if (opened) return

    context.startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}
