package dev.anvilcraft.resource.rosmarinum.client;

import dev.anvilcraft.lib.v2.config.BoundedDiscrete;
import dev.anvilcraft.lib.v2.config.Comment;
import dev.anvilcraft.lib.v2.config.Config;
import dev.anvilcraft.lib.v2.config.ConfigScreenStyle;
import net.neoforged.fml.config.ModConfig;

/**
 * 迷迭香客户端配置，通过 AnvilLib Config 生成配置文件与游戏内配置界面。
 */
@Config(name = "rosmarinum", type = ModConfig.Type.CLIENT, screenStyle = ConfigScreenStyle.SIDEBAR)
public class RosmarinumClientConfig {
    public static final int DEFAULT_PORT = 4723;

    @Comment("Start the local HTTP MCP server on 127.0.0.1 for client observation, automation, and replay testing.")
    public boolean enabled = true;

    @Comment("Local TCP port for the MCP server (0 allocates an ephemeral port and writes config/rosmarinum/mcp-port). Overridden by -Drosmarinum.port.")
    @BoundedDiscrete(min = 0, max = 65535)
    public int port = DEFAULT_PORT;
}
