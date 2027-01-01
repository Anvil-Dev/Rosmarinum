package dev.anvilcraft.resource.rosmarinum.mcp;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.Locale;
import java.util.function.LongSupplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

final class Controls {
    private static final int HOVER_FRAME_FALLBACK_TICKS = 6;
    private static final int DRAG_STEPS = 4;

    private final Minecraft client;
    private final GameUi ui;
    private final LongSupplier frames;

    Controls(Minecraft client, GameUi ui, LongSupplier frames) {
        this.client = client;
        this.ui = ui;
        this.frames = frames;
    }

    GameBridge.GameTask key(Arguments args) {
        String name = args.text("key").toLowerCase(Locale.ROOT).replace('_', '.');
        if (name.startsWith("kp.")) {
            name = "keypad." + name.substring(3);
        }
        int code;
        try {
            var key = InputConstants.getKey("key.keyboard." + name);
            if (key == InputConstants.UNKNOWN) {
                throw new IllegalArgumentException();
            }
            code = key.getValue();
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException("Unknown keyboard key " + args.text("key"));
        }
        int ticks = args.integer("ticks", 1);
        int mods = modifiers(args.integer("modifiers", 0));
        long window = client.getWindow().getWindow();
        ControlSession.runSynthetic(() -> client.keyboardHandler.keyPress(window, code, 0, InputConstants.PRESS, mods));
        return new GameBridge.GameTask() {
            int remaining = ticks;

            @Override
            public @Nullable ToolResult tick() {
                return --remaining <= 0 ? ToolResult.ok(new JsonObject()) : null;
            }

            @Override
            public void close() {
                ControlSession.runSynthetic(() -> client.keyboardHandler.keyPress(window, code, 0, InputConstants.RELEASE, mods));
            }
        };
    }

    GameBridge.GameTask typeText(Arguments args) {
        Screen screen = Platform.screen(client);
        if (screen == null) {
            throw new IllegalStateException("Open a screen before typing text");
        }
        String text = args.text("text");
        boolean clear = args.bool("clear", false);
        boolean submit = args.bool("submit", false);
        long window = client.getWindow().getWindow();
        if (clear) {
            ControlSession.runSynthetic(() -> {
                client.keyboardHandler.keyPress(window, InputConstants.KEY_A, 0, InputConstants.PRESS, GLFW.GLFW_MOD_CONTROL);
                client.keyboardHandler.keyPress(window, InputConstants.KEY_A, 0, InputConstants.RELEASE, GLFW.GLFW_MOD_CONTROL);
                client.keyboardHandler.keyPress(window, InputConstants.KEY_BACKSPACE, 0, InputConstants.PRESS, 0);
                client.keyboardHandler.keyPress(window, InputConstants.KEY_BACKSPACE, 0, InputConstants.RELEASE, 0);
            });
        }
        int handled = 0;
        for (int i = 0; i < text.length(); ) {
            int codePoint = text.codePointAt(i);
            i += Character.charCount(codePoint);
            if (Platform.screen(client) != screen) {
                break;
            }
            if (Platform.charTyped(client, screen, codePoint)) {
                handled++;
            }
        }
        if (submit && Platform.screen(client) == screen) {
            ControlSession.runSynthetic(() -> {
                client.keyboardHandler.keyPress(window, InputConstants.KEY_RETURN, 0, InputConstants.PRESS, 0);
                client.keyboardHandler.keyPress(window, InputConstants.KEY_RETURN, 0, InputConstants.RELEASE, 0);
            });
        }
        var data = new JsonObject();
        data.addProperty("typed", text.codePointCount(0, text.length()));
        data.addProperty("handled", handled);
        data.addProperty("cleared", clear);
        data.addProperty("submitted", submit);
        return GameBridge.after(2, data);
    }

