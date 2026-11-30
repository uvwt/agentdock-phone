package com.uvwt.agentdock.shizuku

import rikka.shizuku.ShizukuProvider

/**
 * AgentDock 当前只支持 Shizuku 的 ADB shell 身份，不接入 Sui/root。
 * 在官方 Provider 执行初始化前显式关闭 Sui 自动探测，避免权限模型被环境静默扩大。
 */
internal class AgentDockShizukuProvider : ShizukuProvider() {
    override fun onCreate(): Boolean {
        ShizukuProvider.disableAutomaticSuiInitialization()
        return super.onCreate()
    }
}
