package com.uvwt.agentdock.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.OfficialLinks
import com.uvwt.agentdock.bridge.isOfficialNexusEndpoint
import com.uvwt.agentdock.bridge.nexusDevicesManagementUrl
import com.uvwt.agentdock.bridge.nexusEndpointDisplayLabel
import com.uvwt.agentdock.bridge.normalizeNexusEndpoint

@Composable
internal fun PairingContent(
    modifier: Modifier,
    deviceName: String,
    defaultEndpoint: String,
    customEndpointInput: String,
    endpointError: String?,
    pairCode: String,
    pairing: Boolean,
    error: String?,
    onPairCodeChange: (String) -> Unit,
    onCustomEndpointChange: (String) -> Unit,
    onResetEndpoint: () -> Unit,
    onPair: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    var serverSectionExpanded by rememberSaveable { mutableStateOf(false) }

    val resolvedEndpoint = runCatching {
        normalizeNexusEndpoint(customEndpointInput, defaultEndpoint = defaultEndpoint)
    }.getOrNull()
    val usingCustomServer = customEndpointInput.isNotBlank() &&
        resolvedEndpoint != null &&
        !isOfficialNexusEndpoint(resolvedEndpoint)
    val serverSummary = when {
        customEndpointInput.isBlank() -> "默认连接 ${nexusEndpointDisplayLabel(defaultEndpoint)}"
        endpointError != null -> "自定义地址待修正"
        resolvedEndpoint != null -> "当前目标：${nexusEndpointDisplayLabel(resolvedEndpoint)}"
        else -> customEndpointInput.trim()
    }
    val devicesUrl = runCatching {
        nexusDevicesManagementUrl(
            normalizeNexusEndpoint(customEndpointInput, defaultEndpoint = defaultEndpoint),
        )
    }.getOrElse { OfficialLinks.NEXUSDOCK_DEVICES }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = AgentDockSpacing.lg,
            bottom = AgentDockSpacing.xl,
        ),
        verticalArrangement = Arrangement.spacedBy(AgentDockSpacing.lg),
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = AgentDockSpacing.sm),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AgentDockSpacing.sm),
            ) {
                AgentDockLogo(size = 76.dp)
                Text(
                    text = "连接这台 Android 设备",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 24.sp),
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = "在 NexusDock 获取 6 位配对码，连接后即可按需授权设备能力。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                ),
            ) {
                Column(
                    modifier = Modifier.padding(AgentDockSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(AgentDockSpacing.md),
                ) {
                    OutlinedTextField(
                        value = pairCode,
                        onValueChange = onPairCodeChange,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("6 位配对码") },
                        supportingText = {
                            val customServerEndpoint = resolvedEndpoint?.takeIf { usingCustomServer }
                            val targetNote = if (customServerEndpoint != null) {
                                " · 自托管：${nexusEndpointDisplayLabel(customServerEndpoint)}"
                            } else {
                                ""
                            }
                            Text("当前设备：$deviceName$targetNote")
                        },
                        singleLine = true,
                        enabled = !pairing,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = TextStyle(
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Medium,
                            letterSpacing = 5.sp,
                            textAlign = TextAlign.Center,
                        ),
                    )

                    Button(
                        onClick = onPair,
                        enabled = pairCode.length == 6 && !pairing && endpointError == null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                    ) {
                        if (pairing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Text("连接 NexusDock")
                        }
                    }

                    error?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        }

        item {
            // 默认收起自托管配置，官方 SaaS 用户无需额外操作；需要连接自托管 NexusDock 时按需展开。
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                ),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !pairing) {
                                serverSectionExpanded = !serverSectionExpanded
                            }
                            .padding(
                                horizontal = AgentDockSpacing.md,
                                vertical = AgentDockSpacing.sm,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AgentDockSpacing.sm),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "使用自托管服务器",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text(
                                text = serverSummary,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (endpointError != null) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        Icon(
                            imageVector = if (serverSectionExpanded) {
                                Icons.Rounded.KeyboardArrowUp
                            } else {
                                Icons.Rounded.KeyboardArrowDown
                            },
                            contentDescription = if (serverSectionExpanded) "收起服务器设置" else "展开服务器设置",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    AnimatedVisibility(visible = serverSectionExpanded) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            GroupedDivider()
                            Column(
                                modifier = Modifier.padding(AgentDockSpacing.md),
                                verticalArrangement = Arrangement.spacedBy(AgentDockSpacing.sm),
                            ) {
                                OutlinedTextField(
                                    value = customEndpointInput,
                                    onValueChange = onCustomEndpointChange,
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("服务器地址") },
                                    placeholder = { Text("https://selfhosted.nexusdock.co") },
                                    isError = endpointError != null,
                                    supportingText = {
                                        Text(
                                            text = endpointError ?: if (BuildConfig.DEBUG) {
                                                "留空使用默认服务；开发构建支持本机或局域网 http:// 地址"
                                            } else {
                                                "留空默认连接官方云端；仅支持 https:// 源地址，不能包含路径"
                                            },
                                        )
                                    },
                                    singleLine = true,
                                    enabled = !pairing,
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                    ),
                                )

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                ) {
                                    TextButton(
                                        onClick = onResetEndpoint,
                                        enabled = customEndpointInput.isNotBlank() && !pairing,
                                    ) {
                                        Text("恢复默认官方服务")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            GroupedSection(
                title = "如何获取配对码",
                detail = "配对只需要一次，完成后 AgentDock 会自动连接。",
            ) {
                PairingStep(
                    number = "1",
                    title = "打开 NexusDock",
                    detail = if (usingCustomServer) {
                        "打开自托管控制台并进入设备页面添加设备"
                    } else {
                        "进入“设备”并选择添加设备"
                    },
                    actionLabel = "前往 ↗",
                    onClick = {
                        runCatching { uriHandler.openUri(devicesUrl) }
                    },
                )
                GroupedDivider()
                PairingStep("2", "获取配对码", "复制页面显示的 6 位数字")
                GroupedDivider()
                PairingStep("3", "连接设备", "输入上方配对码并完成连接")
            }
        }
    }
}

@Composable
private fun PairingStep(
    number: String,
    title: String,
    detail: String,
    actionLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
            )
            .padding(horizontal = AgentDockSpacing.md, vertical = AgentDockSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AgentDockSpacing.sm),
    ) {
        Surface(
            modifier = Modifier.size(32.dp),
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = number,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        actionLabel?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
