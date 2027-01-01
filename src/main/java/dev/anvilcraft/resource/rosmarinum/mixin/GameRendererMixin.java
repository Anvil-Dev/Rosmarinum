package dev.anvilcraft.resource.rosmarinum.mixin;

import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 接管期间阻止窗口失焦触发自动暂停，并让渲染循环持续刷新 lastActiveTime 避免退出接管时误暂停。
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Redirect(
        method = "render(Lnet/minecraft/client/DeltaTracker;Z)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isWindowActive()Z")
    )
    private boolean rosmarinum$skipPauseOnLostFocus(Minecraft instance) {
        return ControlSession.isActive() || instance.isWindowActive();
    }
}
