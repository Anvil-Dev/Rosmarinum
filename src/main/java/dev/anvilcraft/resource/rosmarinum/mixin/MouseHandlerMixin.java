package dev.anvilcraft.resource.rosmarinum.mixin;

import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import java.util.List;
import net.minecraft.client.InputType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.input.MouseButtonInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 接管期间拦截来自真实用户的鼠标事件与位置同步，仅放行合成输入作用域内的调用。
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {
    @Inject(method = "onMove(JDDDD)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockMove(long handle, double xpos, double ypos, double xrel, double yrel, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "onButton(JLnet/minecraft/client/input/MouseButtonInfo;I)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockButton(long handle, MouseButtonInfo rawButtonInfo, int action, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "onScroll(JDD)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockScroll(long handle, double xoffset, double yoffset, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "onDrop(Ljava/util/List;)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockDrop(List<String> rawPaths, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "resyncMousePosition()V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockResync(CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Redirect(method = "grabMouse()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isWindowActive()Z"))
    private boolean rosmarinum$allowLogicalGrabWhenInactive(Minecraft instance) {
        return ControlSession.isActive() || instance.isWindowActive();
    }

    @Redirect(method = "grabMouse()V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/KeyMapping;setAll()V"))
    private void rosmarinum$skipPhysicalKeyRestore() {
        if (!ControlSession.isActive()) {
            KeyMapping.setAll();
        }
    }

    @Inject(method = "refreshMouseState()V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$skipRefreshMouseState(CallbackInfo ci) {
        if (ControlSession.isActive()) {
            ci.cancel();
        }
    }

    @Inject(method = "onInputTypeChanged(Lnet/minecraft/client/InputType;)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$skipInputTypeCursorToggle(InputType inputType, CallbackInfo ci) {
        if (ControlSession.isActive()) {
            ci.cancel();
        }
    }

    private static boolean shouldBlock() {
        return ControlSession.isActive() && !ControlSession.isSynthetic();
    }
}
