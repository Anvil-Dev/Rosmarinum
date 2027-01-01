package dev.anvilcraft.resource.rosmarinum.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.Window;
import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 接管期间阻止 GLFW 捕获光标或强制移动系统物理鼠标位置。
 */
@Mixin(InputConstants.class)
public abstract class InputConstantsMixin {
    @Inject(
        method = "grabOrReleaseMouse(Lcom/mojang/blaze3d/platform/Window;IDD)V",
        at = @At("HEAD"),
        cancellable = true
    )
    private static void rosmarinum$skipGrabOrReleaseMouse(
        Window window,
        int cursorMode,
        double xpos,
        double ypos,
        CallbackInfo ci
    ) {
        if (ControlSession.isActive()) {
            long handle = window.handle();
            if (GLFW.glfwGetInputMode(handle, InputConstants.CURSOR) != InputConstants.CURSOR_NORMAL) {
                GLFW.glfwSetInputMode(handle, InputConstants.CURSOR, InputConstants.CURSOR_NORMAL);
            }
            ci.cancel();
        }
    }
}
