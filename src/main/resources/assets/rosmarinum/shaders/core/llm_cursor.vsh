#version 330
#extension GL_ARB_separate_shader_objects : require

layout(push_constant, std140) uniform CursorParams {
    vec2 cursorNdc;    // 光标热点 NDC 坐标（[-1, 1]，Y 轴向上）
    vec2 halfSizeNdc;  // 局部 quad 半边长（NDC）
    vec2 resolution;   // GUI 缩放逻辑分辨率（guiW, guiH）
    float time;        // 单调运行秒数
    float press;       // 按压反馈 [0, 1]
    float pulse;       // 点击扩散脉冲进度 [0, 1]，0 表示无脉冲
    float visible;     // 全局淡入淡出不透明度 [0, 1]
    vec2 extra;        // x: 滚轮波纹 [0, 1]，y: 预留对齐
} pc;

layout(location = 0) out vec2 vLocalPx;

void main() {
    // CCW 局部 quad（覆盖光标本体 + 阴影 + 外发光 + 脉冲光环）
    vec2 corner;
    switch (gl_VertexIndex) {
        case 0: corner = vec2(-1.0, -1.0); break;
        case 1: corner = vec2( 1.0, -1.0); break;
        case 2: corner = vec2( 1.0,  1.0); break;
        case 3: corner = vec2(-1.0, -1.0); break;
        case 4: corner = vec2( 1.0,  1.0); break;
        default: corner = vec2(-1.0,  1.0); break;
    }

    vec2 localNdc = corner * pc.halfSizeNdc;
    vec2 ndc = pc.cursorNdc + localNdc;

    #ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    float z = 0.0;
    #else
    float z = -1.0;
    #endif

    gl_Position = vec4(ndc, z, 1.0);
    // 转为 GUI 逻辑像素偏移，原点在热点 (0, 0)，+X 向右、+Y 向下
    vLocalPx = localNdc * vec2(0.5, -0.5) * pc.resolution;
}
