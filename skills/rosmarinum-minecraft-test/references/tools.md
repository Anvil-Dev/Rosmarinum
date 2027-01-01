# Rosmarinum MCP 工具与录制格式参考

本文档与 `src/main/resources/rosmarinum/tools.json` 及 `GameBridge` 实现一一对应。所有工具参数对象默认 `additionalProperties: false`；带有 `oneOf` 空字符串分支的可选字段在传入 `""` 或 `null` 时按未提供处理。

## 通用约定

- 坐标对象 `position`、`from`、`to`：`get_entities`、`assert_entity`、`assert_player_position`、`look.target` 为 `number`；`get_block`、`get_blocks`、`assert_block`、`task.position`、`task.from`、`task.to` 为 `integer`。
- 便携修饰键位掩码 `modifiers`：`shift = 1`，`control = 2`，`alt = 4`，`super = 8`，组合时按位相加（`0..15`）。
- 鼠标按钮 `button`：`0` 左键，`1` 右键，`2` 中键。
- `record` 为 `true` 的工具可直接放入 `version: 1` 录制步骤；`task` 仅 `recordActions` 列出的动作可录制。
- `task` 的 `action` 允许带前导 `#`（如 `#move_to`）。

## 会话与状态工具

| 工具 | 可录制 | 参数 | 说明 |
| --- | --- | --- | --- |
| `start` | 否 | 无 | 无阻塞幂等启动接管会话，失焦不暂停、拦截真实键鼠与 IME、解除捕获并保持系统默认光标可见、在 GUI 顶层显示平滑 SDF 虚拟光标；返回 `ControlSession.statusJson()`。 |
| `stop` | 否 | 无 | 无阻塞幂等退出接管会话，释放按住的按键、归还控制权（仅窗口聚焦且无界面且原已抓鼠时恢复抓鼠）；返回 `ControlSession.statusJson()`。 |
| `status` | 否 | 无 | 无阻塞返回 `minecraft`、`in_world`、`screen`（无界面为 `"none"`）、`dimension`（在世界内时）与 `control`（`active`、`cursor_x`、`cursor_y`、`pressed`、`has_position`）。 |
| `return_to_title` | 否 | 无 | 无阻塞取消执行中动作与重放、重置自动化任务、释放按键、断开世界并返回标题界面（正在连接服务器时拒绝）。 |

## 观测与截图工具

| 工具 | 可录制 | 参数 | 说明 |
| --- | --- | --- | --- |
| `screenshot` | 否 | 无 | 截取当前客户端帧 PNG（接管且有打开界面时包含 SDF 虚拟光标）。 |
| `screenshot_ui` | 否 | `control_type`* (`widget` / `slot` / `all`) | 截取当前界面并绘制控件编号，同时返回 `screen`、`title`、`layout`、`controls`（槽位含 `item`、`label`、`count`、`lore`、`area`、`slot_signature`）。 |
| `get_entities` | 否 | `from`*, `to`* (`number` 三维点), `type`, `name` | 查询与包围盒相交的已加载实体（最多 500 条并返回 `truncated`）。`type` 为精确注册 ID，`name` 为大小写不敏感子串。 |
| `get_block` | 否 | `position`* (`integer` 三维坐标) | 读取已加载方块的状态属性与方块实体 SNBT（`block_entity_snbt`）。 |
| `get_blocks` | 否 | `from`*, `to`* (`integer`), `exclude_air`, `block` | 扫描闭区间方块（体积上限 `4096`），返回 `blocks` 与 `total_scanned`。 |
| `get_player` | 否 | 无 | 读取本地玩家位置、朝向、生命值、饥饿度、饱和度、经验、状态标志、维度、游戏模式、装备、药水效果、准星目标与背包列表。 |
| `get_container` | 否 | 无 | 不截图读取当前容器标题、手持物 `carried` 与带 `slot_signature` 的编号槽位清单。 |
| `get_chat` | 否 | `since_seq` (>=0), `limit` (1..200), `contains`, `include_overlay` | 无阻塞读取最近捕获的聊天与可选 action bar 消息，返回 `latest_seq` 与 `messages`。 |

