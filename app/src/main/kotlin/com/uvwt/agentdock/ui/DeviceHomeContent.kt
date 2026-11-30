package com.uvwt.agentdock.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uvwt.agentdock.OfficialLinks
import com.uvwt.agentdock.bridge.isOfficialNexusEndpoint
import com.uvwt.agentdock.bridge.nexusDevicesManagementUrl
import com.uvwt.agentdock.bridge.nexusEndpointDisplayLabel
import com.uvwt.agentdock.permissions.oemPermissionGuide
import com.uvwt.agentdock.permissions.openSettings
import com.uvwt.agentdock.runtime.ConnectionPhase
import com.uvwt.agentdock.runtime.RuntimeCapabilityStatus
import com.uvwt.agentdock.shizuku.ShizukuRuntime
import com.uvwt.agentdock.shizuku.ShizukuState
import com.uvwt.agentdock.storage.DeviceIdentityStore
import com.uvwt.agentdock.update.AppUpdateService
import kotlinx.coroutines.launch

@Composable
internal fun DeviceHomeContent(
    modifier: Modifier,
    identity: DeviceIdentityStore,
    currentEndpoint: String,
    connectionPhase: ConnectionPhase,
    connectionDetail: String?,
    snackbar: SnackbarHostState,
    updateService: AppUpdateService,
    onUnpair: () -> Unit,
) {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val shizuku by ShizukuRuntime.state.collectAsStateWithLifecycle()
    val runtimeCapabilities by RuntimeCapabilityStatus.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var showUnpairDialog by remember { mutableStateOf(false) }
    val oemPermission = remember { oemPermissionGuide(Build.MANUFACTURER) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        refresh += 1
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                ShizukuRuntime.refresh(retryUserService = true)
                refresh += 1
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Accessibility / Notification Listener 由 Runtime StateFlow 实时驱动；
    // refresh 只负责从系统设置返回后重新读取普通 Android 权限状态。
    val appNotificationsEnabled = remember(refresh) {
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
    }
    val batteryOptimizationIgnored = remember(refresh) {
        context.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(context.packageName)
            ?: false
    }
    val officialEndpoint = remember(currentEndpoint) {
        isOfficialNexusEndpoint(currentEndpoint)
    }
    val serverLabel = remember(currentEndpoint) {
        nexusEndpointDisplayLabel(currentEndpoint)
    }
    val devicesManagementUrl = remember(currentEndpoint) {
        runCatching { nexusDevicesManagementUrl(currentEndpoint) }
            .getOrElse { OfficialLinks.NEXUSDOCK_DEVICES }
    }
    val connection = connectionPresentation(connectionPhase, serverLabel)

    if (showUnpairDialog) {
        AlertDialog(
            onDismissRequest = { showUnpairDialog = false },
            title = { Text("退出当前配对？") },
            text = {
                Text(
                    "退出后会断开连接并清除本机凭据，回到配对页后可重新配对或切换服务器。" +
                        "如需在同一服务器重新配对，请先在 NexusDock 删除旧设备。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnpairDialog = false
                        onUnpair()
                    },
                ) {
                    Text("退出配对")
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnpairDialog = false }) {
                    Text("取消")
                }
            },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = AgentDockSpacing.sm,
            bottom = AgentDockSpacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(AgentDockSpacing.lg),
    ) {
        item {
            DeviceOverview(
                deviceName = identity.deviceName,
                serverLabel = serverLabel,
                status = connection.label,
                tone = connection.tone,
                detail = connectionDetail ?: connection.detail,
            )
        }

        item {
            GroupedSection(
                title = "设备能力",
                detail = "按需开启。未授权的能力不会开放给远程 AI。",
            ) {
                GroupedRow(
                    icon = Icons.Rounded.Phone,
                    title = "设备控制",
                    detail = "读取当前界面，并执行点击、输入、滑动和截图",
                    status = if (runtimeCapabilities.accessibilityEnabled) "已开启" else "未开启",
                    statusTone = if (runtimeCapabilities.accessibilityEnabled) {
                        StatusTone.SUCCESS
                    } else {
                        StatusTone.NEUTRAL
                    },
                    onClick = {
                        openSystemSettings(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                )
                GroupedDivider()
                GroupedRow(
                    icon = Icons.Rounded.Notifications,
                    title = "通知访问",
                    detail = "读取当前通知，并等待新的系统通知",
                    status = if (runtimeCapabilities.notificationAccessEnabled) "已开启" else "未开启",
                    statusTone = if (runtimeCapabilities.notificationAccessEnabled) {
                        StatusTone.SUCCESS
                    } else {
                        StatusTone.NEUTRAL
                    },
                    onClick = {
                        openSystemSettings(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                )
                GroupedDivider()
                GroupedRow(
                    icon = Icons.Rounded.Build,
                    title = "Shizuku 增强",
                    detail = shizukuDescription(shizuku.state),
                    status = shizukuStatus(shizuku.state),
                    statusTone = if (shizuku.state == ShizukuState.READY) {
                        StatusTone.SUCCESS
                    } else {
                        StatusTone.NEUTRAL
                    },
                    onClick = if (shizuku.state == ShizukuState.READY) {
                        null
                    } else {
                        {
                            val message = ShizukuRuntime.requestPermission()
                            ShizukuRuntime.refresh(retryUserService = true)
                            if (!message.isNullOrBlank()) {
                                scope.launch { snackbar.showSnackbar(message) }
                            }
                        }
                    },
                )
            }
        }

        item {
            GroupedSection(title = "运行") {
                GroupedRow(
                    icon = Icons.Rounded.Notifications,
                    title = "连接通知",
                    detail = "显示 AgentDock 后台连接状态",
                    status = if (appNotificationsEnabled) "已允许" else "未允许",
                    statusTone = if (appNotificationsEnabled) StatusTone.SUCCESS else StatusTone.WARNING,
                    onClick = {
                        if (
                            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !appNotificationsEnabled
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            openSystemSettings(
                                context,
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                            )
                        }
                    },
                )
                GroupedDivider()
                GroupedRow(
                    icon = Icons.Rounded.Settings,
                    title = "后台运行",
                    detail = "减少系统电池优化导致的后台断连",
                    status = if (batteryOptimizationIgnored) "不受限制" else "系统管理",
                    statusTone = if (batteryOptimizationIgnored) {
                        StatusTone.SUCCESS
                    } else {
                        StatusTone.NEUTRAL
                    },
                    onClick = {
                        openSystemSettings(
                            context,
                            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                        )
                    },
                )
                if (oemPermission != null) {
                    GroupedDivider()
                    GroupedRow(
                        icon = Icons.Rounded.Lock,
                        title = "应用权限",
                        detail = "允许锁屏显示和后台弹出界面",
                        status = "需确认",
                        statusTone = StatusTone.WARNING,
                        onClick = { oemPermission.openSettings(context) },
                    )
                }
            }
        }

        item {
            GroupedSection(title = "NexusDock") {
                GroupedRow(
                    icon = Icons.Rounded.Info,
                    title = "当前服务器",
                    detail = if (officialEndpoint) {
                        "$serverLabel · $currentEndpoint"
                    } else {
                        currentEndpoint
                    },
                    status = if (officialEndpoint) "官方云端" else "自托管",
                    statusTone = if (officialEndpoint) StatusTone.SUCCESS else StatusTone.NEUTRAL,
                    showStatusIndicator = false,
                    showChevron = false,
                )
                GroupedDivider()
                GroupedRow(
                    icon = Icons.Rounded.Lock,
                    title = "管理设备",
                    detail = if (officialEndpoint) {
                        "查看设备、配对与连接状态"
                    } else {
                        "打开自托管 NexusDock 控制台"
                    },
                    status = "前往 ↗",
                    statusTone = StatusTone.NEUTRAL,
                    showStatusIndicator = false,
                    showChevron = false,
                    onClick = {
                        runCatching { uriHandler.openUri(devicesManagementUrl) }
                            .onFailure {
                                scope.launch { snackbar.showSnackbar("无法打开 NexusDock") }
                            }
                    },
                )
                GroupedDivider()
                GroupedRow(
                    icon = Icons.Rounded.Close,
                    title = "退出配对",
                    detail = "清除本机连接凭据，重新配对或切换服务器",
                    status = "断开",
                    statusTone = StatusTone.WARNING,
                    showStatusIndicator = false,
                    showChevron = false,
                    onClick = { showUnpairDialog = true },
                )
            }
        }

        item {
            AboutSection(
                snackbar = snackbar,
                updateService = updateService,
            )
        }
    }
}

@Composable
private fun DeviceOverview(
    deviceName: String,
    serverLabel: String,
    status: String,
    tone: StatusTone,
    detail: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.38f),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(AgentDockSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AgentDockSpacing.sm),
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (tone == StatusTone.SUCCESS) {
                            statusColor(StatusTone.SUCCESS)
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = deviceName,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = serverLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            StatusLabel(status, tone)
        }
    }
}

private data class ConnectionPresentation(
    val label: String,
    val detail: String,
    val tone: StatusTone,
)

private fun connectionPresentation(
    phase: ConnectionPhase,
    serverLabel: String,
): ConnectionPresentation =
    when (phase) {
        ConnectionPhase.ONLINE -> ConnectionPresentation(
            label = "已连接",
            detail = "已连接至 $serverLabel，可以接收远程操作",
            tone = StatusTone.SUCCESS,
        )
        ConnectionPhase.CONNECTING -> ConnectionPresentation(
            label = "连接中",
            detail = "正在连接 $serverLabel",
            tone = StatusTone.NEUTRAL,
        )
        ConnectionPhase.DISCONNECTED -> ConnectionPresentation(
            label = "已断开",
            detail = "AgentDock 会自动尝试重新连接",
            tone = StatusTone.WARNING,
        )
        ConnectionPhase.UNPAIRED -> ConnectionPresentation(
            label = "未配对",
            detail = "需要重新完成设备配对",
            tone = StatusTone.WARNING,
        )
    }

private fun shizukuStatus(state: ShizukuState): String =
    when (state) {
        ShizukuState.READY -> "已就绪"
        ShizukuState.PERMISSION_REQUIRED -> "待授权"
        ShizukuState.PERMISSION_DENIED -> "已拒绝"
        ShizukuState.CONNECTING -> "连接中"
        ShizukuState.USER_SERVICE_UNAVAILABLE -> "不可用"
        ShizukuState.UNSUPPORTED_MODE -> "不支持"
        ShizukuState.UNAVAILABLE -> "未运行"
    }

private fun shizukuDescription(state: ShizukuState): String =
    when (state) {
        ShizukuState.UNAVAILABLE -> "可选增强；支持 Shizuku ADB / root 模式"
        ShizukuState.PERMISSION_REQUIRED -> "Shizuku 已运行，需要授权 AgentDock"
        ShizukuState.PERMISSION_DENIED -> "授权已拒绝，可在 Shizuku 中重新允许"
        ShizukuState.UNSUPPORTED_MODE -> "Shizuku 身份不可用，仅支持 ADB / root 模式"
        ShizukuState.CONNECTING -> "已授权，正在连接增强服务"
        ShizukuState.USER_SERVICE_UNAVAILABLE -> "已授权，但增强服务暂不可用"
        ShizukuState.READY -> "Shell 增强已就绪，权限随 Shizuku 启动模式"
    }

private fun openSystemSettings(
    context: Context,
    intent: Intent,
) {
    // 设置入口由 Android 自己呈现；如果 OEM 删除了对应 Activity，保持当前页面可用而不是崩溃。
    runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
