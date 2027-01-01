<div align="center">

<img src="docs/icon.png" width="256" height="256" alt="Rosmarinum icon">

# Rosmarinum

**A client-side Minecraft NeoForge mod for local MCP control, automation tasks, and recording/replay testing.**

English | [简体中文](README.zh_CN.md)

</div>

Rosmarinum embeds a loopback-only (`127.0.0.1`) Streamable HTTP JSON-RPC 2.0 MCP server inside the Minecraft client. External agents and test runners can inspect game state, drive keyboard, mouse, and UI interactions, run client-side automation tasks, and replay version 1 JSON recordings with step-by-step assertions.

## Naming

Rosmarinum (rosemary) traditionally symbolizes remembrance and recall. The mod captures client actions and assertions into reproducible JSON recordings and replays them step by step inside the game client.

## Client Configuration

Client configuration is managed through AnvilLib Config (`rosmarinum`, `ModConfig.Type.CLIENT`, stored in `config/rosmarinum-client.toml`):

| Option | Default | Description |
| --- | --- | --- |
| `enabled` | `true` | Start the local MCP server on client startup. |
| `port` | `4723` | Local TCP port (`0` allocates an ephemeral port and writes `config/rosmarinum/mcp-port`). |

Runtime data is stored under `config/rosmarinum/`:

- `mcp-token`: Auto-generated Bearer token file.
- `mcp-port`: Actual bound port written when configured port is `0`.
- `replays/`: Version 1 JSON recordings loaded by `/rosmarinum replay <name>`.

You can override the configured port with `-Drosmarinum.port=<port>` or Gradle property `-ProsmarinumPort=<port>`.

## MCP Tools

| Category | MCP Tools |
| --- | --- |
| Client control session (unfocused tick, real input lock, SDF cursor) | `start`, `stop` |
| Version, dimension, active screen, title return | `status`, `return_to_title` |
| PNG screenshots and numbered UI screenshots | `screenshot`, `screenshot_ui` |
| Camera aiming by point, yaw/pitch, or entity UUID | `look` |
| Loaded entities and block inspection | `get_entities`, `get_blocks`, `get_block` |
| Player vitals, equipment, effects, crosshair, inventory | `get_player` |
| Container slots and recent chat/overlay messages | `get_container`, `get_chat` |
| UI clicks, text input, keyboard, mouse, hotbar | `click_ui`, `type_text`, `key_input`, `mouse_input`, `select_slot` |
| Command execution with captured system feedback | `run_command` |
| Pathfinding, tunneling, mining, farming, following, elytra | `task` (`move_to`, `tunnel`, `mine`, `farm`, `follow`, `surface`, `elytra`, `status`, `pause`, `paused`, `resume`, `cancel`) |
| Explicit waits and polling assertions | `wait_ticks`, `assert_block`, `assert_player_position`, `assert_screen`, `assert_container_slot`, `assert_chat`, `assert_entity`, `assert_inventory` |
| In-mod recording replay, reporting, and cancellation | `replay_start`, `replay_status`, `replay_cancel` |

## Agent Skill

The repository ships a reusable skill at [skills/rosmarinum-minecraft-test/SKILL.md](skills/rosmarinum-minecraft-test/SKILL.md) (with full parameter and replay schema references in [skills/rosmarinum-minecraft-test/references/tools.md](skills/rosmarinum-minecraft-test/references/tools.md)). It covers `start`/`stop` control session rules, config and Bearer authentication, PowerShell/curl invocation examples, workflows, client commands, and cross-version notes.

## Client Commands

- `/rosmarinum mcp`: Print the active local MCP endpoint and server status.
- `/rosmarinum list`: List saved JSON recordings under `config/rosmarinum/replays/`.
- `/rosmarinum replay <name>`: Start replaying a saved recording (with tab completion).
- `/rosmarinum status`: Print the JSON report for the current or latest replay.
- `/rosmarinum cancel`: Cancel an active replay.

## Environment

- Minecraft: `26.4.1`
- NeoForge: `26.4.1.7-beta`
- Java: `25`
- AnvilLib Config: `2.0.1+snapshot.825`
- Mod ID: `rosmarinum`

## Development

```bash
# Compile, test, and build
./gradlew build

# Run unit tests only
./gradlew test

# Launch client (optionally set -ProsmarinumPort=<port>)
./gradlew runClient
```

## License

This project is licensed under the MIT License. See [LICENSE](./LICENSE) for details.
