#version 150

in vec3 Position;
in vec2 UV0;

out vec2 vLocalPx;

void main() {
    gl_Position = vec4(Position.xy, 0.0, 1.0);
    // 原点位于光标热点 (0, 0)，+X 向右、+Y 向下（GUI 逻辑像素）
    vLocalPx = UV0;
}
