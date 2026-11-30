package com.uvwt.agentdock.bridge

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.uvwt.agentdock.MainActivity
import com.uvwt.agentdock.R
import com.uvwt.agentdock.runtime.ConnectionPhase
import com.uvwt.agentdock.runtime.ConnectionStatus
import com.uvwt.agentdock.runtime.DeviceStatusReader
import com.uvwt.agentdock.runtime.PhoneToolCatalog
import com.uvwt.agentdock.shizuku.ShizukuRuntime
import com.uvwt.agentdock.storage.DeviceIdentityStore
import com.uvwt.agentdock.storage.DeviceTokenStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

internal class AgentDockForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private lateinit var connectivity: ConnectivityManager
    private lateinit var httpClient: OkHttpClient
    private lateinit var tokenStore: DeviceTokenStore
    private var bridge: NexusBridgeClient? = null
    private var bridgeJob: Job? = null
    private var activeEndpoint: String? = null
    private var networkCallbackRegistered = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            bridge?.onNetworkAvailable()
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        httpClient = OkHttpClient()
        tokenStore = DeviceTokenStore(applicationContext)
        ShizukuRuntime.initialize()
        connectivity = getSystemService(ConnectivityManager::class.java)
        connectivity.registerDefaultNetworkCallback(networkCallback)
        networkCallbackRegistered = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val identity = DeviceIdentityStore(applicationContext)
        val endpoint = identity.nexusEndpoint
        startForeground(NOTIFICATION_ID, buildNotification(endpoint))

        if (tokenStore.load().isNullOrBlank()) {
            stopActiveBridge()
            ConnectionStatus.update(ConnectionPhase.UNPAIRED, "请先完成配对")
            stopSelf()
            return START_NOT_STICKY
        }

        if (bridgeJob?.isActive == true && activeEndpoint == endpoint) {
            return START_STICKY
        }

        stopActiveBridge()

        lateinit var catalog: PhoneToolCatalog
        val statusReader = DeviceStatusReader(applicationContext, identity) {
            catalog.currentCapabilities()
        }
        catalog = PhoneToolCatalog(applicationContext) {
            statusReader.read()
        }
        val created = NexusBridgeClient(
            scope = serviceScope,
            endpoint = endpoint,
            deviceToken = tokenStore::load,
            hello = { phoneNodeHello(identity, catalog) },
            toolInvoker = catalog::invoke,
            artifactReader = catalog::readArtifact,
            httpClient = httpClient,
            onDeviceTokenRejected = {
                tokenStore.clear()
                identity.clearPairing()
            },
        )
        bridge = created
        activeEndpoint = endpoint
        bridgeJob = serviceScope.launch {
            created.run()
            if (tokenStore.load().isNullOrBlank()) {
                stopSelf()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopActiveBridge()
        if (networkCallbackRegistered) {
            connectivity.unregisterNetworkCallback(networkCallback)
            networkCallbackRegistered = false
        }
        httpClient.dispatcher.executorService.shutdown()
        httpClient.connectionPool.evictAll()
        serviceScope.cancel()
        if (tokenStore.load().isNullOrBlank()) {
            ConnectionStatus.update(ConnectionPhase.UNPAIRED, "请重新配对")
        } else {
            ConnectionStatus.update(ConnectionPhase.DISCONNECTED, "连接服务已停止")
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopActiveBridge() {
        bridge?.close()
        bridge = null
        bridgeJob?.cancel()
        bridgeJob = null
        activeEndpoint = null
    }

    private fun createNotificationChannel() {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                getString(R.string.connection_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ),
        )
    }

    private fun buildNotification(endpoint: String) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("AgentDock")
            .setContentText(
                if (isOfficialNexusEndpoint(endpoint)) {
                    "正在连接 NexusDock"
                } else {
                    "正在连接 ${nexusEndpointDisplayLabel(endpoint)}"
                },
            )
            .setOngoing(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this,
                    0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .build()

    companion object {
        private const val CHANNEL_ID = "agentdock_connection"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AgentDockForegroundService::class.java),
            )
        }

        fun stop(context: Context) {
            context.stopService(
                Intent(context, AgentDockForegroundService::class.java),
            )
        }
    }
}
