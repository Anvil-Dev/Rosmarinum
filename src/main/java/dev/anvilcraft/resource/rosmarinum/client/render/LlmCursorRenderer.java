package dev.anvilcraft.resource.rosmarinum.client.render;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.anvilcraft.resource.rosmarinum.Rosmarinum;
import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.jspecify.annotations.Nullable;

/**
 * 迷迭香 LLM 控制光标着色器渲染器，使用 ShaderInstance 与 GLSL 150 SDF 着色器在 GUI 顶层绘制虚拟光标。
 */
public final class LlmCursorRenderer {
    /**
     * 局部渲染 quad 半边长（GUI 逻辑像素），总画布 112×112，足以容纳箭体、阴影、发光与脉冲光环。
     */
    private static final float HALF_SIZE_PX = 56.0f;
    private static @Nullable ShaderInstance llmCursorShader;

    private LlmCursorRenderer() {
    }

    /**
     * 在 mod 事件总线上注册光标核心着色器。
     */
    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(LlmCursorRenderer::registerShaders);
    }

    private static void registerShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(
                new ShaderInstance(
                    event.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(Rosmarinum.MOD_ID, "llm_cursor"),
                    DefaultVertexFormat.POSITION_TEX
                ),
                shader -> llmCursorShader = shader
            );
        } catch (IOException failure) {
            Rosmarinum.LOGGER.error("Failed to register Rosmarinum LLM cursor shader", failure);
        }
    }

    /**
     * 推进会话动画并在存在打开的 GUI 界面时将平滑 SDF 光标绘制到主渲染目标顶层。
     * 调用顺序应在截图回读（{@code bridge.frame()}）之前，确保截帧包含最新光标画面。
     */
    public static void render(Minecraft client) {
        if (!ControlSession.isActive()
            || !ControlSession.hasCursorPosition()
            || client.screen == null) {
            return;
        }
        ShaderInstance shader = llmCursorShader;
        if (shader == null) {
            return;
        }
        ControlSession.advanceFrame();
        float visible = ControlSession.visibility();
        if (visible <= 0.001f) {
            return;
        }

        Window window = client.getWindow();
        int guiWidth = window.getGuiScaledWidth();
        int guiHeight = window.getGuiScaledHeight();
        if (guiWidth <= 0 || guiHeight <= 0) {
            return;
        }

        float cursorX = (float) ControlSession.renderX();
        float cursorY = (float) ControlSession.renderY();
        // OpenGL NDC：guiY=0 映射到 +1，guiY=guiH 映射到 -1
        float cursorNdcX = (cursorX / guiWidth) * 2.0f - 1.0f;
        float cursorNdcY = 1.0f - (cursorY / guiHeight) * 2.0f;
        float halfSizeNdcX = (HALF_SIZE_PX / guiWidth) * 2.0f;
        float halfSizeNdcY = (HALF_SIZE_PX / guiHeight) * 2.0f;

        float minX = cursorNdcX - halfSizeNdcX;
        float maxX = cursorNdcX + halfSizeNdcX;
        float minY = cursorNdcY - halfSizeNdcY;
        float maxY = cursorNdcY + halfSizeNdcY;

        shader.safeGetUniform("Time").set(ControlSession.timeSeconds());
        shader.safeGetUniform("Press").set(ControlSession.pressAmount());
        shader.safeGetUniform("Pulse").set(ControlSession.pulseProgress());
        shader.safeGetUniform("Visible").set(visible);
        shader.safeGetUniform("ScrollPulse").set(ControlSession.scrollPulse());

        client.getMainRenderTarget().bindWrite(true);
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(
            GlStateManager.SourceFactor.SRC_ALPHA,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
            GlStateManager.SourceFactor.ONE,
            GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA
        );
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        RenderSystem.setShader(() -> shader);

        try {
            BufferBuilder builder = Tesselator.getInstance()
                .begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
            // vLocalPx 坐标约定：原点在热点 (0, 0)，+X 向右、+Y 向下（GUI 逻辑像素）
            builder.addVertex(minX, minY, 0.0f).setUv(-HALF_SIZE_PX, HALF_SIZE_PX);
            builder.addVertex(maxX, minY, 0.0f).setUv(HALF_SIZE_PX, HALF_SIZE_PX);
            builder.addVertex(maxX, maxY, 0.0f).setUv(HALF_SIZE_PX, -HALF_SIZE_PX);
            builder.addVertex(minX, maxY, 0.0f).setUv(-HALF_SIZE_PX, -HALF_SIZE_PX);
            BufferUploader.drawWithShader(builder.buildOrThrow());
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
        }
    }
}
