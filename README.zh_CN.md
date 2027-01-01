<div align="center">

<img src="docs/icon.png" width="256" height="256" alt="迷迭香图标">

# 迷迭香（Rosmarinum）

**面向 Minecraft NeoForge 客户端的本地 MCP 操控、自动化任务与录制重放测试模组。**

[English](README.md) | 简体中文

</div>

Rosmarinum 在 Minecraft 客户端内嵌一个仅监听回环地址（`127.0.0.1`）的 Streamable HTTP JSON-RPC 2.0 MCP 服务，供外部智能体或测试工具观测游戏状态、模拟键鼠与界面交互、执行客户端自动化任务，并按步骤重放 JSON 录制文件以验证断言结果。

## 命名由来

迷迭香（Rosmarinum）在传统意象中象征记忆与回溯。本模组将客户端交互步骤与断言状态保存为可复现的 JSON 录制记录，并在客户端内逐步重放验证，使测试过程如同重温一段精确记忆。

## 客户端配置

客户端配置通过 AnvilLib Config 管理（`rosmarinum`，`ModConfig.Type.CLIENT`，配置文件位于 `config/rosmarinum-client.toml`）：

| 配置项 | 默认值 | 说明 |
| --- | --- | --- |
| `enabled` | `true` | 是否在客户端启动本地 MCP 服务。 |
| `port` | `4723` | 本地 MCP 服务端口（`0` 表示分配临时端口并写入 `config/rosmarinum/mcp-port`）。 |

运行目录位于 `config/rosmarinum/`：

- `mcp-token`：自动生成的 Bearer 鉴权令牌文件。
- `mcp-port`：当端口设为 `0` 时写入的实际监听端口文件。
- `replays/`：存放可供 `/rosmarinum replay <name>` 调用的 `version: 1` JSON 录制文件。

启动客户端时可通过 JVM 参数 `-Drosmarinum.port=<port>` 或 Gradle 属性 `-ProsmarinumPort=<port>` 覆盖配置文件中的监听端口。

## MCP 工具

| 能力 | MCP 工具 |
| --- | --- |
| 客户端接管会话（失焦不暂停、锁定真实键鼠、SDF 虚拟光标） | `start`、`stop` |
| 版本、维度、当前界面与返回主界面 | `status`、`return_to_title` |
| PNG 截图与带控件编号的界面截图 | `screenshot`、`screenshot_ui` |
| 视角转向坐标、偏航/俯仰角或实体 UUID | `look` |
| 区域内已加载实体与方块查询 | `get_entities`、`get_blocks`、`get_block` |
| 玩家状态、装备、效果、准星目标与背包 | `get_player` |
| 读取容器槽位与最近聊天/覆盖提示 | `get_container`、`get_chat` |
| 控件点击、文本输入、键盘、鼠标与快捷栏切换 | `click_ui`、`type_text`、`key_input`、`mouse_input`、`select_slot` |
| 执行命令并收集系统反馈 | `run_command` |
| 客户端寻路、挖掘、隧道、耕种、跟随与鞘翅飞行 | `task`（`move_to`、`tunnel`、`mine`、`farm`、`follow`、`surface`、`elytra`、`status`、`pause`、`paused`、`resume`、`cancel`） |
| 显式等待与状态断言 | `wait_ticks`、`assert_block`、`assert_player_position`、`assert_screen`、`assert_container_slot`、`assert_chat`、`assert_entity`、`assert_inventory` |
| 客户端录制重放、状态查询与取消 | `replay_start`、`replay_status`、`replay_cancel` |

## Agent Skill

仓库内置客户端测试技能文档 [skills/rosmarinum-minecraft-test/SKILL.md](skills/rosmarinum-minecraft-test/SKILL.md)，完整工具参数表与 `version: 1` replay 格式见 [skills/rosmarinum-minecraft-test/references/tools.md](skills/rosmarinum-minecraft-test/references/tools.md)，涵盖 `start`/`stop` 接管会话约束、配置与 Bearer 鉴权、PowerShell 与 curl 调用示例、测试流程、客户端命令及跨版本注意事项。

## 客户端命令

- `/rosmarinum mcp`：查看当前本地 MCP 服务监听地址与运行状态。
- `/rosmarinum list`：列出 `config/rosmarinum/replays/` 下的所有 JSON 录制文件。
- `/rosmarinum replay <name>`：启动指定名称的录制重放（支持 Tab 补全）。
- `/rosmarinum status`：输出当前或最近一次重放的 JSON 报告。
- `/rosmarinum cancel`：取消正在运行的重放。

## 环境信息

- Minecraft：`26.4.1`
- NeoForge：`26.4.1.7-beta`
- Java：`25`
- AnvilLib Config：`2.0.1+snapshot.825`
- Mod ID：`rosmarinum`

## 开发指南

```bash
# 编译、测试并构建
./gradlew build

# 仅运行单元测试
./gradlew test

# 启动客户端（可选通过 -ProsmarinumPort 指定端口）
./gradlew runClient
```

## 许可证

本项目采用 MIT 许可证发布，详情见 [LICENSE](./LICENSE)。
