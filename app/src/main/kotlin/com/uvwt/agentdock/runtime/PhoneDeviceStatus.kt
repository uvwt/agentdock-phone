package com.uvwt.agentdock.runtime

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
internal data class PhoneDeviceStatus(
    val platform: String,
    @SerialName("device_id")
    val deviceId: String,
    @SerialName("device_name")
    val deviceName: String,
    @SerialName("app_version")
    val appVersion: String,
    @SerialName("android_version")
    val androidVersion: String,
    @SerialName("sdk_int")
    val sdkInt: Int,
    val manufacturer: String,
    val model: String,
    @SerialName("battery_available")
    val batteryAvailable: Boolean,
    @SerialName("battery_level_percent")
    val batteryLevelPercent: Int? = null,
    val charging: Boolean? = null,
    @SerialName("network_connected")
    val networkConnected: Boolean,
    @SerialName("network_metered")
    val networkMetered: Boolean,
    @SerialName("accessibility_enabled")
    val accessibilityEnabled: Boolean,
    @SerialName("screenshot_capability")
    val screenshotCapability: Boolean,
    @SerialName("notification_access_enabled")
    val notificationAccessEnabled: Boolean,
    @SerialName("shizuku_state")
    val shizukuState: String,
    @SerialName("battery_optimization_ignored")
    val batteryOptimizationIgnored: Boolean,
    val capabilities: List<String>,
)
