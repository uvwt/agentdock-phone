# AgentDock Phone 实施计划

## 1. 目标

从零实现一个开源 Android AgentDock Runtime，使 Android 直接成为 NexusDock Fleet 中的标准 Node，并复用现有 NexusDock（官方云端及自托管版）pairing、Device Token、WebSocket Hub、MCP、Tool Contract 合并与 Tenant 隔离。

本计划同时涉及四个仓库：

```text
agentdock-protocol  公共 Bridge capability 语义
agentdock           桌面节点声明显式 Bridge capability
nexusdock-cloud     capability-aware 路由、Context 与 Runtime UI/API
agentdock-phone     全新 Android Runtime
```

不要把四个仓库做成一个巨型跨仓库提交。按下面顺序分别使用独立 worktree / branch / PR，每一步都保持兼容。

## 2. Phase A：公共协议能力协商

仓库：`agentdock-protocol`

目标：

- 保持 `ConnectionProtocolVersion = "2"`。
- 在现有 Bridge capability 常量附近增加：
  - `bridge.capabilities.v1`
  - `bridge.context.local.v1`
  - `bridge.runtime.request.v1`
  - `bridge.resource.read.v1`
  - 继续使用现有 `bridge.artifact.read.v1`
- 文档明确 negotiation marker 与 legacy fallback。
- 增加协议测试/fixture，覆盖显式 capability 集合。
- 不增加 Android / Phone 专属字段。
- 不增加 `bridge.tool.call.v1`；Tool Call 由 `Hello.Tools` 事实表达。

验收：

- Go tests 全通过。
- 旧 v2 Hello fixture 仍可解析。
- 新 Hello fixture 可携带显式 capability。
- 没有破坏既有 Wire JSON 字段。

## 3. Phase B：桌面 AgentDock 声明显式能力

仓库：`agentdock`

目标：

- Nexus Bridge Hello 增加 negotiation marker 和当前真实支持的 capability。
- 不改变已有 Tools / Tool Descriptor 内容。
- 不改变现有 Runtime / Context / Resource / Artifact 行为。

预期声明：

```text
bridge.capabilities.v1
bridge.context.local.v1
bridge.runtime.request.v1
bridge.resource.read.v1
bridge.artifact.read.v1
```

验收：

- Bridge 单测更新。
- AgentDock 全部相关测试通过。
- 与未升级 Cloud 仍兼容：Cloud v2 只会忽略未知 capability token。

## 4. Phase C：NexusDock Cloud 采用 capability-aware 行为

仓库：`nexusdock-cloud`

必须兼容两类节点。

### Legacy v2 节点

没有 `bridge.capabilities.v1`：

- 保持现有 `context.local` / `runtime.request` 等历史行为。
- 不因为缺少新 token 让旧 AgentDock 丢功能。

### Explicit capability 节点

存在 `bridge.capabilities.v1`：

- 只调用明确声明支持的可选 Bridge operation。
- `agentdock_context` 不再对缺少 `context.local` 的节点制造错误。
- Runtime 页面/API 对缺少 `runtime.request` 的节点不可用。
- Resource / Artifact 路径分别尊重对应 capability。

实现原则：

- 能力判断集中在稳定的小函数/类型中，不到处手写 `slices.Contains`。
- 不使用 `OS == android` 作为功能权限。
- 不新增手机 Tool Schema。
- 不新增 Phone 数据表。
- 新增行为必须覆盖 Tenant A/B 负例和现有身份门禁。

Web：

- 设备列表可以显示 Android 平台。
- Runtime 入口由真实 capability 决定。
- 不把 Android 当成“异常缺失 Runtime”的 AgentDock。

验收：

- `go test ./...`。
- repository rules / contract tests。
- Legacy AgentDock fixture 回归。
- Explicit full AgentDock fixture 回归。
- Explicit lightweight node fixture：只有 `phone_*` Tools、没有 runtime/context，Fleet 和 MCP 正常。

## 5. Phase D：Bootstrap agentdock-phone

仓库：`agentdock-phone`

第一批只建立干净工程与 Bridge 骨架，不先搬复杂 PhoneDock 能力。

建议基础：

- Kotlin
- minSdk 26
- target / compile SDK 以当前稳定 Android 工具链为准
- Jetpack Compose
- Coroutines
- OkHttp WebSocket
- kotlinx.serialization
- Android Keystore-backed secret storage

建议第一阶段目录按稳定职责组织，不机械分层：

```text
app/
  src/main/kotlin/.../
    bridge/
    pairing/
    runtime/
    storage/
    ui/
```

只有真实出现完整职责时再增加：

```text
accessibility/
screen/
apps/
files/
notifications/
shizuku/
```

不要一开始建立 `manager` / `provider` / `repository` / `common` / `utils`。

### D1：配对

