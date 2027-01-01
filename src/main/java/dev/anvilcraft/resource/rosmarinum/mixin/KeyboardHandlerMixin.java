package dev.anvilcraft.resource.rosmarinum.mixin;

import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.PreeditEvent;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 接管期间拦截来自真实用户的键盘与输入法事件，仅放行合成输入作用域内的调用。
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {
    @Inject(method = "keyPress(JILnet/minecraft/client/input/KeyEvent;)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockKeyPress(long handle, int action, KeyEvent event, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "charTyped(JLnet/minecraft/client/input/CharacterEvent;)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockCharTyped(long handle, CharacterEvent event, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "textInput(JLjava/lang/String;)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockTextInput(long handle, String text, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    @Inject(method = "textEditing(JLnet/minecraft/client/input/PreeditEvent;)V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$blockTextEditing(long handle, @Nullable PreeditEvent event, CallbackInfo ci) {
        if (shouldBlock()) {
            ci.cancel();
        }
    }

    private static boolean shouldBlock() {
        return ControlSession.isActive() && !ControlSession.isSynthetic();
    }
}