    GameBridge.GameTask clickControl(Arguments args) {
        GameUi.Layout layout = ui.layout(args.text("control_type"));
        if (!args.text("screen").equals(layout.metadata().get("screen").getAsString())
            || !args.text("layout").equals(layout.metadata().get("layout").getAsString())) {
            throw new IllegalStateException("The screen or control list changed. Take a new numbered screenshot.");
        }
        int id = args.integer("id");
        if (id > layout.controls().size()) {
            throw new IllegalArgumentException("Unknown UI control " + id);
        }
        GameUi.Control control = layout.controls().get(id - 1);
        if (!args.text("control_type").equals("widget") && args.has("slot_signature")
            && (control.contents() == null
                || !args.text("slot_signature").equals(control.contents().get("slot_signature").getAsString()))) {
            throw new IllegalStateException("The slot contents changed. Read the current container or take a new numbered screenshot.");
        }
        int buttonCode = mouseButtonCode(args.integer("button", 0));
        int mods = modifiers(args.integer("modifiers", 0));
        boolean doubleClick = args.bool("double_click", false);
        double centerX = control.x() + control.width() / 2d;
        double centerY = control.y() + control.height() / 2d;
        return clickScreenTask(layout.screen(), buttonCode, mods, centerX, centerY, doubleClick, control.json());
    }

    GameBridge.GameTask mouse(Arguments args) {
        Screen screen = Platform.screen(client);
        String action = args.text("action");
        int buttonCode = mouseButtonCode(args.integer("button", 0));
        int mods = action.equals("scroll") || action.equals("move") ? 0 : modifiers(args.integer("modifiers", 0));
        if (action.equals("move")) {
            if (screen == null) {
                throw new IllegalStateException("Mouse moving requires an open screen");
            }
            requirePosition(screen, args, "x", "y");
            return moveScreenTask(screen, args.number("x"), args.number("y"));
        }
        if (action.equals("scroll")) {
            if (!args.has("scroll")) {
                throw new IllegalArgumentException("scroll is required");
            }
            if (screen == null) {
                var window = client.getWindow();
                double centerX = window.getGuiScaledWidth() / 2d;
                double centerY = window.getGuiScaledHeight() / 2d;
                double scroll = args.number("scroll");
                ControlSession.onSyntheticScroll(centerX, centerY);
                ControlSession.runSynthetic(() -> client.mouseHandler.onScroll(window.getWindow(), 0, scroll));
                return GameBridge.after(2, new JsonObject());
            }
            requirePosition(screen, args, "x", "y");
            return scrollScreenTask(screen, args.number("x"), args.number("y"), args.number("scroll"));
        }
        if (screen == null) {
            if (!action.equals("click")) {
                throw new IllegalStateException("Mouse dragging requires an open screen");
            }
            int ticks = args.integer("ticks", 1);
            var window = client.getWindow();
            long windowHandle = window.getWindow();
            ControlSession.onSyntheticPress(window.getGuiScaledWidth() / 2d, window.getGuiScaledHeight() / 2d);
            try {
                ControlSession.runSynthetic(() -> client.mouseHandler.onPress(windowHandle, buttonCode, InputConstants.PRESS, mods));
            } catch (RuntimeException failure) {
                ControlSession.onSyntheticRelease();
                throw failure;
            }
            return new GameBridge.GameTask() {
                int remaining = ticks;

                @Override
                public @Nullable ToolResult tick() {
                    return --remaining <= 0 ? ToolResult.ok(new JsonObject()) : null;
                }

                @Override
                public void close() {
                    ControlSession.onSyntheticRelease();
                    ControlSession.runSynthetic(() -> client.mouseHandler.onPress(windowHandle, buttonCode, InputConstants.RELEASE, mods));
                }
            };
        }
        requirePosition(screen, args, "x", "y");
        if (action.equals("drag")) {
            requirePosition(screen, args, "to_x", "to_y");
            return dragScreenTask(
                screen,
                buttonCode,
                mods,
                args.number("x"),
                args.number("y"),
                args.number("to_x"),
                args.number("to_y")
            );
        }
        return clickScreenTask(screen, buttonCode, mods, args.number("x"), args.number("y"), false, new JsonObject());
    }

