package dev.anvilcraft.resource.rosmarinum.mcp;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import org.jspecify.annotations.Nullable;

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
        var event = Platform.keyEvent(code, 0, modifiers(args.integer("modifiers", 0)));
        long window = client.getWindow().handle();
        client.keyboardHandler.keyPress(window, InputConstants.PRESS, event);
        return new GameBridge.GameTask() {
            int remaining = ticks;

            @Override
            public @Nullable ToolResult tick() {
                return --remaining <= 0 ? ToolResult.ok(new JsonObject()) : null;
            }

            @Override
            public void close() {
                client.keyboardHandler.keyPress(window, InputConstants.RELEASE, event);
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
        long window = client.getWindow().handle();
        if (clear) {
            var selectAll = Platform.keyEvent(InputConstants.KEY_A, 0, InputConstants.MOD_CONTROL);
            client.keyboardHandler.keyPress(window, InputConstants.PRESS, selectAll);
            client.keyboardHandler.keyPress(window, InputConstants.RELEASE, selectAll);
            var backspace = Platform.keyEvent(InputConstants.KEY_BACKSPACE, 0, 0);
            client.keyboardHandler.keyPress(window, InputConstants.PRESS, backspace);
            client.keyboardHandler.keyPress(window, InputConstants.RELEASE, backspace);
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
            var enter = Platform.keyEvent(InputConstants.KEY_RETURN, 0, 0);
            client.keyboardHandler.keyPress(window, InputConstants.PRESS, enter);
            client.keyboardHandler.keyPress(window, InputConstants.RELEASE, enter);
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
        var mouse = mouseButton(args.integer("button", 0), args.integer("modifiers", 0));
        boolean doubleClick = args.bool("double_click", false);
        clickScreen(layout.screen(), mouse, control.x() + control.width() / 2d, control.y() + control.height() / 2d, null, doubleClick);
        return GameBridge.after(2, control.json());
    }

    GameBridge.GameTask mouse(Arguments args) {
        Screen screen = Platform.screen(client);
        String action = args.text("action");
        var mouse = mouseButton(args.integer("button", 0), action.equals("scroll") ? 0 : args.integer("modifiers", 0));
        if (action.equals("scroll")) {
            if (!args.has("scroll")) {
                throw new IllegalArgumentException("scroll is required");
            }
            if (screen == null) {
                client.mouseHandler.onScroll(client.getWindow().handle(), 0, args.number("scroll"));
            } else {
                requirePosition(screen, args, "x", "y");
                screen.mouseScrolled(args.number("x"), args.number("y"), 0, args.number("scroll"));
            }
        } else if (screen == null) {
            if (!action.equals("click")) {
                throw new IllegalStateException("Mouse dragging requires an open screen");
            }
            int ticks = args.integer("ticks", 1);
            long window = client.getWindow().handle();
            client.mouseHandler.onButton(window, mouse, InputConstants.PRESS);
            return new GameBridge.GameTask() {
                int remaining = ticks;

                @Override
                public @Nullable ToolResult tick() {
                    return --remaining <= 0 ? ToolResult.ok(new JsonObject()) : null;
                }

                @Override
                public void close() {
                    client.mouseHandler.onButton(window, mouse, InputConstants.RELEASE);
                }
            };
        } else {
            requirePosition(screen, args, "x", "y");
            if (action.equals("drag")) {
                requirePosition(screen, args, "to_x", "to_y");
            }
            clickScreen(screen, mouse, args.number("x"), args.number("y"), action.equals("drag") ? args : null, false);
        }
        return GameBridge.after(2, new JsonObject());
    }

    private static int modifiers(int portable) {
        int result = 0;
        if ((portable & 1) != 0) {
            result |= InputConstants.MOD_SHIFT;
        }
        if ((portable & 2) != 0) {
            result |= InputConstants.MOD_CONTROL;
        }
        if ((portable & 4) != 0) {
            result |= InputConstants.MOD_ALT;
        }
        if ((portable & 8) != 0) {
            result |= InputConstants.MOD_SUPER;
        }
        return result;
    }

    private static MouseButtonInfo mouseButton(int button, int portableModifiers) {
        int code = switch (button) {
            case 1 -> InputConstants.MOUSE_BUTTON_RIGHT;
            case 2 -> InputConstants.MOUSE_BUTTON_MIDDLE;
            default -> InputConstants.MOUSE_BUTTON_LEFT;
        };
        return new MouseButtonInfo(code, modifiers(portableModifiers));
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
        MouseButtonInfo mouse,
        double x,
        double y,
        @Nullable Arguments drag,
        boolean doubleClick
    ) {
        var event = new MouseButtonEvent(x, y, mouse);
        screen.mouseMoved(x, y);
        screen.mouseClicked(event, doubleClick);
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
                screen.mouseDragged(new MouseButtonEvent(curX, curY, mouse), curX - prevX, curY - prevY);
                prevX = curX;
                prevY = curY;
                if (Platform.screen(client) != screen) {
                    return;
                }
            }
            screen.mouseReleased(new MouseButtonEvent(toX, toY, mouse));
        } else {
            screen.mouseReleased(event);
        }
    }
}