带 `*` 号的参数为必填。

## 操控工具

| 工具 | 可录制 | 参数 | 说明 |
| --- | --- | --- | --- |
| `look` | 是 | `target` / `yaw`+`pitch` (`pitch` -90..90) / `entity_uuid` | 严格三选一，将玩家视角转向指定点、角度或已加载实体眼睛位置。 |
| `click_ui` | 是 | `control_type`*, `id`* (>=1), `screen`*, `layout`*, `slot_signature`, `button` (0..2), `modifiers` (0..15), `double_click` | 点击 `screenshot_ui` 或 `get_container` 返回的编号控件；点击容器槽位建议传入 `slot_signature`。 |
| `key_input` | 是 | `key`*, `ticks` (1..100, 默认 1), `modifiers` (0..15) | 按下并保持指定键名（如 `W`、`SPACE`、`ESCAPE`、`LEFT_SHIFT`、`F3`），随后释放。 |
| `type_text` | 是 | `text`* (1..512 字符, 不含 CR/LF/NUL), `clear` (默认 false), `submit` (默认 false) | 向当前打开界面中聚焦的输入框输入文本；可选先执行 Ctrl+A 退格清空及末尾按回车提交。 |
| `mouse_input` | 是 | `action`* (`click`/`drag`/`scroll`/`move`), `button`, `x`, `y`, `to_x`, `to_y`, `scroll` (-20..20), `ticks` (1..100), `modifiers` (0..15) | 按 `action` 执行 GUI 或世界鼠标操作；服务端会剔除不适用于当前 `action` 的字段（详见下方说明）。 |
| `select_slot` | 是 | `slot`* (0..8) | 切换快捷栏选中的槽位。 |
| `wait_ticks` | 是 | `ticks`* (1..1200) | 等待指定客户端刻数。 |
| `run_command` | 是 | `command`* (单行, 1..256 字符, 前导 `/` 可选), `wait_ticks` (1..200, 默认 30), `expect_feedback`, `early_return` (默认 false) | 在世界内以当前玩家权限发送一条命令并收集系统消息反馈；指定 `expect_feedback` 时要求反馈包含该大小写敏感子串。 |

`mouse_input` 各动作有效参数（其余字段在校验阶段自动移除）：

- `click`：`button`、`x`、`y`、`ticks`（仅世界内点击使用）、`modifiers`（仅 GUI 点击使用；1.21.1 须为 `0`）。
- `drag`：`button`、`x`、`y`、`to_x`、`to_y`、`modifiers`（仅 GUI；1.21.1 须为 `0`）。
- `scroll`：`x`、`y`（打开界面时必填）、`scroll`（必填）。
- `move`：`x`、`y`（打开界面时必填）。

## 断言工具

| 工具 | 可录制 | 参数 | 说明 |
| --- | --- | --- | --- |
| `assert_block` | 是 | `position`*, `block`*, `properties`, `block_entity_contains`, `wait_ticks` (0..200, 默认 0) | 断言方块 ID、可选状态属性键值对及方块实体 SNBT 子串。 |
| `assert_player_position` | 是 | `position`*, `tolerance` (0..16, 默认 0.5), `wait_ticks` (0..200, 默认 0) | 断言本地玩家与目标点的欧氏距离不超过 `tolerance`。 |
| `assert_screen` | 是 | `screen`*, `title`, `title_contains`, `wait_ticks` (0..200, 默认 0) | 断言当前界面 ID（无界面为 `"none"`）以及可选精确标题或标题子串。 |
| `assert_container_slot` | 是 | `slot`* (>=0), `title`, `item`, `name`, `count` (>=0), `lore_contains`, `wait_ticks` (0..200, 默认 40) | 断言容器槽位内容；`item`、`name`、`count`、`lore_contains` 至少指定一项。 |
| `assert_chat` | 是 | `contains`* (非空白), `since_seq` (>=0), `lookback_ticks` (0..1200, 默认 20), `wait_ticks` (0..200, 默认 40), `include_overlay` (默认 true) | 等待包含指定大小写敏感子串的聊天或覆盖消息。 |
| `assert_entity` | 是 | `from`*, `to`*, `type`, `name`, `min_count` (0..500), `max_count` (0..500), `wait_ticks` (0..200, 默认 0) | 断言包围盒内匹配实体数量；`min_count` 不可大于 `max_count`。 |
| `assert_inventory` | 是 | `item`*, `name`, `slot` (0..40), `min_count`, `max_count`, `wait_ticks` (0..200, 默认 0) | 断言玩家背包（含装备或指定单槽）中物品数量；`min_count` 不可大于 `max_count`。 |

