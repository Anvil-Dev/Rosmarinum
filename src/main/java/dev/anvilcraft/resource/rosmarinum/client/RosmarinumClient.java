package dev.anvilcraft.resource.rosmarinum.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.anvilcraft.lib.v2.config.ConfigManager;
import dev.anvilcraft.resource.rosmarinum.Rosmarinum;
import dev.anvilcraft.resource.rosmarinum.client.render.LlmCursorRenderer;
import dev.anvilcraft.resource.rosmarinum.mcp.GameBridge;
import dev.anvilcraft.resource.rosmarinum.mcp.McpServer;
import dev.anvilcraft.resource.rosmarinum.mcp.Platform;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.jspecify.annotations.Nullable;

/**
 * 迷迭香客户端入口，负责注册 AnvilLib 配置、管理本地 MCP 服务生命周期并注册客户端命令。
 */
public final class RosmarinumClient {
    private static final String PORT_PROPERTY = "rosmarinum.port";
    private static final Path DATA_DIR = FMLPaths.CONFIGDIR.get().resolve(Rosmarinum.MOD_ID);

    private static @Nullable RosmarinumClientConfig config;
    private static @Nullable GameBridge bridge;
    private static @Nullable McpServer server;
    private static String modVersion = "0.0.1";
    private static boolean initialized;
    private static int activeConfiguredPort = -1;
    private static boolean reloadRequested;
    private static boolean shutdownHookRegistered;

    private RosmarinumClient() {
    }

    public static void init(IEventBus modEventBus, ModContainer modContainer) {
        modVersion = modContainer.getModInfo().getVersion().toString();
        config = ConfigManager.register(Rosmarinum.MOD_ID, RosmarinumClientConfig::new);
        modEventBus.addListener(RosmarinumClient::onConfigReload);
        LlmCursorRenderer.init(modEventBus);
        NeoForge.EVENT_BUS.addListener(RosmarinumClient::tick);
        NeoForge.EVENT_BUS.addListener(RosmarinumClient::frame);
        NeoForge.EVENT_BUS.addListener(RosmarinumClient::systemChat);
        NeoForge.EVENT_BUS.addListener(RosmarinumClient::playerChat);
        NeoForge.EVENT_BUS.addListener(RosmarinumClient::commands);
    }

    public static RosmarinumClientConfig config() {
        RosmarinumClientConfig current = config;
        if (current != null) {
            return current;
        }
        return new RosmarinumClientConfig();
    }

    private static void onConfigReload(ModConfigEvent.Reloading event) {
        if (!Rosmarinum.MOD_ID.equals(event.getConfig().getModId())) {
            return;
        }
        reloadRequested = true;
    }

    private static void tick(ClientTickEvent.Post event) {
        if (!initialized) {
            initialized = true;
            bridge = new GameBridge(Minecraft.getInstance());
            ensureReplaysDirectory();
            syncServerState();
        } else if (reloadRequested) {
            reloadRequested = false;
            syncServerState();
        }
        if (bridge != null) {
            bridge.tick();
        }
    }

    private static void ensureReplaysDirectory() {
        try {
            Files.createDirectories(DATA_DIR.resolve("replays"));
        } catch (IOException failure) {
            Rosmarinum.LOGGER.error("Could not create replays directory {}", DATA_DIR.resolve("replays"), failure);
        }
    }

    private static synchronized void syncServerState() {
        GameBridge currentBridge = bridge;
        if (currentBridge == null) {
            return;
        }
        RosmarinumClientConfig currentConfig = config();
        if (!currentConfig.enabled) {
            stopServer();
            return;
        }
        int desiredPort;
        try {
            desiredPort = resolvePort(currentConfig);
        } catch (IllegalArgumentException failure) {
            Rosmarinum.LOGGER.error("Could not start Rosmarinum MCP server", failure);
            return;
        }
        if (server != null && activeConfiguredPort == desiredPort) {
            return;
        }
        stopServer();
        try {
            Files.createDirectories(DATA_DIR.resolve("replays"));
            McpServer started = new McpServer(desiredPort, readToken(), modVersion, currentBridge);
            server = started;
            activeConfiguredPort = desiredPort;
            registerShutdownHook();
            if (desiredPort == 0) {
                writePortFile(started.port());
            }
            Rosmarinum.LOGGER.info("Rosmarinum MCP is listening at http://127.0.0.1:{}/mcp", started.port());
        } catch (IOException | IllegalArgumentException failure) {
            Rosmarinum.LOGGER.error("Could not start Rosmarinum MCP server", failure);
        }
    }

    private static int resolvePort(RosmarinumClientConfig currentConfig) {
        int port = System.getProperty(PORT_PROPERTY) == null
            ? currentConfig.port
            : Integer.getInteger(PORT_PROPERTY, -1);
        if (port < 0 || port > 65535) {
            throw new IllegalArgumentException("Invalid Rosmarinum MCP port: " + port);
        }
        return port;
    }