    private static int modifiers(int portable) {
        int result = 0;
        if ((portable & 1) != 0) {
            result |= GLFW.GLFW_MOD_SHIFT;
        }
        if ((portable & 2) != 0) {
            result |= GLFW.GLFW_MOD_CONTROL;
        }
        if ((portable & 4) != 0) {
            result |= GLFW.GLFW_MOD_ALT;
        }
        if ((portable & 8) != 0) {
            result |= GLFW.GLFW_MOD_SUPER;
        }
        return result;
    }

    private static int mouseButtonCode(int button) {
        return switch (button) {
            case 1 -> InputConstants.MOUSE_BUTTON_RIGHT;
            case 2 -> InputConstants.MOUSE_BUTTON_MIDDLE;
            default -> InputConstants.MOUSE_BUTTON_LEFT;
        };
    }

    private static void requirePosition(Screen screen, Arguments args, String xKey, String yKey) {
        if (!args.has(xKey) || !args.has(yKey)) {
            throw new IllegalArgumentException(xKey + " and " + yKey + " are required");
        }
        double x = args.number(xKey);
        double y = args.number(yKey);
        if (x < 0 || x >= screen.width || y < 0 || y >= screen.height) {
            throw new IllegalArgumentException("Mouse coordinates are outside the screen");
        }
    }

    private static void rejectScreenModifiers(int mods) {
        if (mods != 0) {
            throw new IllegalArgumentException(
                "Minecraft 1.21.1 screen mouse events do not accept modifier flags; use mc_window_driver.ps1 for Shift/Ctrl clicks"
            );
        }
    }

    private GameBridge.GameTask moveScreenTask(Screen screen, double x, double y) {
        Platform.moveMouse(client, screen, x, y);
        long startFrame = frames.getAsLong();
        return new GameBridge.GameTask() {
            int waitedTicks;

            @Override
            public @Nullable ToolResult tick() {
                waitedTicks++;
                if (Platform.screen(client) != screen) {
                    return ToolResult.ok(new JsonObject());
                }
                if (frames.getAsLong() <= startFrame && waitedTicks < HOVER_FRAME_FALLBACK_TICKS) {
                    return null;
                }
                Platform.moveMouse(client, screen, x, y);
                return ToolResult.ok(new JsonObject());
            }
        };
    }

    private GameBridge.GameTask scrollScreenTask(Screen screen, double x, double y, double scroll) {
        Platform.moveMouse(client, screen, x, y);
        long startFrame = frames.getAsLong();
        return new GameBridge.GameTask() {
            int waitedTicks;
            int settleRemaining = -1;

            @Override
            public @Nullable ToolResult tick() {
                if (settleRemaining >= 0) {
                    return --settleRemaining <= 0 ? ToolResult.ok(new JsonObject()) : null;
                }
                waitedTicks++;
                if (Platform.screen(client) != screen) {
                    return ToolResult.ok(new JsonObject());
                }
                if (frames.getAsLong() <= startFrame && waitedTicks < HOVER_FRAME_FALLBACK_TICKS) {
                    return null;
                }
                Platform.moveMouse(client, screen, x, y);
                Platform.scrollScreen(client, screen, x, y, scroll);
                settleRemaining = 2;
                return null;
            }
        };
    }

    private GameBridge.GameTask clickScreenTask(
        Screen screen,
        int buttonCode,
        int mods,
        double x,
        double y,
        boolean doubleClick,
        JsonObject response
    ) {
        rejectScreenModifiers(mods);
        // 先更新 MouseHandler 坐标并等待至少一帧渲染，确保依赖每帧 render hitTest 的界面（如 LDLib2）更新悬停目标。
        Platform.moveMouse(client, screen, x, y);
        long startFrame = frames.getAsLong();
        return new GameBridge.GameTask() {
            int waitedTicks;
            int settleRemaining = -1;

            @Override
            public @Nullable ToolResult tick() {
                if (settleRemaining >= 0) {
                    return --settleRemaining <= 0 ? ToolResult.ok(response) : null;
                }
                waitedTicks++;
                if (Platform.screen(client) != screen) {
                    return ToolResult.ok(response);
                }
                if (frames.getAsLong() <= startFrame && waitedTicks < HOVER_FRAME_FALLBACK_TICKS) {
                    return null;
                }
                Platform.moveMouse(client, screen, x, y);
                try {
                    Platform.pressScreen(screen, x, y, buttonCode);
                    if (doubleClick && Platform.screen(client) == screen) {
                        Platform.releaseScreen(screen, x, y, buttonCode);
                        Platform.pressScreen(screen, x, y, buttonCode);
                    }
                    if (Platform.screen(client) == screen) {
                        Platform.releaseScreen(screen, x, y, buttonCode);
                    } else {
                        ControlSession.onSyntheticRelease();
                    }
                } catch (RuntimeException failure) {
                    ControlSession.onSyntheticRelease();
                    throw failure;
                }
                settleRemaining = 2;
                return null;
            }
        };
    }

