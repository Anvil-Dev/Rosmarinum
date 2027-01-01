---
name: rosmarinum-minecraft-test
description: 通过 Rosmarinum（迷迭香）内置的本地 HTTP MCP 服务操控 Minecraft 客户端并执行自动化测试、界面交互、截图检查与录制重放。在需要对启动中的 Minecraft 客户端调用 start/stop 接管会话、读写状态、点击界面、模拟键鼠、执行命令或验证 version 1 replay 录制文件时使用。
---

# Rosmarinum 客户端 MCP 测试流程

Rosmarinum 在 Minecraft 客户端内启动仅监听 `127.0.0.1` 的 Streamable HTTP JSON-RPC 2.0 MCP 服务（端点 `/mcp`）。外部测试脚本通过 `Authorization: Bearer <token>` 发起 `POST` 请求，无需安装外部驱动即可观测状态、操控界面与执行录制重放。

完整工具参数表、默认值、取值范围与 `version: 1` replay 格式见 [references/tools.md](references/tools.md)。

## 接管会话（start 与 stop）

开始任何操控类测试前必须调用 `start`，测试结束（包括中途报错或异常退出）必须调用 `stop` 归还控制权，建议在测试脚本的 `try / finally` 块中调用 `stop`。

`start` 与 `stop` 均为无阻塞且幂等的工具，在 `GameBridge.submit` 中置于常规任务、重放与自动化任务阻塞检查之前执行，任何状态下都可立即响应：

- 连续调用 `start` 保持已激活状态，返回当前 `ControlSession` 状态对象。
- 连续调用 `stop` 保持未激活状态，返回当前 `ControlSession` 状态对象。
- 两个工具的 `record` 均为 `false`，不可写入 `version: 1` replay 步骤。

接管激活期间生效的行为：

- 失焦不暂停：拦截 `Minecraft.pauseIfInactive()` 并刷新活跃时间戳，窗口失去焦点不会自动弹出暂停菜单，也不会修改磁盘上的 `options.txt`。
- 拦截真实用户键鼠与输入法事件：拒绝物理鼠标移动、点击、滚轮、文件拖放、位置重同步以及真实键盘、字符、文本输入与 IME 预编辑事件，仅放行 Rosmarinum 合成输入作用域内的操作。
- 禁止底层捕获与强移物理鼠标：启动时立即解除已有相对鼠标模式与窗口鼠标锁定，接管期间阻止开启相对鼠标模式、窗口鼠标范围锁定及强制将物理光标移回窗口中心。
- 保持系统默认鼠标光标可见：接管期间阻止输入类型切换隐藏系统光标，并将窗口系统光标固定为默认箭头样式。
- GUI 顶层平滑 SDF 虚拟光标：当存在打开的 `Screen` 且已获取光标坐标时，在所有界面、Tooltip、Toast 与调试叠加层之上绘制抗锯齿 SDF 虚拟光标；点击触发双环渐变脉冲与轻微按压缩放，滚轮触发旁侧波纹提示；`screenshot` 与 `screenshot_ui` 截取的画面包含该光标。

`stop` 释放全部按住的按键与虚拟状态，退出接管并归还控制权；仅在窗口处于聚焦状态、无打开界面且接管前逻辑上已抓鼠时才恢复游戏内抓鼠，否则同步物理鼠标位置。

调用 `status` 时返回的 JSON 中包含 `control` 对象，字段如下：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `active` | boolean | 当前是否处于接管会话中。 |
| `cursor_x` | number | 平滑插值后的虚拟光标 GUI X 坐标；`has_position` 为 `false` 时为 `0`。 |
| `cursor_y` | number | 平滑插值后的虚拟光标 GUI Y 坐标；`has_position` 为 `false` 时为 `0`。 |
| `pressed` | boolean | 合成鼠标按键当前是否处于按下状态。 |
| `has_position` | boolean | 当前会话是否已记录有效虚拟光标坐标。 |

## 配置与连接

### 配置文件与端口覆盖

客户端配置由 AnvilLib Config 管理，文件位于 `<gameDir>/config/rosmarinum-client.toml`，为无表头的顶层键值配置：

```toml
enabled = true
port = 4723
```

覆盖与运行文件规则：

- `enabled`：是否在客户端启动时开启本地 MCP 服务，默认 `true`。
- `port`：监听端口，默认 `4723`；设为 `0` 时由系统分配临时端口，并将实际端口写入 `<gameDir>/config/rosmarinum/mcp-port`。
- 启动客户端时可通过 JVM 系统属性 `-Drosmarinum.port=<port>` 或 Gradle 属性 `-ProsmarinumPort=<port>` 覆盖 `config/rosmarinum-client.toml` 中的 `port`（有效范围 `0..65535`）。
- 鉴权令牌文件位于 `<gameDir>/config/rosmarinum/mcp-token`，首次启动自动生成，格式为 32 到 128 位 `[A-Za-z0-9_-]` 字符串。
- 录制文件目录位于 `<gameDir>/config/rosmarinum/replays/`。

### HTTP 与鉴权要求

