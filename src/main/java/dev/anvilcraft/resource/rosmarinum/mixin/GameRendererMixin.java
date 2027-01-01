package dev.anvilcraft.resource.rosmarinum.mixin;

import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 接管期间让失焦暂停检查视作窗口聚焦，使原版同步刷新 lastActiveTime 并跳过自动暂停。
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Redirect(
        method = "render(Lnet/minecraft/client/DeltaTracker;Z)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;isWindowActive()Z")
    )
    private boolean rosmarinum$skipPauseIfControlled(Minecraft instance) {
        return ControlSession.isActive() || instance.isWindowActive();
    }
}
