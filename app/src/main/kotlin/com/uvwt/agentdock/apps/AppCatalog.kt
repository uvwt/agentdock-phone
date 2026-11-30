package com.uvwt.agentdock.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.uvwt.agentdock.runtime.AppEntry
import com.uvwt.agentdock.runtime.AppListResult
import com.uvwt.agentdock.runtime.MAX_APP_LIST_ENTRIES
import com.uvwt.agentdock.runtime.isValidPackageName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 列出带 launcher 入口的已安装应用。只查询 MAIN/LAUNCHER intent，配合 Manifest `<queries>`
 * 声明即可满足 Android 11+ 包可见性，不需要 QUERY_ALL_PACKAGES 这类高敏感权限。
 */
internal class AppCatalog(private val context: Context) {
    suspend fun list(): AppListResult =
        withContext(Dispatchers.IO) {
            val packageManager = context.packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                packageManager.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                packageManager.queryIntentActivities(launcher, 0)
            }
            buildAppList(
                activities.mapNotNull { info ->
                    val activity = info.activityInfo ?: return@mapNotNull null
                    AppEntry(
                        packageName = activity.packageName,
                        label = info.loadLabel(packageManager).toString(),
                        system = activity.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                    )
                },
                ownPackage = context.packageName,
            )
        }
}

/**
 * 同一应用可能有多个 launcher 入口；按包名去重，按标签排序，并执行协议上限。
 * AgentDock 自身不列入：它不是远程操作目标，状态查询应走 device.status。
 */
internal fun buildAppList(candidates: List<AppEntry>, ownPackage: String): AppListResult {
    val unique = candidates
        .filter { it.packageName != ownPackage && isValidPackageName(it.packageName) }
        .distinctBy { it.packageName }
        .sortedWith(compareBy<AppEntry>({ it.label.lowercase() }, { it.packageName }))
    return AppListResult(
        apps = unique.take(MAX_APP_LIST_ENTRIES),
        truncated = unique.size > MAX_APP_LIST_ENTRIES,
    )
}
