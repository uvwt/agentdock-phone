package com.uvwt.agentdock.runtime

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.accessibility.AccessibilityServiceHolder
import com.uvwt.agentdock.notifications.NotificationHub
import com.uvwt.agentdock.shizuku.ShizukuRuntime
import com.uvwt.agentdock.storage.DeviceIdentityStore

internal class DeviceStatusReader(
    context: Context,
    private val identity: DeviceIdentityStore,
    private val currentCapabilities: () -> List<String>,
) {
    private val appContext = context.applicationContext
    private val connectivity = appContext.getSystemService(ConnectivityManager::class.java)
    private val power = appContext.getSystemService(PowerManager::class.java)

    fun read(): PhoneDeviceStatus {
        val battery = battery()
        val network = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
        val connected = network?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
            network.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

        ShizukuRuntime.refresh()
        return PhoneDeviceStatus(
            platform = "android",
            deviceId = identity.deviceId,
            deviceName = identity.deviceName,
            appVersion = BuildConfig.VERSION_NAME,
            androidVersion = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            batteryAvailable = battery.available,
            batteryLevelPercent = battery.levelPercent,
            charging = battery.charging,
            networkConnected = connected,
            networkMetered = connectivity.isActiveNetworkMetered,
            accessibilityEnabled = AccessibilityServiceHolder.isConnected(),
            screenshotCapability = AccessibilityServiceHolder.canTakeScreenshot(),
            notificationAccessEnabled = NotificationHub.isConnected(),
            shizukuState = ShizukuRuntime.state.value.state.name.lowercase(),
            batteryOptimizationIgnored = power?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false,
            capabilities = currentCapabilities(),
        )
    }

    private fun battery(): BatterySnapshot {
        val intent = appContext.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        ) ?: return BatterySnapshot(false, null, null)

        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        if (level < 0 || scale <= 0) {
            return BatterySnapshot(false, null, null)
        }
        return BatterySnapshot(
            available = true,
            levelPercent = ((level * 100) / scale).coerceIn(0, 100),
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL,
        )
    }

    private data class BatterySnapshot(
        val available: Boolean,
        val levelPercent: Int?,
        val charging: Boolean?,
    )
}
