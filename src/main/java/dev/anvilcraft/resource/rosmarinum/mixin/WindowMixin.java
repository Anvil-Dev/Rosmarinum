package dev.anvilcraft.resource.rosmarinum.mixin;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.platform.cursor.CursorType;
import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 接管期间固定使用系统默认鼠标光标，避免悬停控件时切换光标样式。
 */
@Mixin(Window.class)
public abstract class WindowMixin {
    @ModifyVariable(
        method = "selectCursor(Lcom/mojang/blaze3d/platform/cursor/CursorType;)V",
        at = @At("HEAD"),
        argsOnly = true
    )
    private CursorType rosmarinum$forceDefaultCursor(CursorType cursor) {
        return ControlSession.isActive() ? CursorType.DEFAULT : cursor;
    }
}
