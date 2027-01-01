package dev.anvilcraft.resource.rosmarinum.client.render;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.anvilcraft.resource.rosmarinum.Rosmarinum;
import dev.anvilcraft.resource.rosmarinum.mcp.ControlSession;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.OptionalInt;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;
import org.jspecify.annotations.Nullable;

/**
 * 迷迭香 LLM 控制光标着色器渲染器，使用 SDF 与 std140 UBO 在 GUI 顶层绘制平滑虚拟光标。
 */
public final class LlmCursorRenderer {
    /**
     * CursorParams uniform 字节大小：6 个 float（3 个 vec2）+ 4 个 float + 2 个 float = 48 字节。
     */
    private static final int UNIFORM_SIZE = 48;
    /**
     * 局部渲染 quad 半边长（GUI 逻辑像素），总画布 112×112，足以容纳箭体、阴影、发光与脉冲光环。
     */
    private static final float HALF_SIZE_PX = 56.0f;
    private static final Supplier<String> PASS_LABEL = () -> "Rosmarinum LLM Cursor";
    private static final Supplier<String> BUFFER_LABEL = () -> "Rosmarinum LLM Cursor Params";

    public static final RenderPipeline LLM_CURSOR = RenderPipeline.builder()
        .withLocation(Identifier.fromNamespaceAndPath(Rosmarinum.MOD_ID, "pipeline/llm_cursor"))
        .withVertexShader(Identifier.fromNamespaceAndPath(Rosmarinum.MOD_ID, "core/llm_cursor"))
        .withFragmentShader(Identifier.fromNamespaceAndPath(Rosmarinum.MOD_ID, "core/llm_cursor"))
        .withUniform("CursorParams", UniformType.UNIFORM_BUFFER)
        .withVertexFormat(DefaultVertexFormat.EMPTY, VertexFormat.Mode.TRIANGLES)
        .withCull(false)
        .withBlend(BlendFunction.TRANSLUCENT)
        .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
        .withDepthWrite(false)
        .withColorWrite(true, true)
        .build();

    private static final ByteBuffer PARAMS = ByteBuffer.allocateDirect(UNIFORM_SIZE)
        .order(ByteOrder.nativeOrder());
    private static @Nullable GpuBuffer paramsBuffer;

    private LlmCursorRenderer() {
    }

    /**
     * 在 mod 事件总线上注册光标渲染管线。
     */
    public static void init(IEventBus modEventBus) {
        modEventBus.addListener(LlmCursorRenderer::registerPipelines);
    }

    private static void registerPipelines(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(LLM_CURSOR);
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

        RenderTarget target = client.getMainRenderTarget();
        GpuTextureView colorView = target.getColorTextureView();
        if (colorView == null) {
            return;
        }

        float cursorX = (float) ControlSession.renderX();
        float cursorY = (float) ControlSession.renderY();
        // OpenGL NDC：guiY=0 映射到 +1，guiY=guiH 映射到 -1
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

        GpuBuffer buffer = ensureParamsBuffer();
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.writeToBuffer(buffer.slice(), PARAMS);
        try (RenderPass pass = encoder.createRenderPass(PASS_LABEL, colorView, OptionalInt.empty())) {
            pass.setPipeline(LLM_CURSOR);
            pass.setUniform("CursorParams", buffer);
            pass.draw(0, 6);
        }
    }

    private static GpuBuffer ensureParamsBuffer() {
        GpuBuffer current = paramsBuffer;
        if (current == null || current.isClosed()) {
            current = RenderSystem.getDevice().createBuffer(
                BUFFER_LABEL,
                GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST,
                UNIFORM_SIZE
            );
            paramsBuffer = current;
        }
        return current;
    }
}
