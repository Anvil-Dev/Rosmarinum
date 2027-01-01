package dev.anvilcraft.resource.rosmarinum.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import dev.anvilcraft.resource.rosmarinum.Rosmarinum;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/**
 * 客户端渲染/主线程与本地 MCP 服务端之间的调度桥，负责串行化工具调用与重放状态机。
 */
public final class GameBridge {
    private final Minecraft client;
    private final GameUi ui;
    private final Controls controls;
    private final WorldTools world;
    private final Automation automation;
    private final CommandFeedback commandFeedback;
    private final ChatLog chatLog = new ChatLog();
    private @Nullable Pending pending;
    private @Nullable Replay replay;
    private long tick;
    private long frameCount;

    public GameBridge(Minecraft client) {
        this.client = client;
        this.ui = new GameUi(client);
        this.controls = new Controls(client, ui, () -> frameCount);
        this.world = new WorldTools(client);
        this.automation = new Automation(client, world);
        this.commandFeedback = new CommandFeedback(client);
    }

    public CompletableFuture<ToolResult> submit(String name, JsonObject args) {
        var result = new CompletableFuture<ToolResult>();
        startOnClient(() -> {
            if (result.isCancelled()) {
                return;
            }
            try {
                ToolCatalog.validate(name, args);
                var arguments = new Arguments(args);
                if (name.equals("start")) {
                    ControlSession.start(client);
                    result.complete(ToolResult.ok(ControlSession.statusJson()));
                } else if (name.equals("stop")) {
                    ControlSession.stop(client);
                    result.complete(ToolResult.ok(ControlSession.statusJson()));
                } else if (name.equals("replay_status")) {
                    result.complete(ToolResult.ok(replayReport()));
                } else if (name.equals("replay_cancel")) {
                    result.complete(ToolResult.ok(cancelReplay()));
                } else if (name.equals("status")) {
                    result.complete(ToolResult.ok(world.status()));
                } else if (name.equals("get_chat")) {
                    result.complete(ToolResult.ok(chatLog.query(arguments)));
                } else if (name.equals("return_to_title")) {
                    result.complete(ToolResult.ok(returnToTitle()));
                } else if (name.equals("task") && Automation.control(Automation.action(arguments))) {
                    result.complete(ToolResult.ok(automation.command(Automation.action(arguments))));
                } else if (pending != null || (replay != null && !replay.done())) {
                    result.complete(ToolResult.error("Another game action or replay is running"));
                } else if (automation.busy() && !observable(name)) {
                    result.complete(ToolResult.error("A task is running or paused; wait for it or cancel it first"));
                } else if (name.equals("task")) {
                    automation.start(arguments);
                    result.complete(ToolResult.ok(automation.report()));
                } else if (name.equals("replay_start")) {
                    replay = parseReplay(args.getAsJsonObject("recording"), arguments.bool("allow_dimension_change", false));
                    result.complete(ToolResult.ok(replayReport()));
                } else {
                    begin(name, arguments, result);
                }
            } catch (RuntimeException failure) {
                result.complete(error(failure));
            }
        }, result);
        return result;
    }

    private static boolean observable(String name) {
        return name.startsWith("get_") || name.equals("screenshot") || name.equals("screenshot_ui");
    }

    private void startOnClient(Runnable action, CompletableFuture<ToolResult> future) {
        try {
            client.execute(action);
        } catch (RuntimeException failure) {
            future.complete(error(failure));
        }
    }

    public void tick() {
        tick++;
        automation.tick();
        if (pending != null) {
            if (pending.result.isCancelled()) {
                cancelPending();
                return;
            }
            try {
                ToolResult result = pending.task.tick();
                if (result != null) {
                    finish(result);
                }
            } catch (RuntimeException failure) {
                finish(error(failure));
            }
            return;
        }
        if (replay == null || replay.done() || replay.nextTick > tick) {
            return;
        }
        if (client.level != replay.level || client.player != replay.player) {
            if (!replay.allowDimensionChange) {
                failReplay(replay, "World or local player changed during replay");
                return;
            }
            if (client.getConnection() == null) {
                failReplay(replay, "Lost Minecraft connection during replay");
                return;
            }
            if (client.level == null || client.player == null) {
                if (++replay.waitLoadTicks > 200) {
                    failReplay(replay, "Timed out waiting for world or player to load after dimension change");
                }
                return;
            }
            replay.level = client.level;
            replay.player = client.player;
            replay.waitLoadTicks = 0;
        } else {
            replay.waitLoadTicks = 0;
        }
        Replay activeReplay = replay;
        Step step = activeReplay.steps.get(activeReplay.results.size());
        long stepStartTick = tick;
        long stepStartNanos = System.nanoTime();
        var result = new CompletableFuture<ToolResult>();
        result.thenAccept(outcome -> {
            if (replay != activeReplay) {
                return;
            }
            JsonObject row = new JsonObject();
            row.addProperty("index", activeReplay.results.size() + 1);
            row.addProperty("tool", step.name);
            row.add("result", outcome.data());
            row.addProperty("passed", !outcome.failed());
            row.addProperty("duration_ticks", Math.max(0L, tick - stepStartTick));
            row.addProperty("duration_ms", Math.max(0L, (System.nanoTime() - stepStartNanos) / 1_000_000L));
            activeReplay.results.add(row);
            if (activeReplay.cancelled) {
                return;
            }
            if (outcome.failed()) {
                String message = outcome.data() != null && outcome.data().has("error")
                    ? outcome.data().get("error").getAsString()
                    : "Step " + activeReplay.results.size() + " failed";
                failReplay(activeReplay, message);
            } else if (activeReplay.results.size() == activeReplay.steps.size()) {
                activeReplay.finishedAtNanos = System.nanoTime();
            }
            activeReplay.nextTick = tick + 1;
        });
        try {
            begin(step.name, new Arguments(step.arguments), result);
        } catch (RuntimeException failure) {
            result.complete(error(failure));
        }
    }