    private static void writePortFile(int actualPort) throws IOException {
        Path portFile = DATA_DIR.resolve("mcp-port");
        Path tmpFile = Files.createTempFile(DATA_DIR, "mcp-port-", ".tmp");
        try {
            Files.writeString(tmpFile, Integer.toString(actualPort));
            try {
                Files.move(tmpFile, portFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tmpFile, portFile, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(tmpFile);
        }
    }

    private static void registerShutdownHook() {
        if (shutdownHookRegistered) {
            return;
        }
        shutdownHookRegistered = true;
        Runtime.getRuntime().addShutdownHook(new Thread(RosmarinumClient::stopServer, "Rosmarinum MCP shutdown"));
    }

    private static synchronized void stopServer() {
        McpServer current = server;
        if (current != null) {
            server = null;
            activeConfiguredPort = -1;
            current.close();
            Rosmarinum.LOGGER.info("Rosmarinum MCP server stopped");
        }
    }

    private static void systemChat(ClientChatReceivedEvent.System event) {
        if (bridge != null) {
            bridge.systemChat(event.getMessage(), event.isOverlay());
        }
    }

    private static void playerChat(ClientChatReceivedEvent.Player event) {
        if (bridge != null) {
            bridge.playerChat(event.getMessage());
        }
    }

    private static void frame(RenderFrameEvent.Post event) {
        LlmCursorRenderer.render(Minecraft.getInstance());
        if (bridge != null) {
            bridge.frame();
        }
    }

    private static String readToken() throws IOException {
        Path path = DATA_DIR.resolve("mcp-token");
        if (Files.notExists(path)) {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            try {
                if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                    Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
                } else {
                    Files.createFile(path);
                }
                Files.writeString(path, Base64.getUrlEncoder().withoutPadding().encodeToString(random) + "\n");
            } catch (FileAlreadyExistsException ignored) {
                // 另一客户端实例已并发创建令牌文件。
            }
        }
        String token = Files.readString(path).strip();
        if (!token.matches("[A-Za-z0-9_-]{32,128}")) {
            throw new IOException("Invalid Rosmarinum MCP token file");
        }
        return token;
    }

    private static void commands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(Rosmarinum.MOD_ID)
            .then(Commands.literal("mcp").executes(context -> {
                McpServer current = server;
                if (current == null) {
                    context.getSource().sendSuccess(() -> Component.literal("Rosmarinum MCP is stopped."), false);
                } else {
                    context.getSource().sendSuccess(
                        () -> Component.literal("Rosmarinum MCP is listening at http://127.0.0.1:" + current.port() + "/mcp"),
                        false
                    );
                }
                return 1;
            }))
            .then(Commands.literal("status").executes(context -> {
                GameBridge current = bridge;
                if (current == null) {
                    context.getSource().sendFailure(Component.literal("Rosmarinum bridge is not initialized"));
                    return 0;
                }
                context.getSource().sendSuccess(() -> Component.literal(current.replayReport().toString()), false);
                return 1;
            }))
            .then(Commands.literal("list").executes(context -> {
                Path replays = DATA_DIR.resolve("replays");
                try {
                    Files.createDirectories(replays);
                    String listing;
                    try (Stream<Path> files = Files.list(replays)) {
                        listing = files
                            .filter(Files::isRegularFile)
                            .map(path -> path.getFileName().toString())
                            .filter(name -> name.endsWith(".json"))
                            .map(name -> name.substring(0, name.length() - 5))
                            .sorted()
                            .reduce((a, b) -> a + ", " + b)
                            .orElse("(none)");
                    }
                    context.getSource().sendSuccess(() -> Component.literal("Replays: " + listing), false);
                    return 1;
                } catch (IOException failure) {
                    context.getSource().sendFailure(Component.literal("Could not list recordings: " + failure.getMessage()));
                    return 0;
                }
            }))
            .then(Commands.literal("cancel").executes(context -> {
                GameBridge current = bridge;
                if (current == null) {
                    context.getSource().sendFailure(Component.literal("Rosmarinum bridge is not initialized"));
                    return 0;
                }
                current.submit("replay_cancel", new JsonObject()).thenAccept(result -> {
                    if (result.failed()) {
                        context.getSource().sendFailure(Component.literal(result.data().get("error").getAsString()));
                    } else {
                        context.getSource().sendSuccess(() -> Component.literal(result.data().toString()), false);
                    }
                });
                return 1;
            }))
            .then(Commands.literal("replay").then(Commands.argument("name", StringArgumentType.word())
                .suggests(Platform.suggestions(builder -> {
                    Path replays = DATA_DIR.resolve("replays");
                    if (Files.isDirectory(replays)) {
                        try (Stream<Path> files = Files.list(replays)) {
                            files.filter(Files::isRegularFile)
                                .map(path -> path.getFileName().toString())
                                .filter(name -> name.endsWith(".json"))
                                .map(name -> name.substring(0, name.length() - 5))
                                .filter(name -> name.matches("[A-Za-z0-9_-]{1,64}"))
                                .sorted()
                                .forEach(builder::suggest);
                        } catch (IOException failure) {
                            Rosmarinum.LOGGER.debug("Failed to list replays for command suggestion", failure);
                        }
                    }
                }))
                .executes(context -> {
                    GameBridge current = bridge;
                    if (current == null) {
                        context.getSource().sendFailure(Component.literal("Rosmarinum bridge is not initialized"));
                        return 0;
                    }
                    String name = StringArgumentType.getString(context, "name");
                    if (!name.matches("[A-Za-z0-9_-]{1,64}")) {
                        context.getSource().sendFailure(Component.literal("Invalid recording name"));
                        return 0;
                    }
                    Path file = DATA_DIR.resolve("replays").resolve(name + ".json");
                    try {
                        if (Files.size(file) > 2 * 1024 * 1024) {
                            throw new IOException("Recording is too large");
                        }
                        var args = new JsonObject();
                        args.add("recording", JsonParser.parseString(Files.readString(file)));
                        current.submit("replay_start", args).thenAccept(result -> {
                            if (result.failed()) {
                                context.getSource().sendFailure(Component.literal(result.data().get("error").getAsString()));
                            } else {
                                context.getSource().sendSuccess(
                                    () -> Component.literal("Replay started: " + name + ". Use /rosmarinum status for results."),
                                    false
                                );
                            }
                        });
                        return 1;
                    } catch (IOException | RuntimeException failure) {
                        context.getSource().sendFailure(Component.literal("Could not open recording " + name + ": " + failure.getMessage()));
                        return 0;
                    }
                }))));
    }
}
