package com.uvwt.agentdock.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.OfficialLinks
import com.uvwt.agentdock.update.AppUpdateService
import com.uvwt.agentdock.update.UpdateCheckState
import kotlinx.coroutines.launch

@Composable
internal fun AboutSection(
    snackbar: SnackbarHostState,
    updateService: AppUpdateService,
) {
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    var updateState by remember(updateService) {
        mutableStateOf(
            updateService.initialState(
                currentVersionCode = BuildConfig.VERSION_CODE,
                currentVersionName = BuildConfig.VERSION_NAME,
            ),
        )
    }

    suspend fun checkForUpdate(showFailure: Boolean) {
        updateState = UpdateCheckState.Checking
        val result = updateService.check(
            currentVersionCode = BuildConfig.VERSION_CODE,
            currentVersionName = BuildConfig.VERSION_NAME,
        )
        updateState = result
        if (showFailure && result is UpdateCheckState.Failed) {
            snackbar.showSnackbar(result.message)
        }
    }

    LaunchedEffect(updateService) {
        if (updateService.shouldCheckAutomatically()) {
            checkForUpdate(showFailure = false)
        }
    }

    val update = updatePresentation(updateState)

    GroupedSection(title = "关于") {
        GroupedRow(
            icon = Icons.Rounded.Info,
            title = "AgentDock",
            detail = "Android Runtime",
            status = BuildConfig.VERSION_NAME,
            statusTone = StatusTone.NEUTRAL,
            showStatusIndicator = false,
            showChevron = false,
        )
        GroupedDivider()
        GroupedRow(
            icon = Icons.Rounded.CheckCircle,
            title = "检查更新",
            detail = update.detail,
            status = update.status,
            statusTone = update.tone,
            showStatusIndicator = update.showIndicator,
            showChevron = false,
            onClick = when (updateState) {
                UpdateCheckState.Disabled,
                UpdateCheckState.Checking,
                -> null

                is UpdateCheckState.Available -> {
                    {
                        runCatching { uriHandler.openUri(OfficialLinks.ANDROID_DOWNLOAD_PAGE) }
                            .onFailure {
                                scope.launch { snackbar.showSnackbar("无法打开更新页面") }
                            }
                    }
                }

                else -> {
                    {
                        scope.launch { checkForUpdate(showFailure = true) }
                    }
                }
            },
        )
    }
}

private data class UpdatePresentation(
    val detail: String,
    val status: String,
    val tone: StatusTone,
    val showIndicator: Boolean,
)

private fun updatePresentation(state: UpdateCheckState): UpdatePresentation =
    when (state) {
        UpdateCheckState.Disabled -> UpdatePresentation(
            detail = "开发版本不检查正式更新",
            status = "开发版本",
            tone = StatusTone.NEUTRAL,
            showIndicator = false,
        )
        UpdateCheckState.Idle -> UpdatePresentation(
            detail = "检查是否有新的 AgentDock Android 版本",
            status = "检查",
            tone = StatusTone.NEUTRAL,
            showIndicator = false,
        )
        UpdateCheckState.Checking -> UpdatePresentation(
            detail = "正在读取官方发布信息",
            status = "检查中",
            tone = StatusTone.NEUTRAL,
            showIndicator = true,
        )
        is UpdateCheckState.Current -> UpdatePresentation(
            detail = "当前版本 ${state.versionName}",
            status = "已是最新",
            tone = StatusTone.SUCCESS,
            showIndicator = true,
        )
        is UpdateCheckState.Available -> UpdatePresentation(
            detail = "AgentDock ${state.versionName} 已发布",
            status = "查看更新 ↗",
            tone = StatusTone.WARNING,
            showIndicator = true,
        )
        is UpdateCheckState.Failed -> UpdatePresentation(
            detail = state.message,
            status = "重试",
            tone = StatusTone.WARNING,
            showIndicator = true,
        )
    }
