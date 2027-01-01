package dev.anvilcraft.resource.rosmarinum.mcp;

import com.google.gson.JsonObject;
import java.util.function.Supplier;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import org.lwjgl.sdl.SDLMouse;
import org.lwjgl.sdl.SDLVideo;

/**
 * 客户端接管会话状态，管理合成输入放行作用域、失焦不暂停开关以及虚拟光标动画参数。
 */
public final class ControlSession {
    private static final ThreadLocal<Integer> SYNTHETIC_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final double MAX_FRAME_DT_SECONDS = 0.1d;
    private static final double POSITION_SPEED = 22d;
    private static final double PRESS_ATTACK_SPEED = 34d;
    private static final double PRESS_RELEASE_SPEED = 18d;
    private static final double VISIBILITY_SPEED = 12d;
    private static final double PULSE_DURATION_SECONDS = 0.42d;
    private static final double SCROLL_PULSE_DURATION_SECONDS = 0.28d;
    private static final float TIME_WRAP_SECONDS = 3600f;
    private static final float INITIAL_VISIBILITY = 0.35f;

    private static volatile boolean active;
    private static boolean systemCursorHidden;
    private static boolean hasPosition;
    private static boolean pressed;
    private static double targetX;
    private static double targetY;
    private static double renderX;
    private static double renderY;
    private static float pressAmount;
    private static float pulseProgress;
    private static float scrollPulse;
    private static float visibility;
    private static float timeSeconds;
    private static long lastFrameNanos;

    private ControlSession() {
    }

    public static boolean isActive() {
        return active;
    }

    public static boolean isSynthetic() {
        return SYNTHETIC_DEPTH.get() > 0;
    }

    public static void runSynthetic(Runnable action) {
        int previous = SYNTHETIC_DEPTH.get();
        SYNTHETIC_DEPTH.set(previous + 1);
        try {
            action.run();
        } finally {
            restoreSyntheticDepth(previous);
        }
    }

    public static <T> T runSynthetic(Supplier<T> action) {
        int previous = SYNTHETIC_DEPTH.get();
        SYNTHETIC_DEPTH.set(previous + 1);
        try {
            return action.get();
        } finally {
            restoreSyntheticDepth(previous);
        }
    }

    private static void restoreSyntheticDepth(int previous) {
        if (previous <= 0) {
            SYNTHETIC_DEPTH.remove();
        } else {
            SYNTHETIC_DEPTH.set(previous);
        }
    }

    public static void start(Minecraft client) {
        if (active) {
            return;
        }
        boolean grabbed = client.mouseHandler.isMouseGrabbed();
        KeyMapping.releaseAll();
        active = true;
        pressed = false;
        pressAmount = 0f;
        pulseProgress = 0f;
        scrollPulse = 0f;

        var window = client.getWindow();
        long windowHandle = window.handle();
        if (SDLMouse.SDL_GetWindowRelativeMouseMode(windowHandle)) {
            SDLMouse.SDL_SetWindowRelativeMouseMode(windowHandle, false);
        }
        if (SDLVideo.SDL_GetWindowMouseGrab(windowHandle)) {
            SDLVideo.SDL_SetWindowMouseGrab(windowHandle, false);
        }
        double guiWidth = Math.max(1, window.getGuiScaledWidth());
        double guiHeight = Math.max(1, window.getGuiScaledHeight());
        double x = client.mouseHandler.getScaledXPos(window);
        double y = client.mouseHandler.getScaledYPos(window);
        if (grabbed || !Double.isFinite(x) || !Double.isFinite(y) || x < 0d || x >= guiWidth || y < 0d || y >= guiHeight) {
            x = guiWidth / 2d;
            y = guiHeight / 2d;
        }
        targetX = x;
        targetY = y;
        renderX = x;
        renderY = y;
        hasPosition = true;
        visibility = Math.max(visibility, INITIAL_VISIBILITY);
        lastFrameNanos = System.nanoTime();

        if (client.isWindowActive() && SDLMouse.SDL_CursorVisible()) {
            if (SDLMouse.SDL_HideCursor()) {
                systemCursorHidden = true;
            }
        }
    }

    public static void stop(Minecraft client) {
        if (!active) {
            restoreSystemCursor();
            return;
        }
        boolean shouldRestoreGrab = client.isWindowActive()
            && Platform.screen(client) == null
            && client.mouseHandler.isMouseGrabbed();
        if (client.mouseHandler.isMouseGrabbed()) {
            // 仍在 active=true 时先复位逻辑 mouseGrabbed，InputConstantsMixin 会跳过 SDL_WarpMouseInWindow。
            client.mouseHandler.releaseMouse();
        }
        active = false;
        pressed = false;
        pressAmount = 0f;
        pulseProgress = 0f;
        scrollPulse = 0f;
        visibility = 0f;
        lastFrameNanos = 0L;

        KeyMapping.releaseAll();
        restoreSystemCursor();
        var window = client.getWindow();
        if (window.isWindowFullscreen() && window.isExclusiveFullscreen()) {
            SDLVideo.SDL_SetWindowMouseGrab(window.handle(), true);
        }
        if (shouldRestoreGrab) {
            client.mouseHandler.grabMouse();
        } else {
            client.mouseHandler.resyncMousePosition();
        }
    }

