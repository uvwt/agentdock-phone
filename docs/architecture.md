# AgentDock Phone 架构

## 1. 决策摘要

AgentDock Phone 是开源 Android 设备 Runtime（Apache-2.0），在独立仓库 `uvwt/agentdock-phone` 中开发。

本次重构不是 PhoneDock 改名，也不是把 PhoneDock Server 搬进 NexusDock Cloud，而是重新定义移动端在 AgentDock / NexusDock 产品体系中的位置：

```text
ChatGPT / Claude / Cursor / other MCP clients
                     |
                     v
              NexusDock Cloud
       account · pairing · fleet · MCP
                     |
          AgentDock Bridge v2
                     |
                     v
              AgentDock Phone
      Android APIs · Accessibility · Shizuku
```

核心决策：

1. Android App 对外统一叫 **AgentDock**；代码仓库叫 `agentdock-phone`。
2. 仓库从零开始，不继承 `uvwt/phonedock` Git 历史。
3. Android 端采用 Apache-2.0 开源，默认开箱直连 NexusDock 官方云端（`https://mcp.nexusdock.co`），并通过默认收起的折叠项支持配置自定义自托管 NexusDock Origin；仍不内置独立 Server、OAuth 或 Tunnel。
4. 旧 PhoneDock Server 不迁入 Cloud。Cloud 已经拥有配对、Device Token、WebSocket Hub、取消、连接替换、MCP OAuth、Fleet Tool 合并和 Tenant 隔离，不再建立第二套手机网关。
5. AgentDock Phone 直接实现 `agentdock-protocol` 的 NexusDock Bridge v2。
6. 手机端在 `node.hello` 中发送完整 Tool Descriptor / Schema；NexusDock Cloud 不维护手机 Tool Schema。
7. 公共协议增加通用 Bridge capability negotiation，避免 Cloud 用 OS 特判完整桌面 Runtime 与轻量移动 Runtime。

## 2. 为什么不沿用 PhoneDock 架构

旧 PhoneDock 是一个独立产品：

```text
PhoneDock Android
    |
    | private device protocol
    v
PhoneDock Server
    |- SQLite
    |- pairing / Device Token
    |- WebSocket session registry
    |- Web account
    |- OAuth server
    |- MCP adapter with fixed phone schemas
    '- Web management
    |
    v
AI client
```

旧 Android 的 `device.hello.capabilities` 只上报 action 名，例如 `ui.click`、`screen.capture`。完整 MCP Tool Schema 固定写在 PhoneDock Server 的 `mcpadapter` 中。

这个设计在独立 PhoneDock 中成立，但不适合直接接入 NexusDock Fleet。NexusDock 当前节点模型是：

```text
AgentDock Runtime
    |
    | node.hello
    | Tools[] + full ToolDescriptor
    v
NexusDock Cloud
    |
    |- merge same-name compatible tool contracts
    |- inject node_id
    '- route tool.call to selected node
    |
    v
/mcp
```

如果 Android 继续只上传 action 名，Cloud 就必须重新硬编码 `phone_*` Schema。这会把执行端能力耦合到 SaaS，并形成与桌面 AgentDock 不同的第二套 Fleet 机制。

因此新 Android Runtime 必须采用 AgentDock 已有的 Schema 上报模型。

## 3. Tool Schema 与 Fleet 合并

### 3.1 Schema 所有权

Tool Schema 属于提供该能力的节点。

AgentDock Phone 在 `Hello.Tools` 中发送：

- `name`
- `title`
- `description`
- `inputSchema`
- `outputSchema`
- `annotations`
- 必要的 `_meta`

Schema 本身是公开接口契约，会通过 MCP `tools/list` 暴露给已授权客户端，因此应当由提供能力的执行端直接声明，而不需要重复硬编码在服务端。

Cloud 不理解手机工具内部参数，不维护 Android Tool Registry，只负责契约校验、合并和转发。

### 3.2 手机工具命名

手机能力继续使用稳定的 `phone_*` namespace，例如：

```text
phone_device_status
phone_device_wake
phone_device_dismiss_keyguard
phone_ui_snapshot
phone_ui_state
phone_ui_click
phone_ui_long_click
phone_ui_input
phone_ui_scroll
phone_input_tap
phone_input_long_press
phone_input_double_tap
phone_input_swipe
phone_input_text
phone_input_key
phone_screenshot
phone_app_list
phone_app_launch
phone_open_url
phone_clipboard_set
phone_file_list
phone_file_push
phone_file_pull
phone_file_delete
phone_notification_list
phone_notification_wait
phone_shell_exec
```