- 地址固定为 `http://127.0.0.1:<port>/mcp`，仅接受 `POST` 请求。
- 必须携带请求头 `Authorization: Bearer <token>` 和 `Content-Type: application/json`。
- 禁止携带 `Origin` 请求头；服务端检测到 `Origin` 会直接返回 `403`。
- 若客户端传递 `MCP-Protocol-Version`，仅接受 `2024-11-05`、`2025-03-26`、`2025-06-18`、`2025-11-25`。
- 单次请求体上限为 2 MiB，并发上限为 8，单次工具执行超时 90 秒。
- JSON-RPC 方法支持 `initialize`、`ping`、`tools/list`、`tools/call`。

### 调用示例

PowerShell 5.1（读取令牌并按 UTF-8 解码响应正文，避免中文乱码）：

```powershell
$port = 4723; $token = (Get-Content -Raw 'run\config\rosmarinum\mcp-token').Trim(); $headers = @{ Authorization = "Bearer $token" }; $body = '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"start","arguments":{}}}'; $resp = Invoke-WebRequest -Method Post -Uri "http://127.0.0.1:$port/mcp" -Headers $headers -ContentType 'application/json' -Body ([Text.Encoding]::UTF8.GetBytes($body)) -UseBasicParsing; [Text.Encoding]::UTF8.GetString($resp.RawContentStream.ToArray())
```

当 `port = 0` 时，将 `$port` 替换为 `[int](Get-Content -Raw 'run\config\rosmarinum\mcp-port').Trim()`。

curl（单行命令）：

```bash
curl -sS -X POST "http://127.0.0.1:4723/mcp" -H "Authorization: Bearer $(cat run/config/rosmarinum/mcp-token)" -H "Content-Type: application/json" -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"status","arguments":{}}}'
```

## 标准测试工作流

1. 等待日志出现 `Rosmarinum MCP is listening at http://127.0.0.1:<port>/mcp`。
2. 调用 `start` 开启接管会话。
3. 调用 `status` 确认 `in_world`、`screen` 与 `control.active: true`。
4. 界面交互流程：
   - 先调用 `screenshot_ui`（`control_type` 取 `widget`、`slot` 或 `all`）或 `get_container` 获取 `screen`、`layout`、控件 `id` 及容器槽位的 `slot_signature`。
   - 调用 `click_ui` 点击目标控件；点击容器槽位时建议同时传入 `slot_signature`，防止物品变化后误点。
   - 文本输入框调用 `type_text`（可选 `clear: true` 与 `submit: true`）。
   - 需要检查最终视觉状态或悬停提示时调用 `screenshot`（返回 Base64 PNG，且包含虚拟光标）。
5. 世界内交互与验证流程：
   - 调用 `look` 对准坐标、偏航/俯仰角或实体 UUID。
   - 调用 `select_slot`、`key_input`、`mouse_input`、`run_command` 驱动操作。
   - 调用 `get_player`、`get_block`、`get_blocks`、`get_entities`、`get_chat` 观测结果，或使用 `assert_*` 轮询断言。
   - 长距离移动或批量挖掘耕种使用 `task`，完成后通过 `task`（`action: "status"`）轮询结果。
6. 录制重放流程：
   - 通过 `replay_start` 提交 `version: 1` 录制对象，轮询 `replay_status` 查看逐步结果，需要中止时调用 `replay_cancel`。
7. 测试结束（包括异常路径）调用 `stop` 退出接管并归还控制权。

## 客户端命令

在游戏聊天框中可执行以下命令：

- `/rosmarinum mcp`：显示当前本地 MCP 服务监听地址或已停止状态。
- `/rosmarinum list`：列出 `<gameDir>/config/rosmarinum/replays/` 下的 `.json` 录制文件名称。
- `/rosmarinum replay <name>`：启动指定录制文件（支持 Tab 补全，名称仅允许 1 到 64 位 `[A-Za-z0-9_-]`，文件上限 2 MiB）。
- `/rosmarinum status`：输出当前或最近一次重放的 JSON 报告。
- `/rosmarinum cancel`：取消当前正在运行的重放。

## 常见注意事项

- 无打开界面时 `status.screen` 与 `assert_screen` 的标识为 `"none"`，不要使用空字符串或 `null`。
- `mouse_input` 的 `scroll` 操作在打开界面时必须同时提供 `x`、`y`（GUI 缩放像素坐标）与 `scroll`；仅在无打开界面的世界状态下可省略 `x`、`y`。
- `Minecraft 1.21.1` 的界面鼠标事件（`click_ui`、`mouse_input` 的 `click` 与 `drag`）不接受非零 `modifiers`，传入非零值会返回参数错误；`key_input` 与世界内点击支持修饰键。
- 除 `start`、`stop`、`status`、`replay_status`、`replay_cancel`、`get_chat`、`return_to_title` 以及 `task` 的控制动作（`status`、`pause`、`paused`、`resume`、`cancel`）外，其他工具在存在执行中的动作或重放时会返回冲突错误。
- `task` 运行或暂停期间，仅放行只读观测类工具（`get_*`、`screenshot`、`screenshot_ui`）以及上述无阻塞控制工具，其余动作会返回错误。
- 可选参数传入 `null` 或空字符串 `""` 时，服务端在校验前会自动移除该字段并按缺省处理。
- 窗口关闭当前界面、点击切屏按钮或动作被取消时，合成鼠标按压状态会自动复位，无需手动补发松开操作。
- 排查问题时若需返回主界面并清空任务/重放，可调用 `return_to_title`（若正在连接服务器会报错拒绝）。
