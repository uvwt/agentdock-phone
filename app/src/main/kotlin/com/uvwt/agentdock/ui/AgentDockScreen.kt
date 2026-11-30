package com.uvwt.agentdock.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.bridge.normalizeNexusEndpoint
import com.uvwt.agentdock.runtime.ConnectionPhase
import com.uvwt.agentdock.runtime.ConnectionStatus
import com.uvwt.agentdock.storage.DeviceIdentityStore
import com.uvwt.agentdock.update.AppUpdateService
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgentDockScreen(
    identity: DeviceIdentityStore,
    initiallyPaired: Boolean,
    updateService: AppUpdateService,
    pair: suspend (code: String, endpointInput: String) -> String,
    unpair: () -> Unit,
) {
    val connection by ConnectionStatus.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var paired by rememberSaveable { mutableStateOf(initiallyPaired) }
    var pairCode by rememberSaveable { mutableStateOf("") }
    var activeEndpoint by rememberSaveable { mutableStateOf(identity.nexusEndpoint) }
    var customEndpointInput by rememberSaveable {
        mutableStateOf(identity.customNexusEndpoint.orEmpty())
    }
    var pairing by remember { mutableStateOf(false) }
    var pairError by remember { mutableStateOf<String?>(null) }

    val endpointValidationError = remember(customEndpointInput) {
        if (customEndpointInput.isBlank()) {
            null
        } else {
            runCatching { normalizeNexusEndpoint(customEndpointInput) }
                .exceptionOrNull()
                ?.message
        }
    }

    LaunchedEffect(connection.phase) {
        if (connection.phase == ConnectionPhase.UNPAIRED) {
            paired = false
            activeEndpoint = identity.nexusEndpoint
            customEndpointInput = identity.customNexusEndpoint.orEmpty()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        AgentDockLogo(size = 30.dp)
                        Text(
                            text = "AgentDock",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                },
            )
        },
    ) { innerPadding ->
        if (paired) {
            DeviceHomeContent(
                modifier = Modifier.padding(innerPadding),
                identity = identity,
                currentEndpoint = activeEndpoint,
                connectionPhase = connection.phase,
                connectionDetail = connection.detail,
                snackbar = snackbar,
                updateService = updateService,
                onUnpair = {
                    unpair()
                    paired = false
                    pairCode = ""
                    pairError = null
                    activeEndpoint = identity.nexusEndpoint
                    customEndpointInput = identity.customNexusEndpoint.orEmpty()
                },
            )
        } else {
            PairingContent(
                modifier = Modifier.padding(innerPadding),
                deviceName = identity.deviceName,
                defaultEndpoint = BuildConfig.NEXUS_ENDPOINT,
                customEndpointInput = customEndpointInput,
                endpointError = endpointValidationError,
                pairCode = pairCode,
                pairing = pairing,
                error = pairError,
                onPairCodeChange = { value ->
                    pairCode = value.filter(Char::isDigit).take(6)
                    pairError = null
                },
                onCustomEndpointChange = { value ->
                    customEndpointInput = value
                    pairError = null
                },
                onResetEndpoint = {
                    identity.resetNexusEndpoint()
                    activeEndpoint = identity.nexusEndpoint
                    customEndpointInput = ""
                    pairError = null
                },
                onPair = {
                    pairing = true
                    pairError = null
                    scope.launch {
                        runCatching { pair(pairCode, customEndpointInput) }
                            .onSuccess { resolvedEndpoint ->
                                activeEndpoint = resolvedEndpoint
                                customEndpointInput = identity.customNexusEndpoint.orEmpty()
                                paired = true
                                pairCode = ""
                            }
                            .onFailure { failure ->
                                pairError = failure.message ?: "配对失败，请重试"
                            }
                        pairing = false
                    }
                },
            )
        }
    }
}
