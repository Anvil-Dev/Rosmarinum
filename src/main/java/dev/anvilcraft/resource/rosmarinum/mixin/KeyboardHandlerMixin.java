package dev.anvilcraft.resource.rosmarinum.mixin;

import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import net.minecraft.client.KeyboardHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 接管期间拦截来自真实用户的键盘与字符输入事件，仅放行合成输入作用域内的调用。
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
    @Inject(method = "keyPress(JIIII)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockKeyPress(long window, int key, int scanCode, int action, int modifiers, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "charTyped(JII)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockCharTyped(long window, int codePoint, int modifiers, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    private static boolean shouldBlock() {
        return ControlSession.isActive() && !ControlSession.isSynthetic();
    }
}
