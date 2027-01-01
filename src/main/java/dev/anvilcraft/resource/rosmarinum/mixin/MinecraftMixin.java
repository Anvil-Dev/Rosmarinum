package dev.anvilcraft.resource.rosmarinum.mixin;

import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 接管期间阻止窗口失焦触发自动暂停，并刷新活跃时间戳避免退出接管时立即误暂停。
 */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Shadow
    private long lastActiveTime;

    @Inject(method = "pauseIfInactive()V", at = @At("HEAD"), cancellable = true)
    private void rosmarinum$skipPauseIfControlled(CallbackInfo ci) {
        if (ControlSession.isActive()) {
            this.lastActiveTime = Util.getMillis();
            ci.cancel();
        }
    }
}
