package dev.anvilcraft.resource.rosmarinum.mcp;

import com.google.gson.JsonObject;
import dev.anvilcraft.resource.rosmarinum.Rosmarinum;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

final class Automation {
    private final Minecraft client;
    private final WorldTools world;
    private @Nullable Run current;
    private int nextId;

    Automation(Minecraft client, WorldTools world) {
        this.client = client;
        this.world = world;
    }

    static String action(Arguments args) {
        return args.text("action").replaceFirst("^#", "");
    }

    static boolean control(String action) {
        return switch (action) {
            case "status", "pause", "paused", "resume", "cancel" -> true;
            default -> false;
        };
    }

    static void validate(Arguments args) {
        String action = action(args);
        String required = switch (action) {
            case "move_to", "elytra" -> "position";
            case "mine" -> "block";
            case "follow" -> "entity_uuid";
            default -> null;
        };
        if (required != null && !args.has(required)) {
            throw new IllegalArgumentException(required + " is required for " + action);
        }
        if (args.has("from") != args.has("to") || (args.has("from") && args.has("radius"))) {
            throw new IllegalArgumentException("Supply either radius or both area corners");
        }
        if (action.equals("farm") && args.has("farm_mode") && !args.text("farm_mode").equals("harvest") && !args.has("crop")) {
            throw new IllegalArgumentException("Choose a crop before replanting or tilling");
        }
    }

    boolean busy() {
        return current != null && current.result == null;
    }

    void reset() {
        try {
            if (busy()) {
                finish(ToolResult.error("Task cancelled"), "cancelled");
            }
        } finally {
            if (current != null && current.paused) {
                try {
                    current.task.close();
                } catch (RuntimeException failure) {
                    Rosmarinum.LOGGER.warn("Failed to close paused task during reset", failure);
                }
                current.paused = false;
            }
            current = null;
        }
    }

    JsonObject command(String action) {
        switch (action) {
            case "pause" -> {
                if (!busy() || current == null) {
                    throw new IllegalStateException("No active task");
                }
                if (!current.paused) {
                    current.task.pause();
                    current.paused = true;
                }
            }
            case "resume" -> {
                if (!busy() || current == null || !current.paused) {
                    throw new IllegalStateException("No paused task");
                }
                current.paused = false;
            }
            case "cancel" -> {
                if (!busy()) {
                    throw new IllegalStateException("No active task");
                }
                finish(ToolResult.error("Task cancelled"), "cancelled");
            }
            case "status", "paused" -> {
            }
            default -> throw new IllegalArgumentException("Unknown task control " + action);
        }
        return report();
    }

    Run start(Arguments args) {
        if (busy()) {
            throw new IllegalStateException("A task is already running or paused");
        }
        var player = world.player();
        var level = world.level();
        if (Platform.screen(client) != null) {
            throw new IllegalStateException("Close the screen before starting a task");
        }
        if (player.isPassenger() || player.getAbilities().flying || !player.isAlive()) {
            throw new IllegalStateException("Start the task as a living player without a mount or creative flight");
        }
        String action = action(args);
        int followDuration = action.equals("follow") ? args.integer("duration_ticks", 600) : 0;
        int defaultTimeout = switch (action) {
            case "move_to", "surface" -> 800;
            case "follow" -> followDuration > Integer.MAX_VALUE - 20 ? Integer.MAX_VALUE : followDuration + 20;
            case "elytra" -> 1200;
            default -> 2400;
        };
        int timeout = args.integer("timeout_ticks", defaultTimeout);
        GameBridge.GameTask task = switch (action) {
            case "move_to" -> new GroundPath(client, args.block("position"), timeout);
            case "surface" -> surface(timeout);
            case "follow" -> new Follow(UUID.fromString(args.text("entity_uuid")), args.number("distance", 3), followDuration);
            case "tunnel" -> new Excavation.Tunnel(client, args);
            case "mine" -> new Excavation.Mine(client, args);
            case "farm" -> new Farming(client, args);
            case "elytra" -> new ElytraPath(client, args.block("position"));
            default -> throw new IllegalArgumentException("Unknown task action " + action);
        };
        current = new Run(++nextId, action, level, player, task, timeout);
        return current;
    }

