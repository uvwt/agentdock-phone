package com.uvwt.agentdock.shizuku

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import com.uvwt.agentdock.BuildConfig
import com.uvwt.agentdock.runtime.ShellExecCall
import com.uvwt.agentdock.runtime.ShellExecResult
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeout
import rikka.shizuku.Shizuku

internal enum class ShizukuState {
    UNAVAILABLE,
    PERMISSION_REQUIRED,
    PERMISSION_DENIED,
    UNSUPPORTED_MODE,
    CONNECTING,
    USER_SERVICE_UNAVAILABLE,
    READY,
}

internal data class ShizukuSnapshot(
    val state: ShizukuState = ShizukuState.UNAVAILABLE,
) {
    val ready: Boolean
        get() = state == ShizukuState.READY
}

internal class ShizukuException(
    val code: String,
    message: String,
    val retryable: Boolean,
) : Exception(message)

/**
 * AgentDock 进程内唯一的 Shizuku 边界。
 *
 * Shizuku 是可选增强层：它不可用时只移除 shell.exec，不改变 Accessibility/Android API
 * 的任何既有执行路径。Shell 沿用用户已授权的 Shizuku 身份（ADB 或 root），
 * AgentDock 自身不申请 root，也不通过 su 启动进程。
 */
internal object ShizukuRuntime {
    private val initialized = AtomicBoolean(false)
    private val mutableState = MutableStateFlow(ShizukuSnapshot())
    val state: StateFlow<ShizukuSnapshot> = mutableState.asStateFlow()

    @Volatile
    private var userService: IShizukuShellService? = null

