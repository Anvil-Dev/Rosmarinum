package dev.anvilcraft.resource.rosmarinum.mcp;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.multiplayer.ClientLevel;
import org.jspecify.annotations.Nullable;

final class Platform {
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
}