    private static void restoreSystemCursor() {
        if (systemCursorHidden) {
            systemCursorHidden = false;
            SDLMouse.SDL_ShowCursor();
        }
    }

    public static JsonObject statusJson() {
        var status = new JsonObject();
        status.addProperty("active", active);
        status.addProperty("cursor_x", hasPosition ? renderX : 0d);
        status.addProperty("cursor_y", hasPosition ? renderY : 0d);
        status.addProperty("pressed", pressed);
        status.addProperty("has_position", hasPosition);
        return status;
    }

    public static void onSyntheticMove(double guiX, double guiY) {
        if (!Double.isFinite(guiX) || !Double.isFinite(guiY)) {
            return;
        }
        targetX = guiX;
        targetY = guiY;
        if (!hasPosition) {
            renderX = guiX;
            renderY = guiY;
            hasPosition = true;
        }
    }

    public static void onSyntheticPress(double guiX, double guiY) {
        onSyntheticMove(guiX, guiY);
        pressed = true;
        pulseProgress = 0.001f;
    }

    public static void onSyntheticRelease() {
        pressed = false;
    }

    public static void onSyntheticScroll(double guiX, double guiY) {
        onSyntheticMove(guiX, guiY);
        scrollPulse = 1f;
    }

    public static void advanceFrame() {
        long now = System.nanoTime();
        double dt = lastFrameNanos == 0L ? (1d / 60d) : ((now - lastFrameNanos) / 1_000_000_000d);
        lastFrameNanos = now;
        advanceStep(dt);
    }

    static void advanceStep(double rawDtSeconds) {
        if (!Double.isFinite(rawDtSeconds) || rawDtSeconds <= 0d) {
            return;
        }
        double dt = Math.min(rawDtSeconds, MAX_FRAME_DT_SECONDS);
        if (!active) {
            visibility = 0f;
            return;
        }

        timeSeconds = (timeSeconds + (float) dt) % TIME_WRAP_SECONDS;

        if (hasPosition) {
            double posAlpha = 1d - Math.exp(-POSITION_SPEED * dt);
            double dx = targetX - renderX;
            double dy = targetY - renderY;
            renderX = Math.abs(dx) < 0.01d ? targetX : renderX + dx * posAlpha;
            renderY = Math.abs(dy) < 0.01d ? targetY : renderY + dy * posAlpha;
        }

        float targetPress = pressed ? 1f : 0f;
        double pressSpeed = pressed ? PRESS_ATTACK_SPEED : PRESS_RELEASE_SPEED;
        float pressAlpha = (float) (1d - Math.exp(-pressSpeed * dt));
        pressAmount = clamp01(pressAmount + (targetPress - pressAmount) * pressAlpha);
        if (Math.abs(targetPress - pressAmount) < 0.002f) {
            pressAmount = targetPress;
        }

        if (pulseProgress > 0f) {
            pulseProgress += (float) (dt / PULSE_DURATION_SECONDS);
            if (pulseProgress >= 1f) {
                pulseProgress = 0f;
            }
        }

        if (scrollPulse > 0f) {
            scrollPulse = Math.max(0f, scrollPulse - (float) (dt / SCROLL_PULSE_DURATION_SECONDS));
        }

        float visAlpha = (float) (1d - Math.exp(-VISIBILITY_SPEED * dt));
        visibility = clamp01(visibility + (1f - visibility) * visAlpha);
        if (1f - visibility < 0.002f) {
            visibility = 1f;
        }
    }

    public static double renderX() {
        return renderX;
    }

    public static double renderY() {
        return renderY;
    }

    public static float pressAmount() {
        return pressAmount;
    }

    public static float pulseProgress() {
        return pulseProgress;
    }

    public static float scrollPulse() {
        return scrollPulse;
    }

    public static float timeSeconds() {
        return timeSeconds;
    }

    public static float visibility() {
        return visibility;
    }

    public static boolean hasCursorPosition() {
        return hasPosition;
    }

    static void activateForTest(double guiX, double guiY) {
        active = true;
        pressed = false;
        pressAmount = 0f;
        pulseProgress = 0f;
        scrollPulse = 0f;
        visibility = INITIAL_VISIBILITY;
        timeSeconds = 0f;
        lastFrameNanos = 0L;
        hasPosition = true;
        targetX = guiX;
        targetY = guiY;
        renderX = guiX;
        renderY = guiY;
    }

    static void resetForTest() {
        active = false;
        systemCursorHidden = false;
        hasPosition = false;
        pressed = false;
        targetX = 0d;
        targetY = 0d;
        renderX = 0d;
        renderY = 0d;
        pressAmount = 0f;
        pulseProgress = 0f;
        scrollPulse = 0f;
        visibility = 0f;
        timeSeconds = 0f;
        lastFrameNanos = 0L;
        SYNTHETIC_DEPTH.remove();
    }

    private static float clamp01(float value) {
        return Math.max(0f, Math.min(1f, value));
    }
}
