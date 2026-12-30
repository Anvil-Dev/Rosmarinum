package dev.anvilcraft.resource.rosmarinum.mcp;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.CommandSourceStack;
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
        return new KeyEvent(key, scancode, modifiers);
    }

    static boolean isVisible(AbstractWidget widget) {
        return widget.visible;
    }

    public static SuggestionProvider<CommandSourceStack> suggestions(Consumer<SuggestionsBuilder> populator) {
        return (context, builder) -> {
            populator.accept(builder);
            return builder.buildFuture();
        };
    }
}
