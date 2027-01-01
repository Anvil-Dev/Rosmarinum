#version 330
#extension GL_ARB_separate_shader_objects : require

layout(push_constant, std140) uniform CursorParams {
    vec2 cursorNdc;
    vec2 halfSizeNdc;
    vec2 resolution;
    float time;
    float press;
    float pulse;
    float visible;
    vec2 extra;
} pc;

layout(location = 0) in vec2 vLocalPx;

layout(location = 0) out vec4 fragColor;

const float PI = 3.14159265359;

// 迷迭香配色（紫靛 → 薰衣草 → 薄荷青）柔和流转
vec3 rosmarinumGradient(float t) {
    vec3 violet = vec3(0.545, 0.361, 0.965);   // #8B5CF6
    vec3 lavender = vec3(0.655, 0.545, 0.980); // #A78BFA
    vec3 teal = vec3(0.176, 0.831, 0.749);     // #2DD4BF
    vec3 mint = vec3(0.204, 0.827, 0.600);     // #34D399

    float w = 0.5 + 0.5 * sin(t * 2.0 * PI);
    vec3 cool = mix(violet, lavender, 0.5 + 0.5 * sin(t * 2.0 * PI + 1.2));
    vec3 fresh = mix(teal, mint, 0.5 + 0.5 * cos(t * 2.0 * PI + 0.6));
    return mix(cool, fresh, smoothstep(0.08, 0.92, w));
}

// 经典圆角指针箭头有向距离场（热点精确对齐 (0, 0)，+X 向右、+Y 向下）
float sdCursorArrow(vec2 p) {
    // 尖端夹角约 45.2°，外法线角平分线 (-0.385, -0.923)；
    // 整体内移 R * bisector 后，外轮廓圆角顶点精确落在 (0, 0)。
    const float R = 0.68;
    const vec2 SHIFT = vec2(0.385, 0.923) * R;

    vec2 v[7];
    v[0] = vec2(0.0,  0.0)  + SHIFT;
    v[1] = vec2(0.0,  16.4) + SHIFT;
    v[2] = vec2(4.1,  12.6) + SHIFT;
    v[3] = vec2(7.2,  19.4) + SHIFT;
    v[4] = vec2(8.9,  18.6) + SHIFT;
    v[5] = vec2(5.9,  11.9) + SHIFT;
    v[6] = vec2(11.5, 11.4) + SHIFT;

    float d = dot(p - v[0], p - v[0]);
    float s = 1.0;
    for (int i = 0, j = 6; i < 7; j = i, i++) {
        vec2 e = v[j] - v[i];
        vec2 w = p - v[i];
        vec2 b = w - e * clamp(dot(w, e) / dot(e, e), 0.0, 1.0);
        d = min(d, dot(b, b));
        bvec3 cond = bvec3(p.y >= v[i].y, p.y < v[j].y, e.x * w.y > e.y * w.x);
        if (all(cond) || all(not(cond))) {
            s = -s;
        }
    }
    return s * sqrt(d) - R;
}

// 预乘 Alpha 叠加辅助函数（避免分层合成出现暗边）
void blendOver(inout vec3 premulRgb, inout float outAlpha, vec3 color, float alpha) {
    float a = clamp(alpha, 0.0, 1.0);
    premulRgb = color * a + premulRgb * (1.0 - a);
    outAlpha = a + outAlpha * (1.0 - a);
}

