package com.uvwt.agentdock

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.uvwt.agentdock.bridge.AgentDockForegroundService
import com.uvwt.agentdock.bridge.normalizeNexusEndpoint
import com.uvwt.agentdock.pairing.PairingClient
import com.uvwt.agentdock.runtime.ConnectionPhase
import com.uvwt.agentdock.runtime.ConnectionStatus
import com.uvwt.agentdock.shizuku.ShizukuRuntime
import com.uvwt.agentdock.storage.DeviceIdentityStore
import com.uvwt.agentdock.storage.DeviceTokenStore
import com.uvwt.agentdock.ui.AgentDockScreen
import com.uvwt.agentdock.ui.AgentDockTheme
import com.uvwt.agentdock.update.AppUpdateService
import okhttp3.OkHttpClient

class MainActivity : ComponentActivity() {
    private lateinit var identity: DeviceIdentityStore
    private lateinit var tokens: DeviceTokenStore
    private lateinit var httpClient: OkHttpClient
    private lateinit var updateService: AppUpdateService

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        identity = DeviceIdentityStore(applicationContext)
        tokens = DeviceTokenStore(applicationContext)
        httpClient = OkHttpClient()
        updateService = AppUpdateService(applicationContext, httpClient)
        ShizukuRuntime.initialize()

        if (tokens.load() != null) {
            ConnectionStatus.update(ConnectionPhase.CONNECTING)
            AgentDockForegroundService.start(this)
        }

        setContent {
            AgentDockTheme {
                AgentDockScreen(
                    identity = identity,
                    initiallyPaired = tokens.load() != null,
                    updateService = updateService,
                    pair = ::pair,
                    unpair = ::unpair,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        ShizukuRuntime.refresh(retryUserService = true)
    }

    override fun onDestroy() {
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
        super.onDestroy()
    }

    private suspend fun pair(code: String, endpointInput: String): String {
        val resolvedEndpoint = normalizeNexusEndpoint(endpointInput)
        val result = PairingClient(resolvedEndpoint, httpClient).pair(
            code = code,
            deviceId = identity.deviceId,
            name = identity.deviceName,
        )
        identity.nexusEndpoint = resolvedEndpoint
        tokens.save(result.deviceToken)
        identity.nodeId = result.node.id
        ConnectionStatus.update(ConnectionPhase.CONNECTING)
        AgentDockForegroundService.start(this)
        return resolvedEndpoint
    }

    private fun unpair() {
        // 先清空本地凭据再停止前台服务，确保断开后不会按旧 Token 自动重连，同时保留服务器地址方便重新配对或切换。
        tokens.clear()
        identity.clearPairing()
        AgentDockForegroundService.stop(this)
        ConnectionStatus.update(ConnectionPhase.UNPAIRED, null)
    }
}