- 默认 Endpoint 来自 BuildConfig / build variant（Debug 默认 `http://10.0.2.2:8080`，Release 默认 `https://mcp.nexusdock.co`），同时支持在配对页折叠项中配置合法自托管 Origin 并持久化存储。
- 生成稳定 `device_id`。
- POST `/v1/nodes/pair` 使用 `agentdock-protocol` PairRequest wire shape：

```json
{
  "code": "123456",
  "device_id": "android_...",
  "name": "Xiaomi ..."
}
```

- 解析 `node.id` 与 `device_token`。
- Device Token 安全保存。
- 支持重新配对与凭据清理的明确状态机：
  - 节点删除由 NexusDock Workspace 完成，Android 不持有浏览器 Session，也不增加 Device Token 删除权限；
  - WebSocket Upgrade 返回 401/403 时自动清理失效 Device Token / `node_id` 并回到配对页；
  - 不提供“只清本地凭据”的取消配对按钮，避免稳定 `device_id` 在 Cloud 留下旧节点后导致 `NODE_EXISTS` 或继续占用节点额度。

### D2：Bridge

- GET `/v1/nodes/connect`。
- Bearer Device Token。
- 发送 v2 `node.hello`。
- 接收 `node.ready`。
- heartbeat。
- 指数退避重连 + jitter。
- 网络恢复触发提前重连。
- `tool.invoke/result/error/cancel`。
- 所有 WebSocket write 串行。
- 单次工具失败不能带崩 Bridge。

第一版可先只有一个最小只读工具：

```text
phone_device_status
```

先证明：

```text
Android -> NexusDock -> MCP tools/list -> tools/call -> Android
```

完整闭环，再扩展能力。

## 6. Phase E：Tool Descriptor / Contract

AgentDock Phone 自己持有 `phone_*` Tool 定义。

要求：

- 每个工具有明确 Kotlin request/result 类型。
- Tool Descriptor 与执行 handler 由同一份定义生成或绑定，避免 Schema 与实现分别维护后漂移。
- 不能为了“统一”引入复杂泛型框架；静态工具数量可控时优先简单明确。
- Schema 顺序与 contract hash 生成必须稳定。
- `Hello.ToolContractHash` 与当前 `Hello.Tools` 保持一致。
- 为跨语言 Wire Contract 增加固定 JSON fixture 测试。

建议先实现：

```text
phone_device_status
phone_ui_state
phone_ui_snapshot
phone_ui_click
phone_input_tap
phone_input_swipe
phone_input_key
phone_screenshot
```

再迁：

```text
App
Clipboard
File
Notification
Shizuku shell
```

`phone_screenshot` 不应成为持续屏幕采样接口。结构化 UI 是默认观测面；Screenshot 是按需视觉兜底。截图结果使用现有 `bridge.artifact.read.v1`：设备端保存短期私有 Artifact，NexusDock 通过 `artifact.read` 读取并签发下载地址。Tool Descriptor 通过 `_meta["nexusdock/artifactPresentation"] = "image"` 显式要求 NexusDock 在同一次 MCP 调用中附加标准 ImageContent，因此模型无需额外调用 `view_image`。设备端使用确定性限流与精确 SHA-256 去重，不做“截图是否有意义”的语义分类。

## 7. Phase F：从 PhoneDock 迁移成熟 Android 能力

> 2026-10-05 实现状态：核心 Android Runtime 已按新 Bridge 重新实现，并在 Xiaomi 22041216C / Android 13 真机完成基础能力 E2E。当前节点上报 27 个 `phone_*` Tool Descriptor，覆盖 Runtime status、Accessibility UI/input、Screenshot、App/URL、Clipboard、受限 MediaStore File、Notification、Shizuku ADB shell、Wake/Keyguard；已验证 Shizuku 权限撤销时 Shell 正确降级，而 Accessibility / Screenshot / App / URL / Keyguard 继续独立工作。Screenshot 本次进一步改为短期 Artifact 引用，并通过 `bridge.artifact.read.v1` / `artifact.read` 复用 NexusDock 现有代理下载链路；设备端采用 3 张突发 + 每秒 1 张的确定性限流、UI 交互后下一张旁路和 SHA-256 精确去重。该 Artifact 截图传输改动已完成自动化验证，但仍需在真实 Android 设备上做新链路 E2E 后才算最终验收。Xiaomi / MIUI 需要按包开启“锁屏显示”和“后台弹出界面”，新 App UI 已提供对应系统权限入口。

旧仓库只作为参考，不做 history rewrite / subtree / copy repository。

每迁移一个能力：

1. 阅读旧实现和对应测试。
2. 明确哪些是 Android 领域逻辑，哪些依赖旧 PhoneDock Wire Protocol。
3. 只迁 Android 领域逻辑。
4. 用新的 Phone Tool request/result 与 Bridge error 重新接线。
5. 补新仓库测试。
6. 做对应真机验证。

迁移优先顺序：