void main() {
    float visibility = clamp(pc.visible, 0.0, 1.0);
    if (visibility <= 0.001) {
        discard;
    }

    float press = clamp(pc.press, 0.0, 1.0);
    float pulse = clamp(pc.pulse, 0.0, 1.0);
    float scrollPulse = clamp(pc.extra.x, 0.0, 1.0);
    float time = pc.time;

    // 围绕热点 (0, 0) 缩放，按压时指针本体微缩但尖端保持锁定在目标点
    float scale = mix(1.0, 0.88, press);
    vec2 pArrow = vLocalPx / scale;

    float dArrow = sdCursorArrow(pArrow);
    float aaArrow = max(fwidth(dArrow), 0.001);

    // 阴影随按压略微贴近屏幕，增强立体点击感
    vec2 shadowOffset = mix(vec2(1.35, 2.05), vec2(0.75, 1.15), press);
    float dShadow = sdCursorArrow(pArrow - shadowOffset);
    float aaShadow = max(fwidth(dShadow), 0.001);

    // 柔和梯度相位（随时间缓慢流动）
    float gradPhase = (pArrow.x + pArrow.y * 0.85) * 0.032 - time * 0.24;
    vec3 rimColor = rosmarinumGradient(gradPhase);
    float breath = 0.86 + 0.14 * sin(time * 2.4);
    float glowBoost = mix(1.0, 1.55, press);

    vec3 premulRgb = vec3(0.0);
    float outAlpha = 0.0;

    // 1. 点击扩散脉冲光环（以未缩放的精确热点 (0, 0) 为圆心）
    if (pulse > 0.001 && pulse < 0.999) {
        float distHot = length(vLocalPx);
        float aaHot = max(fwidth(distHot), 0.001);

        float ease = 1.0 - pow(1.0 - pulse, 3.0);
        float ringR = mix(1.5, 25.0, ease);
        float ringFade = pow(1.0 - pulse, 1.35);
        float ringW = mix(1.9, 1.05, pulse);

        float angle = atan(vLocalPx.y, vLocalPx.x) / (2.0 * PI);
        vec3 pulseCol = rosmarinumGradient(angle * 0.85 + time * 0.35 + pulse * 0.6);

        float dRing = abs(distHot - ringR) - ringW * 0.5;
        float ringMask = 1.0 - smoothstep(-aaHot, aaHot, dRing);
        float ringHalo = exp(-max(dRing, 0.0) * 0.42) * 0.42;

        // 轻微内圈余波
        float pulse2 = clamp((pulse - 0.14) / 0.86, 0.0, 1.0);
        float ring2Mask = 0.0;
        if (pulse2 > 0.001 && pulse2 < 0.999) {
            float ease2 = 1.0 - pow(1.0 - pulse2, 2.6);
            float r2 = mix(1.0, 15.5, ease2);
            float dRing2 = abs(distHot - r2) - 0.55;
            ring2Mask = (1.0 - smoothstep(-aaHot, aaHot, dRing2)) * pow(1.0 - pulse2, 1.6) * 0.55;
        }

        blendOver(premulRgb, outAlpha, mix(pulseCol, vec3(0.95, 0.97, 1.0), 0.25), ringHalo * ringFade);
        blendOver(premulRgb, outAlpha, mix(pulseCol, vec3(1.0), 0.35), ringMask * ringFade * 0.90);
        blendOver(premulRgb, outAlpha, pulseCol, ring2Mask);
    }

    // 2. 滚轮交互薄荷青波纹（柔和提示滚动反馈）
    if (scrollPulse > 0.001) {
        vec2 scrollOrigin = vec2(12.8, 7.6);
        float distScroll = length(vLocalPx - scrollOrigin);
        float aaScroll = max(fwidth(distScroll), 0.001);
        float sRadius = mix(11.5, 4.2, scrollPulse);
        float dScrollRing = abs(distScroll - sRadius) - 0.62;
        float scrollMask = 1.0 - smoothstep(-aaScroll, aaScroll, dScrollRing);
        float scrollGlow = exp(-max(dScrollRing, 0.0) * 0.55) * 0.30;
        vec3 scrollCol = mix(vec3(0.204, 0.827, 0.600), vec3(0.176, 0.831, 0.749), 0.5);
        blendOver(premulRgb, outAlpha, scrollCol, (scrollMask * 0.65 + scrollGlow) * scrollPulse);
    }

    // 3. 分层柔和投影（保证亮白提示框与纯黑背景上均有清晰立体感）
    float softShadow = (1.0 - smoothstep(-aaShadow, 5.2, dShadow)) * 0.24;
    float tightShadow = (1.0 - smoothstep(-aaShadow, 1.85, dShadow)) * 0.32;
    vec3 shadowColor = vec3(0.055, 0.040, 0.115);
    blendOver(premulRgb, outAlpha, shadowColor, softShadow);
    blendOver(premulRgb, outAlpha, shadowColor, tightShadow);

    // 4. 迷迭香外发光（静止时呼吸微光，按压时提亮）
    float outerGlow = exp(-max(dArrow, 0.0) * 0.44) * (1.0 - smoothstep(4.0, 12.5, dArrow));
    float glowAlpha = outerGlow * 0.27 * breath * glowBoost;
    blendOver(premulRgb, outAlpha, rimColor, glowAlpha);

    // 5. 极细深色外衬（提升白底对比度，避免浅色界面轮廓发虚）
    float outerBevel = 1.0 - smoothstep(-aaArrow, aaArrow, dArrow - 0.42);
    blendOver(premulRgb, outAlpha, vec3(0.110, 0.082, 0.205), outerBevel * 0.58);

    // 6. 指针主体轮廓（外描边为流光迷迭香渐变）
    float bodyMask = 1.0 - smoothstep(-aaArrow, aaArrow, dArrow);
    vec3 strokeCol = mix(rimColor, vec3(0.95, 0.98, 1.0), press * 0.38 + 0.08 * breath);
    blendOver(premulRgb, outAlpha, strokeCol, bodyMask);

    // 7. 极光亮银白至微蓝紫内填充
    float strokeWidth = 1.55;
    float innerMask = 1.0 - smoothstep(-aaArrow, aaArrow, dArrow + strokeWidth);
    float fillGrad = clamp((pArrow.x * 0.038 + pArrow.y * 0.032), 0.0, 1.0);
    vec3 innerTop = vec3(0.985, 0.992, 1.000);
    vec3 innerBot = vec3(0.875, 0.885, 0.985);
    vec3 innerCol = mix(innerTop, innerBot, smoothstep(0.0, 1.0, fillGrad));

    // 左边缘柔和镜面高光带
    float bevelLight = exp(-max(-(dArrow + strokeWidth), 0.0) * 0.95)
        * (1.0 - smoothstep(0.5, 12.0, pArrow.y))
        * (1.0 - smoothstep(0.0, 7.0, pArrow.x));
    innerCol = mix(innerCol, vec3(1.0), bevelLight * 0.35);

    blendOver(premulRgb, outAlpha, innerCol, innerMask);

    // 8. 尖端热点微高光（克制指示精确点击点）
    float hotDist = length(pArrow - vec2(1.05, 1.25));
    float hotDot = exp(-hotDist * hotDist * 0.58) * innerMask;
    vec3 hotCol = mix(vec3(1.0), vec3(0.60, 0.98, 0.88), 0.25 + 0.20 * press);
    blendOver(premulRgb, outAlpha, hotCol, hotDot * (0.48 + 0.30 * press));

    // 统一乘以淡入淡出透明度，并反预乘输出以匹配 BlendFunction.TRANSLUCENT
    outAlpha *= visibility;
    if (outAlpha <= 0.0005) {
        discard;
    }
    vec3 outRgb = (premulRgb * visibility) / outAlpha;
    fragColor = vec4(clamp(outRgb, 0.0, 1.0), clamp(outAlpha, 0.0, 1.0));
}