    private GameBridge.GameTask dragScreenTask(
        Screen screen,
        int buttonCode,
        int mods,
        double x,
        double y,
        double toX,
        double toY
    ) {
        rejectScreenModifiers(mods);
        Platform.moveMouse(client, screen, x, y);
        long startFrame = frames.getAsLong();
        return new GameBridge.GameTask() {
            int stage;
            int waitedTicks;
            int step;
            double prevX = x;
            double prevY = y;
            long releaseFrame;
            int settleRemaining;
            boolean pressed;

            @Override
            public @Nullable ToolResult tick() {
                if (stage == 3) {
                    return --settleRemaining <= 0 ? ToolResult.ok(new JsonObject()) : null;
                }
                if (Platform.screen(client) != screen) {
                    if (pressed) {
                        pressed = false;
                        ControlSession.onSyntheticRelease();
                    }
                    return ToolResult.ok(new JsonObject());
                }
                if (stage == 0) {
                    waitedTicks++;
                    if (frames.getAsLong() <= startFrame && waitedTicks < HOVER_FRAME_FALLBACK_TICKS) {
                        return null;
                    }
                    Platform.moveMouse(client, screen, x, y);
                    try {
                        Platform.pressScreen(screen, x, y, buttonCode);
                    } catch (RuntimeException failure) {
                        pressed = false;
                        ControlSession.onSyntheticRelease();
                        throw failure;
                    }
                    pressed = Platform.screen(client) == screen;
                    if (!pressed) {
                        ControlSession.onSyntheticRelease();
                        return ToolResult.ok(new JsonObject());
                    }
                    if (x == toX && y == toY) {
                        releaseFrame = frames.getAsLong();
                        waitedTicks = 0;
                        stage = 2;
                    } else {
                        stage = 1;
                    }
                    return null;
                }
                if (stage == 1) {
                    step++;
                    double frac = step / (double) DRAG_STEPS;
                    double curX = x + (toX - x) * frac;
                    double curY = y + (toY - y) * frac;
                    Platform.moveMouse(client, screen, curX, curY);
                    Platform.dragScreen(screen, curX, curY, buttonCode, curX - prevX, curY - prevY);
                    prevX = curX;
                    prevY = curY;
                    if (Platform.screen(client) != screen) {
                        pressed = false;
                        ControlSession.onSyntheticRelease();
                        return ToolResult.ok(new JsonObject());
                    }
                    if (step >= DRAG_STEPS) {
                        releaseFrame = frames.getAsLong();
                        waitedTicks = 0;
                        stage = 2;
                    }
                    return null;
                }
                waitedTicks++;
                if (frames.getAsLong() <= releaseFrame && waitedTicks < HOVER_FRAME_FALLBACK_TICKS) {
                    return null;
                }
                Platform.moveMouse(client, screen, toX, toY);
                Platform.releaseScreen(screen, toX, toY, buttonCode);
                pressed = false;
                settleRemaining = 2;
                stage = 3;
                return null;
            }

            @Override
            public void close() {
                if (pressed) {
                    pressed = false;
                    if (Platform.screen(client) == screen) {
                        Platform.releaseScreen(screen, prevX, prevY, buttonCode);
                    } else {
                        ControlSession.onSyntheticRelease();
                    }
                }
            }
        };
    }
}
