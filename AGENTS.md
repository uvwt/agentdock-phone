# AgentDock Phone 开发约束

## 产品与仓库边界

AgentDock Phone 是开源 Android Runtime（Apache-2.0），默认连接 NexusDock 官方 SaaS，同时支持用户按需连接自托管版 NexusDock。

- 未配对界面保持简洁：默认直接连接官方 SaaS（`https://mcp.nexusdock.co`），官方用户直接输入 6 位配对码即可完成配对。
- 自托管服务器配置以默认收起的折叠项呈现，允许输入合法 Origin 并提供「恢复默认官方服务」入口；不引入独立 Server、Tunnel 或复杂网络代理配置。
- 自定义 Endpoint 必须校验为纯 Origin（禁止 path / query / fragment / userinfo）：Release 构建强制 `https://`，仅 Debug 构建允许本机/局域网明文 `http://` 与 `-Pagentdock.devEndpoint` 默认注入。
- 不继承 `uvwt/phonedock` Git 历史；旧仓库仅作只读参考。
- 不把旧 PhoneDock Server、Web 管理、SQLite、OAuth Server、Client Token、独立 MCP Server 或 Cloudflare Tunnel 迁入本仓库。
- App 对外品牌统一为 AgentDock；仓库名 `agentdock-phone` 只是代码仓库名称。

## NexusDock Bridge

- AgentDock Phone 直接实现公开 `agentdock-protocol` 的 NexusDock Bridge，不维护 PhoneDock 私有 Wire Protocol。
- 配对使用公开协议的 `POST /v1/nodes/pair`，连接使用 `GET /v1/nodes/connect`。
- 节点在 `node.hello` 中上报完整 Tool Descriptor，包括 input/output schema、annotations 与必要的 meta。
- NexusDock Cloud 不允许硬编码 `phone_*` Tool Schema；Tool 契约属于执行端。
- 手机工具使用稳定的 `phone_*` namespace，避免与桌面工具误合并。
- 同名手机工具由 NexusDock Fleet 按现有 Tool Contract 合并规则统一发布，并通过 Cloud 注入的 `node_id` 选择目标设备。
- Tool 参数与结果的动态 JSON 只停留在 Bridge 边界，进入 Android 执行层后尽快转换为明确 Kotlin 类型。

## Bridge capability negotiation

本项目采用显式 Bridge 能力协商，不以 `os == android` 推断运行时能力。

- 公共协议只增加通用 Bridge capability，不增加 Android / Phone 专有字段。
- 新节点使用 `bridge.capabilities.v1` 表示采用显式能力协商。
- 可选能力按真实实现声明，例如 `bridge.context.local.v1`、`bridge.runtime.request.v1`、`bridge.resource.read.v1`、`bridge.artifact.read.v1`。
- `Hello.Tools` 本身就是 `tool.call` 能力与 Schema 的事实来源，不重复增加 `bridge.tool.call.v1`。
- AgentDock Phone 第一版不实现桌面 Runtime 的 Task / Skill / Plugin / Dynamic MCP 管理，不得伪造这些能力。

## Android Runtime

- Kotlin + 原生 Android API；UI 使用 Jetpack Compose。
- Accessibility、Intent、Android API 优先于屏幕坐标 hack；坐标输入只作明确的低级 fallback。
- UI 操作串行、Shell 并发上限、取消、stale snapshot、权限缺失等执行语义必须在手机端自身保证，不能依赖 Cloud 猜测。
- Device Token 使用 Android Keystore-backed storage。
- 手机主动出站连接 NexusDock；不在手机上监听公网端口。
- 不实现 LLM、Agent Loop、Workflow、Recall、Plugin、Skill 或通用脚本平台。

## 开发与验证

- 修改前先检查真实仓库、相关 Recall、`agentdock-protocol`、`agentdock` 与 `nexusdock-cloud` 当前状态。
- 使用 `personal-dev-guard`。
- 除仓库首次 bootstrap 外，默认从最新 `main` 创建独立 worktree 与开发分支，不直接在主工作区开发。
- 需要修改公共协议时，先改 `agentdock-protocol` 并验证兼容，再改消费者。
- Bridge 变更必须至少验证：协议 fixture、Android 单测、Android assemble/lint、NexusDock Cloud Go 测试、桌面 AgentDock 回归。
- 涉及 Accessibility、截图、权限、后台连接、Shizuku、扫码时，自动化测试通过后仍需做真实 Android 设备 E2E；未做真机验证时必须明确说明。
- 不为了测试向生产代码增加职责不合理的接口、setter、hook 或导出符号。
