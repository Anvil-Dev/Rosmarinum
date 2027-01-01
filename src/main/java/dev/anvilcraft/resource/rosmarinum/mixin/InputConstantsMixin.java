package dev.anvilcraft.resource.rosmarinum.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import org.lwjgl.sdl.SDLMouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 接管期间阻止底层 SDL 开启相对鼠标模式或强制将系统光标拉回窗口中心。
 */
@Mixin(InputConstants.class)
public abstract class InputConstantsMixin {
    @Inject(method = "grabMouse(Lcom/mojang/blaze3d/platform/Window;DD)V", at = @At("HEAD"), cancellable = true)
    private static void rosmarinum$skipGrabMouse(Window window, double xpos, double ypos, CallbackInfo ci) {
        if (ControlSession.isActive()) {
            ci.cancel();
        }
    }

    @Inject(method = "releaseMouse(Lcom/mojang/blaze3d/platform/Window;DD)V", at = @At("HEAD"), cancellable = true)
    private static void rosmarinum$skipReleaseMouseWarp(Window window, double xpos, double ypos, CallbackInfo ci) {
        if (ControlSession.isActive()) {
            long handle = window.handle();
            if (SDLMouse.SDL_GetWindowRelativeMouseMode(handle)) {
                SDLMouse.SDL_SetWindowRelativeMouseMode(handle, false);
            }
            ci.cancel();
        }
    }
}
