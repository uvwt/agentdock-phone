# PhoneDock 迁移说明

## 定位

`uvwt/phonedock` 是 AgentDock Phone 的 Legacy Reference，不是新仓库的上游历史。

本仓库不执行：

- Git history import
- subtree split
- monorepo history filter
- 整体复制旧 `android/`

原因不是否定旧项目，而是产品边界已经变化：旧仓库同时包含 Android Runtime 与独立 PhoneDock Server；新仓库只包含面向 NexusDock（官方云端与自托管版）的 Android Runtime。保留旧历史会让已经废弃的 PhoneDock Server、OAuth、SQLite、Tunnel 等设计长期污染新项目的维护上下文。

## 可迁移的知识

旧项目中已经经过真机验证的实现仍然有价值，尤其包括：

- AccessibilityService 生命周期。
- UI Tree 读取。
- stale snapshot 签名与拒绝语义。
- MIUI / 系统虚拟 Accessibility 节点异常 bounds 归一化。
- Accessibility screenshot capability 检查。
- Foreground Service。
- OkHttp WebSocket 重连经验。
- Android Keystore-backed Device Token。
- App list / launch。
- FileStore。
- NotificationListener。
- Shizuku ADB / root mode 与同一 UserService 执行路径；不迁入 App 自行申请 root 或调用 `su` 的逻辑。
- OEM 后台限制与权限引导。

迁移时以“理解旧实现 -> 在新职责边界重新实现”为默认方式。只有纯 Android 领域代码在新架构下仍然自然成立时才直接移植。

## 不迁移的实现

以下全部属于旧独立 PhoneDock 产品，不进入新仓库：

- `server/`
- SQLite devices / accounts / OAuth schema
- PhoneDock Web login / management
- PhoneDock OAuth authorization server
- PhoneDock MCP adapter
- static Client Token
- `public_base_url`
- `phonedock://pair`
- Docker / Compose
- Cloudflare Tunnel
- 独立域名

## Wire Protocol 替换

旧：

```text
device.hello
server.ready
ping / pong
call / result / error / cancel
```

新：

```text
node.hello
node.ready
node.heartbeat
tool.invoke
tool.result
tool.error
tool.cancel
```

旧 Android 的 action 列表：

```text
ui.click
screen.capture
...
```

不会作为新的公开 Tool 名直接照搬。新 Runtime 对外发布 `phone_*` MCP Tool Descriptor，并在本地 dispatcher 中调用 Android primitive。

例如：

```text
phone_ui_click
      |
      v
typed request
      |
      v
UiAutomationController.click(...)
```

Cloud 不参与这个映射。

## 退役条件

在新 AgentDock Phone 完成官方分发并通过 NexusDock 真机 E2E 前，旧 PhoneDock 仓库和部署保持可回查。

迁移完成后：

- 旧 GitHub 仓库 Archive，不删除。
- 旧部署备份后下线。
- 旧独立 Tunnel 下线。
- Recall 中旧 PhoneDock runbook 标记为 legacy/superseded，而不是直接删除。
