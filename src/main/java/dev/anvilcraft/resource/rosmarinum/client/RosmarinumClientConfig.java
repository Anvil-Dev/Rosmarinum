package dev.anvilcraft.resource.rosmarinum.client;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * 迷迭香客户端配置，使用 NeoForge 原生 ModConfigSpec 生成 config/rosmarinum-client.toml。
 */
public final class RosmarinumClientConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.IntValue PORT;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        ENABLED = builder
            .comment("Start the local HTTP MCP server on 127.0.0.1 for client observation, automation, and replay testing.")
            .translation("rosmarinum.configuration.enabled")
            .define("enabled", true);
        PORT = builder
            .comment("Local TCP port for the MCP server (0 allocates an ephemeral port and writes config/rosmarinum/mcp-port). Overridden by -Drosmarinum.port.")
            .translation("rosmarinum.configuration.port")
            .defineInRange("port", 4723, 0, 65535);
        SPEC = builder.build();
    }

    private RosmarinumClientConfig() {
    }
}
