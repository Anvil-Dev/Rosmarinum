package dev.anvilcraft.resource.rosmarinum.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 接管期间阻止底层 GLFW 捕获/隐藏光标或强制移动物理鼠标位置。
 */
@Mixin(InputConstants.class)
public abstract class InputConstantsMixin {
    @Inject(method = "grabOrReleaseMouse(JIDD)V", at = @At("HEAD"), cancellable = true)
    private static void rosmarinum$skipGrabOrReleaseMouse(
        long window,
        int cursorValue,
        double xPos,
        double yPos,
        CallbackInfo ci
    ) {
        if (ControlSession.isActive()) {
            if (GLFW.glfwGetInputMode(window, InputConstants.CURSOR) != InputConstants.CURSOR_NORMAL) {
                GLFW.glfwSetInputMode(window, InputConstants.CURSOR, InputConstants.CURSOR_NORMAL);
            }
            ci.cancel();
        }
    }
}
