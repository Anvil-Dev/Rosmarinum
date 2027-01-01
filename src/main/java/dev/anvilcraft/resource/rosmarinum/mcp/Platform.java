package dev.anvilcraft.resource.rosmarinum.mcp;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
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
        return ControlSession.runSynthetic(() -> screen.charTyped(new CharacterEvent(codePoint)));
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
        int screenWidth = window.getScreenWidth();
        int screenHeight = window.getScreenHeight();
        double rawX = guiX * screenWidth / guiWidth;
        double rawY = guiY * screenHeight / guiHeight;
        // 避免浮点往返误差导致 (int)getScaledXPos/YPos 向下截断 1 GUI 像素。
        if (screenWidth > 0 && Double.isFinite(rawX) && MouseHandler.getScaledXPos(window, rawX) < guiX) {
            rawX = Math.nextUp(rawX);
        }
        if (screenHeight > 0 && Double.isFinite(rawY) && MouseHandler.getScaledYPos(window, rawY) < guiY) {
            rawY = Math.nextUp(rawY);
        }
        final double targetRawX = rawX;
        final double targetRawY = rawY;
        ControlSession.onSyntheticMove(guiX, guiY);
        ControlSession.runSynthetic(() -> {
            client.mouseHandler.onMove(window.handle(), targetRawX, targetRawY, 0, 0);
            // ignoreFirstMove 与 accumulatedDX/DY 为私有字段，且非活跃窗口下 handleAccumulatedMovement() 不执行；
            // 因此保留直调并补 afterMouseMove()，窗口活跃且产生非零位移时下一帧可能再次触发 mouseMoved。
            if (client.gui.overlay() == null) {
                screen.mouseMoved(guiX, guiY);
                screen.afterMouseMove();
            }
        });
    }

    static void pressScreen(Screen screen, MouseButtonEvent event, boolean doubleClick) {
        // 未更新 MouseHandler 的 lastInputType/activeButton/lastClick，避免依赖真实时间窗口触发隐式双击（click_ui 支持显式 double_click）。
        ControlSession.onSyntheticPress(event.x(), event.y());
        ControlSession.runSynthetic(() -> {
            screen.afterMouseAction();
            boolean handled = ClientHooks.onScreenMouseClickedPre(screen, event, doubleClick);
            if (!handled) {
                handled = screen.mouseClicked(event, doubleClick);
                ClientHooks.onScreenMouseClickedPost(screen, event, doubleClick, handled);
            }
        });
    }

    static void releaseScreen(Screen screen, MouseButtonEvent event) {
        ControlSession.onSyntheticRelease();
        ControlSession.runSynthetic(() -> {
            boolean handled = ClientHooks.onScreenMouseReleasedPre(screen, event);
            if (!handled) {
                handled = screen.mouseReleased(event);
                ClientHooks.onScreenMouseReleasedPost(screen, event, handled);
            }
        });
    }

    static void dragScreen(Screen screen, MouseButtonEvent event, double dx, double dy) {
        ControlSession.onSyntheticMove(event.x(), event.y());
        ControlSession.runSynthetic(() -> {
            if (!ClientHooks.onScreenMouseDragPre(screen, event, dx, dy)) {
                if (!screen.mouseDragged(event, dx, dy)) {
                    ClientHooks.onScreenMouseDragPost(screen, event, dx, dy);
                }
            }
        });
    }

    static void scrollScreen(Minecraft client, Screen screen, double guiX, double guiY, double scrollY) {
        // 直接使用原始 scrollY，未应用 discreteMouseScroll 与 mouseWheelSensitivity，以保持 GUI 测试行为确定。
        ControlSession.onSyntheticScroll(guiX, guiY);
        ControlSession.runSynthetic(() -> {
            if (!ClientHooks.onScreenMouseScrollPre(client.mouseHandler, screen, 0, scrollY)) {
                if (!screen.mouseScrolled(guiX, guiY, 0, scrollY)) {
                    ClientHooks.onScreenMouseScrollPost(client.mouseHandler, screen, 0, scrollY);
                }
            }
            screen.afterMouseAction();
        });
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