1. Runtime status / permissions。
2. Accessibility UI snapshot / stale 检查。
3. 基础 UI/input。
4. Screenshot。
5. App / URL。
6. Clipboard。
7. File。
8. Notification。
9. Shizuku shell。
10. Wake / keyguard 等 OEM 敏感能力。

不要迁：

- PhoneDock Server。
- SQLite schema。
- PhoneDock account / session。
- OAuth。
- MCP Adapter。
- Web UI。
- public_base_url。
- Client Token。
- Tunnel / Docker。

## 8. Phase G：产品 UI 与官方配对

> 2026-10-05 实现状态：6 位官方 NexusDock pairing code 已接入；首页已提供设备连接状态与“设备控制 / 应用权限 / 通知访问 / 连接通知 / Shizuku 增强 / 后台运行”系统授权入口。“应用权限”由薄层 OEM guide 按已验证厂商能力决定是否展示；当前仅 Xiaomi / MIUI 真机验证并接入“锁屏显示 / 后台弹出界面”，标准 Android 不展示，其他 OEM 不猜测私有入口。用户界面仍没有 Server URL、MCP URL、自托管、Tunnel、Node ID 或 Device Token。QR / App Link 尚未实现。
>
> 2026-10-05 视觉基线：参考 AgentDock Desktop #187 的 Grouped Section、克制品牌蓝、统一 spacing 与行内状态语义，但 Android 不复制桌面 Sidebar。手机端采用 Compose Material 3、Edge-to-edge、48dp+ 触控目标、Android 设置式分组行、Adaptive Launcher Icon 与系统深浅色；跨端统一品牌和信息层级，平台控件保持 Android 原生。

AgentDock Phone 用户界面只展示用户需要理解的内容：

- 当前设备。
- 是否已连接 NexusDock。
- 必要系统权限。
- 配对 / 重新配对。
- 必要的后台运行说明。
- App 版本。

不展示：

- 复杂网络配置与直曝 Server URL（仅在配对页折叠项中提供可选的自托管 Origin 输入）。
- MCP URL。
- Node ID / Device Token。
- 内置服务端或独立网关。
- Tunnel。
- 协议版本等开发字段。

扫码方案与 NexusDock Cloud 一起实现。优先设计成官方 NexusDock link；若使用 custom scheme，则统一为 AgentDock，不再出现 `phonedock://`。

## 9. Phase H：分发

仓库采用 Apache-2.0 开源协议，官方签名与 R2 分发密钥仍仅保存在受控 CI Secret 中。

发布链：

```text
GitHub Actions (trusted release workflow)
        |
        |- build
        |- test / lint
        |- release signing
        '- upload signed APK
                  |
                  v
           NexusDock R2
                  |
                  v
          NexusDock download UI
```

要求：

- keystore 与密码只在 GitHub Actions Secret / 受控签名环境。
- NexusDock Cloud 只拿最终 artifact，不持有签名私钥。
- latest Android release metadata 可由 CI 更新。
- 历史版本是否保留在 R2 单独定策略，不依赖公开 AgentDock GitHub Releases。

## 10. Phase I：切换与退役 PhoneDock

只有以下全部完成后再下线旧系统：

- AgentDock Phone release APK 可安装。
- 官方 NexusDock pairing 成功。
- 手机在 NexusDock 设备页正确显示。
- 两台 Android 同名 `phone_*` Tool 可正确 Fleet 合并。
- Desktop + Android 混合 Workspace 的工具目录正确。
- ChatGPT / MCP 真实 tools/list + tools/call 成功。
- UI snapshot / click / screenshot 等核心能力真机 E2E 成功。
- 重连、取消、离线、权限缺失、stale snapshot 真实验证。
- APK 分发切换完成。

然后：

1. 备份旧 PhoneDock SQLite 与部署配置。
2. 停止旧 `phonedock-server`。
3. 停止独立 PhoneDock Cloudflare Tunnel。
4. 移除旧下载入口。
5. 给 `uvwt/phonedock` 打最终 legacy tag。
6. Archive 旧仓库。

不删除历史部署备份，至少保留到新 Android release 稳定运行一个发布周期以后。

## 11. 跨仓库完成定义

本次重构完成时必须满足：

- 一个 NexusDock Workspace 同时拥有 macOS / Windows / Linux / Android Node 时，只有一套 pairing / Device Token / Bridge / MCP。
- Desktop 工具与 `phone_*` 工具均由各自节点上报 Schema。
- 同名兼容工具正常 Fleet 合并。
- 不兼容工具得到现有 `TOOL_CONTRACT_MISMATCH`，不静默转发。
- Cloud 没有 Android Tool Registry。
- Cloud 没有 `if os == android` 的能力授权逻辑。
- Android 默认直连官方云端并支持按需连接自托管 NexusDock，但不内置任何服务端或 Tunnel。
- Android 没有旧 PhoneDock Server 依赖。
- 旧桌面 AgentDock 在迁移窗口内继续兼容。
- 公共协议没有 Android 专有字段。