    public void systemChat(Component message, boolean overlay) {
        chatLog.record(tick, "system", message, overlay);
        commandFeedback.record(message, overlay);
    }

    public void playerChat(Component message) {
        chatLog.record(tick, "player", message, false);
    }

    public void frame() {
        frameCount++;
        ControlSession.advanceFrame();
        ui.frame();
    }

    private JsonObject returnToTitle() {
        if (Platform.screen(client) instanceof ConnectScreen) {
            throw new IllegalStateException("Minecraft is still connecting to a server");
        }
        if (pending != null) {
            finish(ToolResult.error("Minecraft instance released"));
        }
        replay = null;
        automation.reset();
        KeyMapping.releaseAll();
        if (!(Platform.screen(client) instanceof TitleScreen) || client.level != null || client.getConnection() != null) {
            Platform.returnToTitle(client);
        }
        return world.status();
    }

    private JsonObject cancelReplay() {
        if (replay != null && !replay.done()) {
            replay.cancelled = true;
            replay.finishedAtNanos = System.nanoTime();
            if (pending != null) {
                finish(ToolResult.error("Replay cancelled"));
            }
        }
        return replayReport();
    }

    private void failReplay(Replay target, String message) {
        target.failure = message;
        target.failureContext = captureFailureContext();
        target.finishedAtNanos = System.nanoTime();
    }

    private JsonObject captureFailureContext() {
        var context = new JsonObject();
        context.addProperty("screen", GameUi.screenId(Platform.screen(client)));
        boolean inWorld = client.level != null && client.player != null;
        context.addProperty("in_world", inWorld);
        if (inWorld) {
            context.addProperty("dimension", world.dimension());
            context.add("player_position", WorldTools.position(client.player.position()));
        }
        return context;
    }

    private void begin(String name, Arguments args, CompletableFuture<ToolResult> result) {
        GameTask task = switch (name) {
            case "screenshot" -> ui.screenshot(null);
            case "screenshot_ui" -> ui.screenshot(args.text("control_type"));
            case "get_container" -> {
                result.complete(ToolResult.ok(ui.layout("slot").metadata()));
                yield null;
            }
            case "get_chat" -> {
                result.complete(ToolResult.ok(chatLog.query(args)));
                yield null;
            }
            case "click_ui" -> controls.clickControl(args);
            case "type_text" -> controls.typeText(args);
            case "assert_container_slot" -> ui.assertSlot(args);
            case "assert_chat" -> chatLog.assertChat(args, () -> tick);
            case "assert_block" -> world.assertBlockTask(args);
            case "assert_player_position" -> world.assertPositionTask(args);
            case "assert_screen" -> world.assertScreenTask(args);
            case "assert_entity" -> world.assertEntityTask(args);
            case "assert_inventory" -> world.assertInventoryTask(args);
            case "key_input" -> controls.key(args);
            case "mouse_input" -> controls.mouse(args);
            case "run_command" -> commandFeedback.run(args);
            case "task" -> {
                var running = automation.start(args);
                yield () -> running.result;
            }
            case "look" -> after(1, world.execute(name, args));
            case "wait_ticks" -> after(args.integer("ticks"), new JsonObject());
            default -> {
                result.complete(ToolResult.ok(world.execute(name, args)));
                yield null;
            }
        };
        if (task != null) {
            pending = new Pending(result, task);
        }
    }

    private void finish(ToolResult outcome) {
        Pending completed = pending;
        pending = null;
        if (completed == null) {
            return;
        }
        try {
            completed.task.close();
        } catch (RuntimeException failure) {
            completed.result.complete(error(failure));
            return;
        }
        completed.result.complete(outcome);
    }