品牌统一不等于能力名称必须抹平平台差异。独立 namespace 可避免手机能力与桌面工具发生无意义的同名合并。

### 3.3 截图是高成本观测能力

手机自动化默认使用结构化状态：

```text
phone_ui_state
      |
      v
phone_ui_snapshot
      |
      v
click / input / scroll
```

`phone_screenshot` 只在 Accessibility tree 不足、页面主要由图片/Canvas/WebView 表达，或需要最终视觉确认时使用。截图在设备端缩放并压缩后保存为短期私有 Artifact，Tool Result 只返回 Artifact 元数据；NexusDock 通过既有 `artifact.read` 分块读取并签发下载 URL。手机不启动额外 HTTP Server，也不把整张图片 Base64 塞进 `tool.result`。

`phone_screenshot` 的 Tool Descriptor 额外声明执行级 `_meta["nexusdock/artifactPresentation"] = "image"`。这是 Phone → NexusDock 的呈现提示，不改变公开 Bridge operation，也不要求 Cloud 按 `phone_*` 名称或 `os == android` 特判。NexusDock 只在模型已经调用截图工具后，通过当前节点的 `artifact.read` 拉取不超过 2 MiB 的已校验图片，并把标准 MCP ImageContent 附加到这一次 `tools/call` 的结果中。因此模型视角只需要一次 `phone_screenshot`；普通图片 Artifact 没有该 meta 时仍保持按需下载，不会因为 MIME 是 `image/*` 被自动读取。

截图治理只依赖可验证事实，不判断“模型这次截图有没有意义”：

- 允许短时 3 张突发，之后每秒补 1 个截图额度；
- 成功执行一次会改变屏幕的 UI 操作后，下一张截图保证立即放行；
- 压缩后的图片 SHA-256 完全一致且 Artifact 未过期时，复用已有 Artifact，并返回 `changed=false`；
- 不使用感知哈希作为拦截条件，避免动画、加载、光标等真实变化被模糊去重误判；
- 真正需要连续视觉流时应新增独立 screen streaming 能力，而不是把截图 Tool 当视频帧接口。

### 3.4 多手机合并

同一 Workspace 中两台 Android 都声明兼容的 `phone_screenshot` 时，NexusDock 只向 MCP 发布一个：

```text
phone_screenshot(node_id, ...)
```

`node_id` 由 Cloud 在公开 MCP Schema 中注入，不属于 Android 原始 Tool Schema。Android 原始 Tool input **不得声明 `node_id`**，否则会与 Fleet 路由字段冲突。需要引用 Accessibility snapshot 节点时统一使用 `ui_node_id`；snapshot 输出中的节点标识仍可保持 `node_id`，调用方传入结构化 UI 工具时映射到 `ui_node_id`。

调用时通过 `node_id` 选择目标手机。Cloud 沿用现有 Fleet Tool Contract Hash、兼容合并与 `TOOL_CONTRACT_MISMATCH` 机制，不建立 Phone 专用合并规则。

## 4. 公共 Bridge 协议

### 4.1 保持 Connection Protocol v2

当前 `agentdock-protocol` 已有：

```text
POST /v1/nodes/pair
GET  /v1/nodes/connect

node.hello
node.ready
node.heartbeat
tool.invoke
tool.result
tool.error
tool.cancel
```

以及 `Hello.Tools`、`Hello.Capabilities`、`Hello.BridgeCapabilities`。

Android 所需的基础 Wire Contract 已存在，不需要新建 Phone Protocol，也不需要仅为了 Android 把 Connection Protocol v2 升到 v3。

### 4.2 显式 Bridge capability negotiation

现有桌面 AgentDock 实际支持多个 Bridge operation：

- `context.local`
- `runtime.request`
- `tool.call`
- `resource.read`
- `artifact.read`

历史上只有完整 AgentDock Runtime，因此除 artifact 外的大部分能力没有显式协商。Android 成为第二种真实 Runtime 后，这个隐含假设不再成立。

公共协议应新增以下通用 capability 常量：

```text
bridge.capabilities.v1
bridge.context.local.v1
bridge.runtime.request.v1
bridge.resource.read.v1
bridge.artifact.read.v1   # 已存在，继续沿用
```

规则：

