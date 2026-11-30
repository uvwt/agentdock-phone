# AgentDock Phone

AgentDock Phone 是开源的 Android 设备 Runtime（Apache-2.0），通过公开的 **AgentDock ↔ NexusDock Connection Protocol v2** 将 Android 手机接入 **NexusDock 官方云端** 或 **自托管版 NexusDock**，向已授权的 AI / MCP 客户端提供结构化、可控的手机原子能力。

仓库从零实现原生 Android Runtime。旧 `uvwt/phonedock` 仅作历史设计参考，代码与 Git 历史不继承到本仓库；本仓库不内置独立服务端、SQLite、OAuth Server、独立 MCP Server 或 Cloudflare Tunnel。

## 核心能力（27 项 `phone_*` 原子工具）

所有工具契约（Tool Descriptor、JSON Schema、Annotations、Meta）由 Android 端在 `node.hello` 中显式上报，不依赖服务端硬编码：

- **设备状态与电源/锁屏（3）**：`phone_device_status`、`phone_device_wake`、`phone_device_dismiss_keyguard`
- **结构化 UI 自动化与截图（7）**：`phone_ui_state`、`phone_ui_snapshot`、`phone_ui_click`、`phone_ui_long_click`、`phone_ui_input`、`phone_ui_scroll`、`phone_screenshot`（UI 操作优先基于无障碍树并做 stale snapshot 校验；截图作为按需视觉兜底，以短期 Artifact 经 `bridge.artifact.read.v1` 按需读取，不内联 Base64）
- **底层屏幕与按键输入（6）**：`phone_input_tap`、`phone_input_long_press`、`phone_input_double_tap`、`phone_input_swipe`、`phone_input_text`、`phone_input_key`
- **应用、链接与剪贴板（4）**：`phone_app_list`、`phone_app_launch`、`phone_open_url`、`phone_clipboard_set`
- **作用域文件存储（4）**：`phone_file_list`、`phone_file_push`、`phone_file_pull`、`phone_file_delete`
- **系统通知（2）**：`phone_notification_list`、`phone_notification_wait`
- **可选 Shizuku Shell 增强（1）**：`phone_shell_exec`（复用用户已授权的 Shizuku ADB / root 身份，并发上限 2，不隐式包 `sh -c`）

技术栈与协议边界：

- Kotlin + Jetpack Compose，`minSdk 26`，`targetSdk 35`。
- `POST /v1/nodes/pair` 配对与 `GET /v1/nodes/connect` WebSocket 长连，支持心跳、断线退避重连与 `tool.invoke` / `tool.result` / `tool.error` / `tool.cancel`。
- 声明 `bridge.capabilities.v1` 与 `bridge.artifact.read.v1`，不伪造桌面端专属能力（Task / Skill / Plugin / Dynamic MCP）。

## 权限与隐私安全边界

- **仅主动出站连接**：手机仅主动连接用户指定的 NexusDock 服务，不在设备上监听公网或局域网端口。
- **凭据安全存储**：Device Token 使用 Android Keystore-backed 加密存储，禁止系统备份与云端提取（`allowBackup="false"`）。
- **按需显式授权**：无障碍服务、通知访问、电池优化豁免与可选 Shizuku 均需用户在系统界面手动开启；未授权的能力不会开放给远程调用。
- **最小权限范围**：
  - 应用列表仅通过 `<queries>` 查询带 Launcher 入口的应用，不申请 `QUERY_ALL_PACKAGES`。
  - 剪贴板仅支持写入/粘贴，不暴露剪贴板读取。
  - 文件工具仅操作 AgentDock 在 MediaStore 中的专属作用域目录，单文件上限 2 MiB，不可访问其他应用文件。
  - 通知监听仅读取当前通知栏或等待调用后的新通知，不在本地持久化历史通知。
  - App 自身不申请 root、不调用 `su`；Shizuku 为纯可选增强。
- **传输安全**：Release 构建默认禁止明文 HTTP（`usesCleartextTraffic="false"`），自定义自托管地址强制要求合法 `https://` Origin。

## 连接 NexusDock（官方云端 / 自托管）

### 官方云端（开箱默认）

正式版本默认直连 NexusDock 官方云端（`https://mcp.nexusdock.co`）。打开 App 直接输入在 NexusDock 控制台获取的 6 位配对码即可完成连接，无需额外配置。

### 连接自托管版 NexusDock

1. 在配对页表单下方点击展开 **「使用自托管服务器」**（默认收起）。
2. 输入你的自托管 NexusDock 源地址（Origin），例如 `https://selfhosted.nexusdock.co`：
   - 仅接受合法 Origin，不能包含路径（如 `/ui`）、查询参数、锚点或用户信息。
   - **Release 构建**强制要求 `https://`。
   - **Debug 构建**额外允许 `http://`（便于本机/局域网开发测试），且可通过 Gradle 属性设置默认开发地址。
3. 输入自托管控制台生成的 6 位配对码并完成连接；端点会持久化保存在本机。
4. 配对后主页会明确显示当前连接的服务器与控制台管理入口（官方云端跳转 `https://mcp.nexusdock.co/workspace/devices`，自托管跳转 `<endpoint>/ui/`）；如需切换服务器，可在主页选择「退出配对」，或在配对页点击 **「恢复默认官方服务」**。

## 本地构建与验证

环境要求：JDK 17、Android SDK（API 35 / Build Tools 35.0.0）。

```bash
# 运行单元测试、Debug 构建与 Lint 检查
./gradlew testDebugUnitTest assembleDebug lintDebug

# Debug 构建如需自定义默认开发端点（可选，不影响 Release）
./gradlew assembleDebug -Pagentdock.devEndpoint=https://nexus.example.com
```

Windows PowerShell 下将 `./gradlew` 替换为 `.\gradlew.bat`。

## 文档

- [docs/architecture.md](docs/architecture.md)
- [docs/implementation-plan.md](docs/implementation-plan.md)
- [docs/release-distribution.md](docs/release-distribution.md)
- [docs/migration-from-phonedock.md](docs/migration-from-phonedock.md)

## 许可证

本项目基于 [Apache License 2.0](LICENSE) 开源。