    private void cancelPending() {
        Pending cancelled = pending;
        pending = null;
        if (cancelled != null) {
            cancelled.task.close();
        }
    }

    private Replay parseReplay(JsonObject recording, boolean allowDimensionChange) {
        if (!new JsonPrimitive(1).equals(recording.get("version"))
            || !(recording.get("steps") instanceof JsonArray steps)
            || steps.isEmpty() || steps.size() > 500) {
            throw new IllegalArgumentException("Expected a version 1 recording with 1 to 500 steps");
        }
        world.player();
        if (recording.has("dimension") && !new JsonPrimitive(world.dimension()).equals(recording.get("dimension"))) {
            throw new IllegalStateException("Replay requires dimension " + recording.get("dimension") + "; current dimension is " + world.dimension());
        }
        var parsed = new ArrayList<Step>();
        for (JsonElement item : steps) {
            if (!(item instanceof JsonObject step)
                || !(step.get("tool") instanceof JsonPrimitive name) || !name.isString()
                || !(step.get("arguments") instanceof JsonObject rawArgs)) {
                throw new IllegalArgumentException("Invalid tool at step " + (parsed.size() + 1));
            }
            String tool = name.getAsString();
            try {
                ToolCatalog.validate(tool, rawArgs);
                if (!ToolCatalog.replayable(tool, rawArgs)) {
                    throw new IllegalArgumentException("Tool or action is not replayable");
                }
            } catch (IllegalArgumentException failure) {
                throw new IllegalArgumentException("Step " + (parsed.size() + 1) + ": " + failure.getMessage());
            }
            parsed.add(new Step(tool, rawArgs.deepCopy()));
        }
        String name = recording.has("name") ? recording.get("name").getAsString() : "recording";
        return new Replay(name, parsed, client.level, client.player, tick + 1, allowDimensionChange, System.nanoTime());
    }

    public JsonObject replayReport() {
        var report = new JsonObject();
        if (replay == null) {
            report.addProperty("state", "idle");
            return report;
        }
        report.addProperty("name", replay.name);
        String state = replay.cancelled ? "cancelled" : (replay.failure != null ? "failed" : (replay.done() ? "passed" : "running"));
        report.addProperty("state", state);
        report.addProperty("total", replay.steps.size());
        report.addProperty("completed", replay.results.size());
        long endNanos = replay.finishedAtNanos != 0 ? replay.finishedAtNanos : System.nanoTime();
        report.addProperty("duration_ms", Math.max(0L, (endNanos - replay.startedAtNanos) / 1_000_000L));
        report.add("steps", replay.results.deepCopy());
        if (replay.failure != null) {
            report.addProperty("error", replay.failure);
        }
        if (replay.failureContext != null) {
            report.add("failure_context", replay.failureContext.deepCopy());
        }
        return report;
    }

    static ToolResult error(RuntimeException failure) {
        if (!(failure instanceof IllegalArgumentException || failure instanceof IllegalStateException)) {
            Rosmarinum.LOGGER.error("Unhandled Rosmarinum MCP tool error", failure);
        }
        return ToolResult.error(failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage());
    }

    static GameTask after(int ticks, JsonObject response) {
        return new GameTask() {
            int remaining = ticks;

            @Override
            public @Nullable ToolResult tick() {
                return --remaining <= 0 ? ToolResult.ok(response) : null;
            }
        };
    }

    interface GameTask {
        @Nullable ToolResult tick();

        default JsonObject progress() {
            return new JsonObject();
        }

        default void pause() {
        }

        default void close() {
        }
    }

    private record Pending(CompletableFuture<ToolResult> result, GameTask task) {
    }

    private record Step(String name, JsonObject arguments) {
    }

    private static final class Replay {
        final String name;
        final List<Step> steps;
        final boolean allowDimensionChange;
        final long startedAtNanos;
        final JsonArray results = new JsonArray();
        @Nullable Object level;
        @Nullable Object player;
        long nextTick;
        long finishedAtNanos;
        int waitLoadTicks;
        boolean cancelled;
        @Nullable String failure;
        @Nullable JsonObject failureContext;

        Replay(
            String name,
            List<Step> steps,
            @Nullable Object level,
            @Nullable Object player,
            long nextTick,
            boolean allowDimensionChange,
            long startedAtNanos
        ) {
            this.name = name;
            this.steps = steps;
            this.level = level;
            this.player = player;
            this.nextTick = nextTick;
            this.allowDimensionChange = allowDimensionChange;
            this.startedAtNanos = startedAtNanos;
        }

        boolean done() {
            return cancelled || failure != null || results.size() == steps.size();
        }
    }
}
