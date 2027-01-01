package dev.anvilcraft.resource.rosmarinum.mixin;

import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 接管期间拦截来自真实用户的鼠标事件，仅放行合成输入作用域内的调用，并在 grabMouse 中允许失焦逻辑抓鼠且跳过真实键盘轮询。
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "onMove(JDD)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockMove(long window, double xpos, double ypos, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "onPress(JIII)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockPress(long window, int button, int action, int modifiers, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "onScroll(JDD)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockScroll(long window, double xoffset, double yoffset, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "onDrop(JLjava/util/List;I)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockDrop(long window, List<Path> paths, int failedCount, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Redirect(
        method = "grabMouse()V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isWindowActive()Z")
    )
    private boolean rosmarinum$allowLogicalGrabWhenInactive(Minecraft instance) {
        return ControlSession.isActive() || instance.isWindowActive();
    }

    @Redirect(
        method = "grabMouse()V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;setAll()V")
    )
    private void rosmarinum$skipPhysicalKeyRestore() {
        if (!ControlSession.isActive()) {
            KeyMapping.setAll();
        }
    }

    private static boolean shouldBlock() {
        return ControlSession.isActive() && !ControlSession.isSynthetic();
    }
}
