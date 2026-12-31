package dev.anvilcraft.resource.rosmarinum.mcp;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.commands.CommandSourceStack;
import org.jspecify.annotations.Nullable;

/**
 * 封装随 Minecraft 版本变化的客户端底层 API。
 */
public final class Platform {
    private Platform() {
    }

    static @Nullable Screen screen(Minecraft client) {
        return client.screen;
    }

    static void returnToTitle(Minecraft client) {
        if (client.level != null || client.getConnection() != null) {
            client.disconnect();
        }
        client.setScreen(new TitleScreen());
    }

    static RenderTarget renderTarget(Minecraft client) {
        return client.getMainRenderTarget();
    }

    static boolean charTyped(Minecraft client, Screen screen, int codePoint) {
        boolean handled = false;
        for (char ch : Character.toChars(codePoint)) {
            if (screen.charTyped(ch, 0)) {
                handled = true;
            }
        }
        return handled;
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