- `bridge.capabilities.v1` 表示节点采用显式 Bridge feature negotiation。
- 新节点声明该标志后，未声明的可选 Bridge operation 必须视为不支持。
- `Hello.Tools` 非空以及其中的 Tool Descriptor 已足以表达 `tool.call`，不重复定义 `bridge.tool.call.v1`。
- `UIResources` 仍表达具体可读资源；`bridge.resource.read.v1` 表达节点具备对应 Bridge operation。
- 不增加 `android.*`、`phone.*` 等平台专用 Bridge capability。

### 4.3 旧 AgentDock 兼容

旧 AgentDock v2 只显式声明了 `bridge.artifact.read.v1`，但事实上还支持 `context.local`、`runtime.request` 与 `resource.read`。

因此 NexusDock Cloud 不能把“没有 capability”立即解释成“不支持”。

兼容规则：

```text
Hello.BridgeCapabilities contains bridge.capabilities.v1
    -> use explicit capabilities strictly

otherwise
    -> legacy AgentDock behavior
```

这样可以在不升级 Connection Protocol v2 的情况下逐步迁移现有节点。

新桌面 AgentDock 应声明：

```text
bridge.capabilities.v1
bridge.context.local.v1
bridge.runtime.request.v1
bridge.resource.read.v1
bridge.artifact.read.v1
```

AgentDock Phone 当前声明：

```text
bridge.capabilities.v1
bridge.artifact.read.v1
```

`bridge.artifact.read.v1` 只服务手机端实际产生的短期 Artifact，例如截图。Phone 仍不实现 `context.local`、`runtime.request` 或 `resource.read`；若没有手机本地 Context，就不要为了满足旧假设伪造空 Skill / Plugin / MCP 数据。

## 5. NexusDock Cloud 行为

Cloud 对节点能力的判断必须从 Bridge capability 得出，而不是写平台判断：

```text
禁止：
if hello.OS == "android" { hideRuntime() }

允许：
if !supports(bridge.runtime.request.v1) { hideRuntime() }
```

具体规则：

- Fleet Tool 发布继续只依赖在线节点的 `Hello.Tools`。
- `agentdock_context` 只对明确支持 `context.local` 的显式协商节点发起该 operation；legacy 节点保持旧行为。
- Runtime Web/API 只对支持 `runtime.request` 的节点开放。
- UI Resource 读取必须尊重 `resource.read`。
- Artifact URL 装饰继续要求 `artifact.read`。
- 不增加 Android 专属数据库表；手机继续使用现有 `nodes`、pairing code、Device Token、额度与 Tenant 隔离。

Android 节点在 Control 中仍是一台普通 NexusDock Node：

```text
os = android
arch = arm64 / ...
agent_version = AgentDock Android version
```

OS 字段用于展示和诊断，不用于决定 Bridge 权限。

## 6. AgentDock Phone 内部结构

建议保持少而清晰的职责：

```text
App UI
  |
  v
Local Runtime
  |- Device
  |- Accessibility / UI tree
  |- Screen
  |- Input
  |- Apps
  |- Clipboard
  |- Files
  |- Notifications
  '- Shizuku
  |
  v
Phone Tool Dispatcher
  |
  v
Nexus Bridge Client
```

### Nexus Bridge Client

负责：

- NexusDock Endpoint 解析与持久化（默认官方云端，支持自托管自定义 Origin）。
- pairing code 兑换 Device Token。
- Device Token 安全保存。
- WebSocket 建连、握手、心跳、退避重连。
- `node.hello` 与 Tool Descriptor 上报。
- `tool.invoke/result/error/cancel`。
- 可选 Bridge operation 的能力协商。

不负责：

- MCP Server。
- OAuth Server。
- Web 管理。
- Tenant。
- Recall / Workflow。
- Plugin / Skill。

### Phone Tool Dispatcher

将 Bridge 的 `tool.call` 请求转换为明确的 Kotlin request type，再调用本地 Runtime。

执行端必须自己保证：

