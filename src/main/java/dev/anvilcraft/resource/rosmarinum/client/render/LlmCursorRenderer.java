package dev.anvilcraft.resource.rosmarinum.client.render;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.anvilcraft.resource.rosmarinum.Rosmarinum;
import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPassLayouts;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

/**
 * 迷迭香 LLM 控制光标着色器渲染器，使用 SDF 与原生 push constants 兼容 OpenGL 与 Vulkan 双后端。
 */
public final class LlmCursorRenderer {
    /**
     * CursorParams push constant 字节大小：6 个 float（3 个 vec2）+ 4 个 float + 2 个 float = 48 字节。
     */
    private static final int PUSH_CONSTANT_SIZE = 48;
    /**
     * 局部渲染 quad 半边长（GUI 逻辑像素），总画布 112×112，足以容纳箭体、阴影、发光与脉冲光环。
     */
    private static final float HALF_SIZE_PX = 56.0f;
    private static final Supplier<String> PASS_LABEL = () -> "Rosmarinum LLM Cursor";

    public static final RenderPipeline LLM_CURSOR = RenderPipeline.builder()
        .withLocation(Identifier.fromNamespaceAndPath(Rosmarinum.MOD_ID, "pipeline/llm_cursor"))
        .withVertexShader(Identifier.fromNamespaceAndPath(Rosmarinum.MOD_ID, "core/llm_cursor"))
        .withFragmentShader(Identifier.fromNamespaceAndPath(Rosmarinum.MOD_ID, "core/llm_cursor"))
        .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
        .withCull(false)
        .withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
        .withPushConstantSize(PUSH_CONSTANT_SIZE)
        .build();

    private static final ByteBuffer PARAMS = ByteBuffer.allocateDirect(PUSH_CONSTANT_SIZE)
        .order(ByteOrder.nativeOrder());

    private LlmCursorRenderer() {
    }

    /**
     * 在 mod 事件总线上注册光标静态渲染管线。
     */
    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(LlmCursorRenderer::registerPipelines);
    }

    private static void registerPipelines(RegisterRenderPipelinesEvent event) {
        event.registerStaticPipeline(LLM_CURSOR, RenderPassLayouts.COLOR_ONLY);
    }

    /**
     * 推进会话动画并在存在打开的 GUI 界面时将平滑 SDF 光标绘制到主渲染目标顶层。
     * 调用顺序应在截图回读（{@code bridge.frame()}）之前，确保截帧包含最新光标画面。
     */
    public static void render(Minecraft client) {
        if (!ControlSession.isActive()
            || !ControlSession.hasCursorPosition()
            || client.gui.screen() == null) {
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

        RenderTarget target = client.gameRenderer.mainRenderTarget();
        GpuTextureView colorView = target.getColorTextureView();
        if (colorView == null) {
            return;
        }

        CompiledRenderPipeline compiled = RenderSystem.getCompiledPipelineNullable(
            LLM_CURSOR,
            RenderPassLayouts.COLOR_ONLY.subpass(0)
        );
        if (compiled == null) {
            return;
        }

        float cursorX = (float) ControlSession.renderX();
        float cursorY = (float) ControlSession.renderY();
        // RenderPearl 在 OpenGL 与 Vulkan 下共享相同 NDC 约定：guiY=0 映射到 +1，guiY=guiH 映射到 -1
        float cursorNdcX = (cursorX / guiWidth) * 2.0f - 1.0f;
        float cursorNdcY = 1.0f - (cursorY / guiHeight) * 2.0f;
        float halfSizeNdcX = (HALF_SIZE_PX / guiWidth) * 2.0f;
        float halfSizeNdcY = (HALF_SIZE_PX / guiHeight) * 2.0f;

        PARAMS.clear();
        PARAMS.putFloat(cursorNdcX);
        PARAMS.putFloat(cursorNdcY);
        PARAMS.putFloat(halfSizeNdcX);
        PARAMS.putFloat(halfSizeNdcY);
        PARAMS.putFloat(guiWidth);
        PARAMS.putFloat(guiHeight);
        PARAMS.putFloat(ControlSession.timeSeconds());
        PARAMS.putFloat(ControlSession.pressAmount());
        PARAMS.putFloat(ControlSession.pulseProgress());
        PARAMS.putFloat(visible);
        PARAMS.putFloat(ControlSession.scrollPulse());
        PARAMS.putFloat(0.0f);
        PARAMS.flip();

        try (RenderPass pass = RenderSystem.getDevice().createCommandEncoder()
            .createRenderPass(PASS_LABEL, RenderPassLayouts.COLOR_ONLY, colorView)) {
            pass.setPipeline(compiled);
            pass.pushConstants(PARAMS);
            pass.draw(6, 1, 0, 0);
        }
    }
}