    private val serviceLock = Any()
    private var pendingService: CompletableDeferred<IShizukuShellService>? = null
    private var bindState = UserServiceBindState.IDLE
    private val binderExecutor = Executors.newCachedThreadPool()
    private val shellSlots = Semaphore(MAX_CONCURRENT_SHELL_CALLS)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(BuildConfig.APPLICATION_ID, ShizukuShellUserService::class.java.name),
        )
            .daemon(false)
            .processNameSuffix("shizuku")
            .tag("agentdock-shell-v1")
            .debuggable(false)
            .version(BuildConfig.VERSION_CODE)
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refresh(retryUserService = true)
    }
    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        clearUserService("Shizuku service stopped", resetBindState = true)
        mutableState.value = ShizukuSnapshot(ShizukuState.UNAVAILABLE)
    }
    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, _ ->
            if (requestCode == PERMISSION_REQUEST_CODE) {
                refresh(retryUserService = true)
            }
        }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val connected = IShizukuShellService.Stub.asInterface(binder)
            if (connected == null || !binder.pingBinder()) {
                clearUserService("invalid Shizuku UserService binder")
                return
            }
            userService = connected
            synchronized(serviceLock) {
                bindState = UserServiceBindState.IDLE
                pendingService?.complete(connected)
                pendingService = null
            }
            mutableState.value = ShizukuSnapshot(ShizukuState.READY)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            clearUserService("Shizuku UserService disconnected", resetBindState = true)
            refresh(retryUserService = true)
        }
    }

    fun initialize() {
        if (!initialized.compareAndSet(false, true)) {
            refresh()
            return
        }

        // ShizukuProvider 负责获取 Binder；这里仅监听其生命周期，不主动制造后台依赖。
        Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
        Shizuku.addBinderDeadListener(binderDeadListener)
        Shizuku.addRequestPermissionResultListener(permissionResultListener)
        refresh(retryUserService = true)
    }

    fun isReady(): Boolean = mutableState.value.ready

    fun refresh(retryUserService: Boolean = false) {
        val binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!binderAlive || runCatching { Shizuku.isPreV11() }.getOrDefault(true)) {
            clearUserService("Shizuku unavailable", resetBindState = true)
            mutableState.value = ShizukuSnapshot(ShizukuState.UNAVAILABLE)
            return
        }

        val permissionGranted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        if (!permissionGranted) {
            clearUserService("Shizuku permission missing", resetBindState = true)
            val denied = runCatching { Shizuku.shouldShowRequestPermissionRationale() }
                .getOrDefault(false)
            mutableState.value = ShizukuSnapshot(
                if (denied) ShizukuState.PERMISSION_DENIED else ShizukuState.PERMISSION_REQUIRED,
            )
            return
        }

        // 接受 Shizuku 的两种标准启动身份；执行仍复用同一 UserService 路径。
        // 获取身份失败或其他 UID 继续拒绝，不能因支持 root 而取消身份校验。
        val uid = runCatching { Shizuku.getUid() }.getOrDefault(-1)
        if (uid != ADB_SHELL_UID && uid != ROOT_UID) {
            clearUserService("unsupported Shizuku identity", resetBindState = true)
            mutableState.value = ShizukuSnapshot(ShizukuState.UNSUPPORTED_MODE)
            return
        }

        userService?.let { current ->
            if (runCatching { current.asBinder().pingBinder() }.getOrDefault(false)) {
                mutableState.value = ShizukuSnapshot(ShizukuState.READY)
                return
            }
        }

        val currentBindState = synchronized(serviceLock) { bindState }
        if (currentBindState == UserServiceBindState.FAILED && !retryUserService) {
            mutableState.value = ShizukuSnapshot(ShizukuState.USER_SERVICE_UNAVAILABLE)
            return
        }

        mutableState.value = ShizukuSnapshot(ShizukuState.CONNECTING)
        startUserServiceBind(forceRetry = retryUserService)
    }

    /**
     * 由用户在 AgentDock 前台界面主动触发；后台连接和 device.status 永远不会弹授权框。
     */
    fun requestPermission(): String? {
        refresh()
        return when (mutableState.value.state) {
            ShizukuState.UNAVAILABLE ->
                "请先安装并启动 Shizuku，再返回 AgentDock 授权增强控制。"

            ShizukuState.PERMISSION_DENIED ->
                "Shizuku 授权已被拒绝，请在 Shizuku 中重新允许 AgentDock。"

            ShizukuState.UNSUPPORTED_MODE ->
                "当前 Shizuku 身份不可用，仅支持 ADB 或 root 模式。"

            ShizukuState.READY -> null

            ShizukuState.CONNECTING ->
                "Shizuku 已授权，正在连接增强服务。"

            ShizukuState.USER_SERVICE_UNAVAILABLE -> {
                refresh(retryUserService = true)
                "Shizuku 已授权，但增强服务暂不可用，正在重新检测。"
            }

            ShizukuState.PERMISSION_REQUIRED -> {
                runCatching { Shizuku.requestPermission(PERMISSION_REQUEST_CODE) }
                    .exceptionOrNull()
                    ?.let { it.message ?: "无法请求 Shizuku 授权" }
            }
        }
    }

    suspend fun execute(requestId: String, call: ShellExecCall): ShellExecResult {
        refresh(retryUserService = true)
        val baseState = mutableState.value.state
        if (
            baseState == ShizukuState.UNAVAILABLE ||
            baseState == ShizukuState.PERMISSION_REQUIRED ||
            baseState == ShizukuState.PERMISSION_DENIED ||
            baseState == ShizukuState.UNSUPPORTED_MODE
        ) {
            throw ShizukuException(
                code = "SHIZUKU_UNAVAILABLE",
                message = "Shizuku enhancement is not ready",
                retryable = true,
            )
        }

        val service = try {
            awaitUserService()
        } catch (error: Exception) {
            throw ShizukuException(
                code = "SHIZUKU_BIND_FAILED",
                message = error.message ?: "could not bind Shizuku UserService",
                retryable = true,
            )
        }

        return shellSlots.withPermit {
            executeBounded(requestId, call, service)
        }
    }

    private suspend fun executeBounded(
        requestId: String,
        call: ShellExecCall,
        service: IShizukuShellService,
    ): ShellExecResult = suspendCancellableCoroutine { continuation ->
            binderExecutor.execute {
                try {
                    val bundle = service.execute(
                        requestId,
                        call.command,
                        call.args.toTypedArray(),
                        call.timeoutMs.toInt(),
                        call.maxOutputBytes,
                    )
                    val result = ShellExecResult(
                        exitCode = bundle.getInt(ShizukuShellUserService.KEY_EXIT_CODE),
                        stdout = bundle.getString(ShizukuShellUserService.KEY_STDOUT).orEmpty(),
                        stderr = bundle.getString(ShizukuShellUserService.KEY_STDERR).orEmpty(),
                        timedOut = bundle.getBoolean(ShizukuShellUserService.KEY_TIMED_OUT),
                        stdoutTruncated = bundle.getBoolean(ShizukuShellUserService.KEY_STDOUT_TRUNCATED),
                        stderrTruncated = bundle.getBoolean(ShizukuShellUserService.KEY_STDERR_TRUNCATED),
                    )
                    if (continuation.isActive) {
                        continuation.resumeWith(Result.success(result))
                    }
                } catch (error: Exception) {
                    clearUserService("Shizuku shell call failed")
                    if (continuation.isActive) {
                        continuation.resumeWith(
                            Result.failure(
                                ShizukuException(
                                    code = "SHIZUKU_EXEC_FAILED",
                                    message = error.message ?: "Shizuku shell execution failed",
                                    retryable = true,
                                ),
                            ),
                        )
                    }
                }
            }

            continuation.invokeOnCancellation {
                // execute 是同步 Binder 调用，取消本地协程不会自动终止远端进程。
                // 另起 Binder 调用发送 request_id，UserService 再精确销毁对应 Process。
                binderExecutor.execute {
                    runCatching { service.cancel(requestId) }
                }
            }
        }

    private suspend fun awaitUserService(): IShizukuShellService {
        userService?.let { current ->
            if (runCatching { current.asBinder().pingBinder() }.getOrDefault(false)) {
                return current
            }
        }

        startUserServiceBind(forceRetry = true)
        val deferred = synchronized(serviceLock) {
            userService?.let { current ->
                if (runCatching { current.asBinder().pingBinder() }.getOrDefault(false)) {
                    return current
                }
            }
            pendingService
        } ?: throw IllegalStateException("Shizuku UserService is unavailable")

        return withTimeout(USER_SERVICE_BIND_TIMEOUT_MS + BIND_TIMEOUT_GRACE_MS) {
            deferred.await()
        }
    }

    /**
     * Shizuku.bindUserService() 本身会做同步 Binder RPC，不能放在 serviceLock 内，也不能
     * 让它位于 coroutine timeout 之前阻塞调用线程。绑定始终放到独立 executor；真正收到
     * onServiceConnected 后才把 shell.exec 标记为 READY。
     */
    private fun startUserServiceBind(forceRetry: Boolean) {
        userService?.let { current ->
            if (runCatching { current.asBinder().pingBinder() }.getOrDefault(false)) {
                mutableState.value = ShizukuSnapshot(ShizukuState.READY)
                return
            }
        }

        val deferred = synchronized(serviceLock) {
            if (pendingService != null) {
                return
            }
            if (bindState == UserServiceBindState.FAILED && !forceRetry) {
                return
            }

            CompletableDeferred<IShizukuShellService>().also {
                pendingService = it
                bindState = UserServiceBindState.BINDING
            }
        }

        mutableState.value = ShizukuSnapshot(ShizukuState.CONNECTING)

        binderExecutor.execute {
            try {
                Shizuku.bindUserService(userServiceArgs, serviceConnection)
            } catch (error: Exception) {
                failUserServiceBind(deferred, error.message ?: "could not bind Shizuku UserService")
            }
        }

        mainHandler.postDelayed(
            {
                failUserServiceBind(
                    deferred,
                    "Timed out waiting for Shizuku UserService",
                )
            },
            USER_SERVICE_BIND_TIMEOUT_MS,
        )
    }

    private fun failUserServiceBind(
        expected: CompletableDeferred<IShizukuShellService>,
        reason: String,
    ) {
        val shouldFail = synchronized(serviceLock) {
            if (pendingService !== expected) {
                false
            } else {
                pendingService = null
                bindState = UserServiceBindState.FAILED
                true
            }
        }
        if (!shouldFail) {
            return
        }

        expected.completeExceptionally(IllegalStateException(reason))
        if (runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            mutableState.value = ShizukuSnapshot(ShizukuState.USER_SERVICE_UNAVAILABLE)
        }
    }

    private fun clearUserService(reason: String, resetBindState: Boolean = false) {
        userService = null
        synchronized(serviceLock) {
            pendingService?.completeExceptionally(IllegalStateException(reason))
            pendingService = null
            if (resetBindState) {
                bindState = UserServiceBindState.IDLE
            }
        }
    }

    private enum class UserServiceBindState {
        IDLE,
        BINDING,
        FAILED,
    }

    private const val ROOT_UID = 0
    private const val ADB_SHELL_UID = 2000
    private const val MAX_CONCURRENT_SHELL_CALLS = 2
    private const val PERMISSION_REQUEST_CODE = 9101
    private const val USER_SERVICE_BIND_TIMEOUT_MS = 5_000L
    private const val BIND_TIMEOUT_GRACE_MS = 500L
}