- UI execution lane 串行。
- stale snapshot 校验。
- Shell 并发上限。当前 Shizuku Shell 固定最多 2 个并发执行；更多调用在设备端等待，不把并发控制交给 Cloud。
- Activity 启动必须以真实前台状态确认，OEM 静默拦截 `startActivity` 时不能返回假成功。
- Shizuku 只提供显式的可选 Shell 增强（`phone_shell_exec`），接受用户已授权的 ADB（UID 2000）或 root（UID 0）模式，命令继承对应身份；AgentDock 自身不申请 root、不调用 `su`。App / URL / Keyguard 等基础能力不得以 Shizuku 作为兜底或隐藏依赖。
- Xiaomi / MIUI 对新 applicationId 按包维护额外权限。真机已验证：`锁屏显示`控制 Keyguard Activity，`后台弹出界面`控制后台启动 App / URL；AgentDock 必须在 UI 中引导用户从系统“其他权限”设为“始终允许”，而不是通过 Shizuku 修改 AppOps。
- 调用取消。
- 权限缺失错误。
- 参数边界。
- 不可逆动作完成后不能伪装成 canceled。

这些约束曾由旧 PhoneDock Server 部分承担；新架构删除 Server 后必须完整下沉到 Android。

## 7. 连接与配对

默认连接 NexusDock 官方云端（`https://mcp.nexusdock.co`），官方 SaaS 用户无需输入任何服务器地址即可直接配对。

配对页表单下方提供默认收起的「使用自托管服务器」折叠项，允许输入自定义自托管 NexusDock Origin 并提供「恢复默认官方服务」按钮。Release 构建强制 `https://` Origin 且禁止 path/query/fragment/userinfo；Debug 构建额外允许本地/局域网 `http://` 与 `-Pagentdock.devEndpoint` 默认构建注入。配对成功后端点持久化保存，设备主页清晰展示当前连接的服务器与控制台管理入口（官方云端打开 `/workspace/devices`，自托管打开 `<endpoint>/ui/`）。

用户流程：

```text
NexusDock -> 添加设备 -> Android
                    |
                    |- 6 位 pairing code
                    '- QR / link

AgentDock -> 扫码或输入配对码
         -> POST /v1/nodes/pair
         -> 保存 Device Token
         -> GET /v1/nodes/connect
         -> node.hello
```

推荐使用 `agentdock://pair` 或 NexusDock HTTPS Universal/App Link，具体 link 形状在实现前由服务端与 Android 一起定稿。

设备删除仍由 NexusDock 控制台管理，不给 Android Device Token 增加删除节点权限。Android 提供「退出配对」用于断开连接、清除本地 Token / `node_id` 并支持重新配对或切换服务器（并在确认弹窗提示：若在同一服务器重新配对，需先在控制台删除旧设备，避免重复 `device_id` 冲突）；若 WebSocket Upgrade 返回 401/403，Android 同样自动清除本地 Token / `node_id` 并回到配对状态。

## 8. 身份、包名与分发

- Launcher 名称：`AgentDock`。
- 仓库：`uvwt/agentdock-phone`（Apache-2.0）。
- APK 发布名建议：`agentdock-android-v<version>.apk`。
- Android applicationId 建议从全新产品身份开始使用 `com.uvwt.agentdock`；实现前检查是否与现有签名/发行身份冲突，确认后固定，不再随品牌变化。
- APK 签名密钥只存在于私有 CI Secret，不进入源码和 NexusDock 生产服务器。
- 仓库 CI 构建、签名后上传 NexusDock 使用的 R2 / release storage；NexusDock 官网和产品页提供最终安装包与 release metadata。

## 9. 明确不做

第一阶段不做：

- PhoneDock Server 兼容模式。
- 内置独立服务端（不迁入旧 PhoneDock Server / OAuth / Tunnel）。
- 非法自定义 Endpoint（非 Origin 路径、Release 明文 HTTP 等）。
- Android 上的 MCP Server。
- Android 上的 Agent Loop。
- Skill / Plugin / Dynamic MCP / Task Runtime。
- iOS 抽象层。
- 通用移动端 provider interface。
- Android 专属 Cloud service。
- Cloud 硬编码手机 Tool Schema。
- 基于 OS 的权限/能力判断。

## 10. Legacy PhoneDock

`uvwt/phonedock` 保留为 Legacy Reference，用于迁移成熟 Android 实现和已验证兼容性经验。

允许参考并重新实现：

- AccessibilityService
- UI snapshot 与 stale 检查
- Screenshot
- App / File / Notification
- Shizuku
- Foreground Service
- Keystore credential
- Reconnect backoff
- MIUI / 系统 Accessibility 兼容经验

不整体复制 `phonedock/android`，不复制 Git 历史，不把旧 Server 目录带入新仓库。

迁移完成、真实 NexusDock E2E 稳定、APK 分发切换后，再把旧 PhoneDock 服务与 Tunnel 下线并 Archive 旧仓库。