    void tick() {
        if (!busy() || current == null) {
            return;
        }
        if (client.level != current.level || client.player != current.player || !current.player.isAlive()) {
            finish(ToolResult.error("World or local player changed during the task"), "failed");
            return;
        }
        if (current.paused) {
            return;
        }
        if (current.elapsed >= current.timeout) {
            finish(ToolResult.error("Task reached its tick limit"), "failed");
            return;
        }
        try {
            if (Platform.screen(client) != null) {
                current.task.pause();
                current.paused = true;
                return;
            }
            current.elapsed++;
            ToolResult result = current.task.tick();
            if (result != null) {
                finish(result, result.failed() ? "failed" : "succeeded");
            }
        } catch (RuntimeException failure) {
            finish(GameBridge.error(failure), "failed");
        }
    }

    JsonObject report() {
        var data = new JsonObject();
        data.addProperty("paused", busy() && current != null && current.paused);
        if (current == null) {
            data.addProperty("state", "idle");
            return data;
        }
        data.addProperty("task_id", current.id);
        data.addProperty("action", current.action);
        data.addProperty("state", current.result == null ? (current.paused ? "paused" : "running") : current.state);
        data.addProperty("ticks", current.elapsed);
        data.add("progress", current.result == null ? current.task.progress() : current.finalProgress);
        if (current.result != null) {
            data.add("result", current.result.data());
            if (current.result.failed()) {
                data.add("error", current.result.data().get("error"));
            }
        }
        return data;
    }

    private void finish(ToolResult result, String state) {
        Run target = current;
        if (target == null) {
            return;
        }
        try {
            target.finalProgress = target.task.progress();
        } catch (RuntimeException failure) {
            target.finalProgress = new JsonObject();
        }
        try {
            target.task.close();
        } catch (RuntimeException failure) {
            result = GameBridge.error(failure);
            state = "failed";
        }
        target.result = result;
        target.state = state;
        target.paused = false;
    }

    private GroundPath surface(int timeout) {
        var level = world.level();
        if (!level.dimensionType().hasSkyLight()) {
            throw new IllegalStateException("The current dimension has no open sky");
        }
        return GroundPath.find(client, pos -> level.canSeeSky(pos.above()), timeout);
    }

    static final class Run {
        final int id;
        final String action;
        final ClientLevel level;
        final LocalPlayer player;
        final GameBridge.GameTask task;
        final int timeout;
        int elapsed;
        boolean paused;
        @Nullable String state;
        @Nullable ToolResult result;
        @Nullable JsonObject finalProgress;

        Run(int id, String action, ClientLevel level, LocalPlayer player, GameBridge.GameTask task, int timeout) {
            this.id = id;
            this.action = action;
            this.level = level;
            this.player = player;
            this.task = task;
            this.timeout = timeout;
        }
    }

    private final class Follow implements GameBridge.GameTask {
        private final UUID id;
        private final double distance;
        private int left;
        private @Nullable GroundPath route;
        private @Nullable BlockPos lastTarget;
        private int retry;
        private int missing;

        Follow(UUID id, double distance, int duration) {
            this.id = id;
            this.distance = distance;
            this.left = duration;
            if (world.entity(id) == world.player()) {
                throw new IllegalArgumentException("Choose another entity to follow");
            }
        }

        @Override
        public @Nullable ToolResult tick() {
            if (--left <= 0) {
                return ToolResult.ok(progress());
            }
            var player = world.player();
            var target = world.findEntity(id);
            if (target == null || !target.isAlive()) {
                close();
                return ++missing >= 40 ? ToolResult.error("Follow target is no longer loaded or alive") : null;
            }
            missing = 0;
            if (player.position().distanceTo(target.position()) <= distance) {
                close();
                return null;
            }
            if (player.onGround() && (lastTarget == null || lastTarget.distManhattan(target.blockPosition()) >= 2)) {
                close();
            }
            if (route == null && player.onGround() && --retry <= 0) {
                lastTarget = target.blockPosition();
                Vec3 destination = target.position();
                try {
                    route = GroundPath.find(client, pos -> Vec3.atBottomCenterOf(pos).distanceTo(destination) <= distance, 200);
                } catch (IllegalArgumentException | IllegalStateException unreachable) {
                    retry = 20;
                    return null;
                }
            }
            if (route != null && route.tick() != null) {
                close();
            }
            return null;
        }

        @Override
        public JsonObject progress() {
            var data = new JsonObject();
            data.addProperty("entity_uuid", id.toString());
            data.addProperty("remaining_ticks", Math.max(0, left));
            return data;
        }

        @Override
        public void pause() {
            close();
        }

        @Override
        public void close() {
            if (route != null) {
                route.close();
                route = null;
            }
        }
    }
}
