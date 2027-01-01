package dev.anvilcraft.resource.rosmarinum.mixin;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.cursor.CursorType;
import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import org.lwjgl.sdl.SDLVideo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 接管期间阻止窗口（如独占全屏）启用 SDL 鼠标范围锁定。
 */
@Mixin(Window.class)
public abstract class WindowMixin {
    @Shadow
    private long handle;

    @Inject(method = "updateWindowMouseGrab()V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$skipWindowMouseGrab(CallbackInfo ci) {
        if (ControlSession.isActive()) {
            if (SDLVideo.SDL_GetWindowMouseGrab(this.handle)) {
                SDLVideo.SDL_SetWindowMouseGrab(this.handle, false);
            }
            ci.cancel();
        }
    }

    @ModifyVariable(
        method = "selectCursor(Lcom/mojang/blaze3d/platform/cursor/CursorType;)V",
        at = @At("HEAD"),
        argsOnly = true
    )
    private CursorType rosmarinum$forceDefaultCursor(CursorType cursor) {
        return ControlSession.isActive() ? CursorType.DEFAULT : cursor;
    }
}
