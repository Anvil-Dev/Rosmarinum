package dev.anvilcraft.resource.rosmarinum.mcp;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.jspecify.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

final class Controls {
    private final Minecraft client;
    private final GameUi ui;

    Controls(Minecraft client, GameUi ui) {
        this.client = client;
        this.ui = ui;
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
        client.keyboardHandler.keyPress(window, code, 0, InputConstants.PRESS, mods);
        return new GameBridge.GameTask() {
            int remaining = ticks;

            @Override
            public @Nullable ToolResult tick() {
                return --remaining <= 0 ? ToolResult.ok(new JsonObject()) : null;
            }

            @Override
            public void close() {
                client.keyboardHandler.keyPress(window, code, 0, InputConstants.RELEASE, mods);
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
            client.keyboardHandler.keyPress(window, InputConstants.KEY_A, 0, InputConstants.PRESS, InputConstants.MOD_CONTROL);
            client.keyboardHandler.keyPress(window, InputConstants.KEY_A, 0, InputConstants.RELEASE, InputConstants.MOD_CONTROL);
            client.keyboardHandler.keyPress(window, InputConstants.KEY_BACKSPACE, 0, InputConstants.PRESS, 0);
            client.keyboardHandler.keyPress(window, InputConstants.KEY_BACKSPACE, 0, InputConstants.RELEASE, 0);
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
            client.keyboardHandler.keyPress(window, InputConstants.KEY_RETURN, 0, InputConstants.PRESS, 0);
            client.keyboardHandler.keyPress(window, InputConstants.KEY_RETURN, 0, InputConstants.RELEASE, 0);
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
        clickScreen(layout.screen(), buttonCode, mods, centerX, centerY, null, doubleClick);
        return GameBridge.after(2, control.json());
    }

    GameBridge.GameTask mouse(Arguments args) {
        Screen screen = Platform.screen(client);
        String action = args.text("action");
        int buttonCode = mouseButtonCode(args.integer("button", 0));
        int mods = action.equals("scroll") ? 0 : modifiers(args.integer("modifiers", 0));
        if (action.equals("scroll")) {
            if (!args.has("scroll")) {
                throw new IllegalArgumentException("scroll is required");
            }
            if (screen == null) {
                client.mouseHandler.onScroll(client.getWindow().getWindow(), 0, args.number("scroll"));
            } else {
                requirePosition(screen, args, "x", "y");
                screen.mouseScrolled(args.number("x"), args.number("y"), 0, args.number("scroll"));
            }
        } else if (screen == null) {
            if (!action.equals("click")) {
                throw new IllegalStateException("Mouse dragging requires an open screen");
            }
            int ticks = args.integer("ticks", 1);
            long window = client.getWindow().getWindow();
            client.mouseHandler.onPress(window, buttonCode, InputConstants.PRESS, mods);
            return new GameBridge.GameTask() {
                int remaining = ticks;

                @Override
                public @Nullable ToolResult tick() {
                    return --remaining <= 0 ? ToolResult.ok(new JsonObject()) : null;
                }

                @Override
                public void close() {
                    client.mouseHandler.onPress(window, buttonCode, InputConstants.RELEASE, mods);
                }
            };
        } else {
            requirePosition(screen, args, "x", "y");
            if (action.equals("drag")) {
                requirePosition(screen, args, "to_x", "to_y");
            }
            clickScreen(screen, buttonCode, mods, args.number("x"), args.number("y"), action.equals("drag") ? args : null, false);
        }
        return GameBridge.after(2, new JsonObject());
    }

    private static int modifiers(int portable) {
        int result = 0;
        if ((portable & 1) != 0) {
            result |= GLFW.GLFW_MOD_SHIFT;
        }
        if ((portable & 2) != 0) {
            result |= InputConstants.MOD_CONTROL;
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

    private void clickScreen(
        Screen screen,
        int buttonCode,
        int mods,
        double x,
        double y,
        @Nullable Arguments drag,
        boolean doubleClick
    ) {
        screen.mouseMoved(x, y);
        // 1.21.1 界面点击事件无修饰键参数，临时以键盘按键事件保持与原版 hasShiftDown 等判断一致。
        long window = client.getWindow().getWindow();
        if (mods != 0) {
            setModifierKeys(window, mods, InputConstants.PRESS);
        }
        try {
            screen.mouseClicked(x, y, buttonCode);
            if (doubleClick && drag == null && Platform.screen(client) == screen) {
                screen.mouseReleased(x, y, buttonCode);
                screen.mouseClicked(x, y, buttonCode);
            }
            if (Platform.screen(client) != screen) {
                return;
            }
            if (drag != null) {
                double toX = drag.number("to_x");
                double toY = drag.number("to_y");
                double prevX = x;
                double prevY = y;
                for (int step = 1; step <= 4; step++) {
                    double frac = step / 4d;
                    double curX = x + (toX - x) * frac;
                    double curY = y + (toY - y) * frac;
                    screen.mouseDragged(curX, curY, buttonCode, curX - prevX, curY - prevY);
                    prevX = curX;
                    prevY = curY;
                    if (Platform.screen(client) != screen) {
                        return;
                    }
                }
                screen.mouseReleased(toX, toY, buttonCode);
            } else {
                screen.mouseReleased(x, y, buttonCode);
            }
        } finally {
            if (mods != 0) {
                setModifierKeys(window, mods, InputConstants.RELEASE);
            }
        }
    }

    private void setModifierKeys(long window, int mods, int action) {
        if ((mods & GLFW.GLFW_MOD_SHIFT) != 0) {
            client.keyboardHandler.keyPress(window, InputConstants.KEY_LSHIFT, 0, action, mods);
        }
        if ((mods & InputConstants.MOD_CONTROL) != 0) {
            client.keyboardHandler.keyPress(window, InputConstants.KEY_LCONTROL, 0, action, mods);
        }
        if ((mods & GLFW.GLFW_MOD_ALT) != 0) {
            client.keyboardHandler.keyPress(window, InputConstants.KEY_LALT, 0, action, mods);
        }
        if ((mods & GLFW.GLFW_MOD_SUPER) != 0) {
            client.keyboardHandler.keyPress(window, GLFW.GLFW_KEY_LEFT_SUPER, 0, action, mods);
        }
    }
}
