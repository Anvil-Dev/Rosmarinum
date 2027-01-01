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
import net.neoforged.neoforge.client.ClientHooks;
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
        return ControlSession.runSynthetic(() -> {
            boolean handled = false;
            for (char ch : Character.toChars(codePoint)) {
                if (screen.charTyped(ch, 0)) {
                    handled = true;
                }
            }
            return handled;
        });
    }

    static boolean isVisible(AbstractWidget widget) {
        return widget.visible;
    }

    static void moveMouse(Minecraft client, Screen screen, double guiX, double guiY) {
        var window = client.getWindow();
        int guiWidth = Math.max(1, window.getGuiScaledWidth());
        int guiHeight = Math.max(1, window.getGuiScaledHeight());
        int screenWidth = window.getScreenWidth();
        int screenHeight = window.getScreenHeight();
        double rawX = guiX * screenWidth / guiWidth;
        double rawY = guiY * screenHeight / guiHeight;
        // 1.21.1 无 MouseHandler.getScaledXPos/YPos，使用等价公式避免浮点往返误差向下截断 1 GUI 像素。
        if (screenWidth > 0 && Double.isFinite(rawX) && rawX * guiWidth / screenWidth < guiX) {
            rawX = Math.nextUp(rawX);
        }
        if (screenHeight > 0 && Double.isFinite(rawY) && rawY * guiHeight / screenHeight < guiY) {
            rawY = Math.nextUp(rawY);
        }
        final double targetRawX = rawX;
        final double targetRawY = rawY;
        ControlSession.onSyntheticMove(guiX, guiY);
        ControlSession.runSynthetic(() -> {
            client.mouseHandler.onMove(window.getWindow(), targetRawX, targetRawY);
            // ignoreFirstMove 与 accumulatedDX/DY 为私有字段，且非活跃窗口下 handleAccumulatedMovement() 不执行；
            // 因此保留直调并补 afterMouseMove()，窗口活跃且产生非零位移时下一帧可能再次触发 mouseMoved。
            if (client.getOverlay() == null) {
                screen.mouseMoved(guiX, guiY);
                screen.afterMouseMove();
            }
        });
    }

    static void pressScreen(Screen screen, double guiX, double guiY, int buttonCode) {
        // 未更新 MouseHandler 的 lastInputType/activeButton，保持与 1.21.1 显式 double_click 模拟一致。
        ControlSession.onSyntheticPress(guiX, guiY);
        ControlSession.runSynthetic(() -> {
            screen.afterMouseAction();
            boolean handled = ClientHooks.onScreenMouseClickedPre(screen, guiX, guiY, buttonCode);
            if (!handled) {
                handled = screen.mouseClicked(guiX, guiY, buttonCode);
                ClientHooks.onScreenMouseClickedPost(screen, guiX, guiY, buttonCode, handled);
            }
        });
    }

    static void releaseScreen(Screen screen, double guiX, double guiY, int buttonCode) {
        ControlSession.onSyntheticRelease();
        ControlSession.runSynthetic(() -> {
            boolean handled = ClientHooks.onScreenMouseReleasedPre(screen, guiX, guiY, buttonCode);
            if (!handled) {
                handled = screen.mouseReleased(guiX, guiY, buttonCode);
                ClientHooks.onScreenMouseReleasedPost(screen, guiX, guiY, buttonCode, handled);
            }
        });
    }

    static void dragScreen(Screen screen, double guiX, double guiY, int buttonCode, double dx, double dy) {
        ControlSession.onSyntheticMove(guiX, guiY);
        ControlSession.runSynthetic(() -> {
            if (!ClientHooks.onScreenMouseDragPre(screen, guiX, guiY, buttonCode, dx, dy)) {
                if (!screen.mouseDragged(guiX, guiY, buttonCode, dx, dy)) {
                    ClientHooks.onScreenMouseDragPost(screen, guiX, guiY, buttonCode, dx, dy);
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
        return (context, builder) -> {
            populator.accept(builder);
            return builder.buildFuture();
        };
    }
}
