package dev.anvilcraft.resource.rosmarinum.mcp;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.suggestions.SerializableCustomSuggestion;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.neoforged.neoforge.client.ClientHooks;
import org.jspecify.annotations.Nullable;

/**
 * 封装随 Minecraft 版本变化的客户端底层 API。
 */
public final class Platform {
    private Platform() {
    }

    static @Nullable Screen screen(Minecraft client) {
        return client.gui.screen();
    }

    static void returnToTitle(Minecraft client) {
        if (client.level != null || client.getConnection() != null) {
            client.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
        }
        client.gui.setScreen(new TitleScreen());
    }

    static RenderTarget renderTarget(Minecraft client) {
        return client.gameRenderer.mainRenderTarget();
    }

    static boolean charTyped(Minecraft client, Screen screen, int codePoint) {
        return screen.charTyped(new CharacterEvent(codePoint));
    }

    static KeyEvent keyEvent(int key, int scancode, int modifiers) {
        return new KeyEvent(key, scancode, modifiers, false);
    }

    static boolean isVisible(AbstractWidget widget) {
        return widget.isVisible();
    }

    static void moveMouse(Minecraft client, Screen screen, double guiX, double guiY) {
        var window = client.getWindow();
        int guiWidth = Math.max(1, window.getGuiScaledWidth());
        int guiHeight = Math.max(1, window.getGuiScaledHeight());
        double rawX = guiX * window.getScreenWidth() / guiWidth;
        double rawY = guiY * window.getScreenHeight() / guiHeight;
        client.mouseHandler.onMove(window.handle(), rawX, rawY, 0, 0);
        screen.mouseMoved(guiX, guiY);
    }

    static void pressScreen(Screen screen, MouseButtonEvent event, boolean doubleClick) {
        screen.afterMouseAction();
        boolean handled = ClientHooks.onScreenMouseClickedPre(screen, event, doubleClick);
        if (!handled) {
            handled = screen.mouseClicked(event, doubleClick);
            ClientHooks.onScreenMouseClickedPost(screen, event, doubleClick, handled);
        }
    }

    static void releaseScreen(Screen screen, MouseButtonEvent event) {
        boolean handled = ClientHooks.onScreenMouseReleasedPre(screen, event);
        if (!handled) {
            handled = screen.mouseReleased(event);
            ClientHooks.onScreenMouseReleasedPost(screen, event, handled);
        }
    }

    static void dragScreen(Screen screen, MouseButtonEvent event, double dx, double dy) {
        if (!ClientHooks.onScreenMouseDragPre(screen, event, dx, dy)) {
            if (!screen.mouseDragged(event, dx, dy)) {
                ClientHooks.onScreenMouseDragPost(screen, event, dx, dy);
            }
        }
    }

    static void scrollScreen(Minecraft client, Screen screen, double guiX, double guiY, double scrollY) {
        if (!ClientHooks.onScreenMouseScrollPre(client.mouseHandler, screen, 0, scrollY)) {
            if (!screen.mouseScrolled(guiX, guiY, 0, scrollY)) {
                ClientHooks.onScreenMouseScrollPost(client.mouseHandler, screen, 0, scrollY);
            }
        }
        screen.afterMouseAction();
    }

    public static SuggestionProvider<CommandSourceStack> suggestions(Consumer<SuggestionsBuilder> populator) {
        SerializableCustomSuggestion custom = new SerializableCustomSuggestion() {
            private final Type<SerializableCustomSuggestion> type = SerializableCustomSuggestion.singletonType(this);

            @Override
            public CompletableFuture<Suggestions> generate(
                CommandContext<? extends SuggestionContext> context,
                SuggestionsBuilder builder
            ) {
                populator.accept(builder);
                return builder.buildFuture();
            }

            @Override
            public Type<? extends SerializableCustomSuggestion> type() {
                return type;
            }
        };
        return custom.toBrigadier();
    }
}