## 自动化任务（task）

`task` 同一时间只运行一个自动化任务。`status`、`pause`、`paused`、`resume`、`cancel` 为无阻塞控制动作，不可录制；以下 7 个业务动作可写入 `version: 1` replay：

| 动作 | 必填参数 | 可选参数 |
| --- | --- | --- |
| `move_to` | `position` (`integer`) | `timeout_ticks` (1..24000) |
| `elytra` | `position` (`integer`) | `timeout_ticks` (1..24000) |
| `tunnel` | 无 | `direction` (`north`/`south`/`east`/`west`), `length` (1..64, 默认 8), `timeout_ticks` |
| `mine` | `block` | `from`+`to` 或 `radius` (1..24, 默认 12), `count` (1..128, 默认 16), `timeout_ticks` |
| `farm` | `replant`/`till` 时必填 `crop` | `from`+`to` 或 `radius` (1..24, 默认 12), `crop` (`wheat`/`carrots`/`potatoes`/`beetroots`/`nether_wart`), `farm_mode` (`harvest`/`replant`/`till`, 默认 `harvest`), `count` (1..128, 默认 16), `timeout_ticks` |
| `follow` | `entity_uuid` | `distance` (1.5..16, 默认 3), `duration_ticks` (1..24000, 默认 600), `timeout_ticks` |
| `surface` | 无 | `timeout_ticks` (1..24000) |

注意：`from` 与 `to` 必须同时提供，且不可与 `radius` 同时使用。

## 录制重放工具与 version 1 格式

| 工具 | 可录制 | 参数 | 说明 |
| --- | --- | --- | --- |
| `replay_start` | 否 | `recording`*, `allow_dimension_change` (默认 false) | 启动 `version: 1` 录制重放，遇首个失败步骤立即停止。 |
| `replay_status` | 否 | 无 | 无阻塞查询当前或最近一次重放报告（`state`：`idle`/`running`/`passed`/`failed`/`cancelled`，含 `total`、`completed`、`duration_ms`、`steps`、可选 `error` 与 `failure_context`）。 |
| `replay_cancel` | 否 | 无 | 无阻塞取消正在运行的重放并返回最新报告。 |

`version: 1` 录制文件格式约束（`GameBridge.parseReplay`）：

- 顶层 `version` 必须为整数 `1`。
- `steps` 必须为非空数组，长度 `1..500`。
- 可选 `name`（默认 `"recording"`）与 `dimension`（若指定，启动重放时必须与当前维度一致）。
- 每步必须包含字符串 `tool` 与对象 `arguments`，且通过 `ToolCatalog.validate` 与 `ToolCatalog.replayable` 校验。

示例：

```json
{
  "version": 1,
  "name": "open-inventory-check",
  "dimension": "minecraft:overworld",
  "steps": [
    {
      "tool": "run_command",
      "arguments": {
        "command": "/time set day",
        "expect_feedback": "Set the time",
        "early_return": true
      }
    },
    {
      "tool": "key_input",
      "arguments": {
        "key": "E",
        "ticks": 1
      }
    },
    {
      "tool": "assert_screen",
      "arguments": {
        "screen": "net.minecraft.client.gui.screens.inventory.InventoryScreen",
        "wait_ticks": 20
      }
    }
  ]
}
```
