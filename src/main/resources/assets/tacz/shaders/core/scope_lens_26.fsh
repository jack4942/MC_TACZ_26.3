#version 330
#extension GL_ARB_separate_shader_objects : require

// M67: 26.3 版 scope_lens 片元着色器。
// 与 1.21.1 的 scope_lens.fsh 对应关系见 out/scope-lens-composite-M67.md：
//   Sampler0(场景色) -> InSampler(bind group 0, slot 0)
//   ShaderInstance.safeGetUniform 的一堆 uniform -> std140 UBO ScopeLens(bind group 0, slot 1)
//   ContourReady/Sampler2 轮廓解析、Sampler1 热成像 -> A4 待重建，本版走解析椭圆退化分支。

uniform sampler2D InSampler;

layout(std140) uniform ScopeLens {
    vec4 Screen;   // width, height, 1/width, 1/height
    vec4 Lens;     // center.xy, radius.xy (uv space)
    vec4 Tint;     // rgb, strength
    vec4 Optical;  // distortion, aberration, edgeWidth, vignetteStrength
    vec4 Vision;   // vignetteWidth, visionMode, visionGain, visionNoise
    vec4 Time;     // sensorTime, unused x3
} lens;

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

vec2 clampUv(vec2 uv) {
    vec2 halfTexel = 0.5 * lens.Screen.zw;
    return clamp(uv, halfTexel, 1.0 - halfTexel);
}

float luminance(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float grain() {
    vec2 pixel = floor(gl_FragCoord.xy);
    float frame = floor(lens.Time.x * 30.0);
    return fract(sin(dot(pixel, vec2(12.9898, 78.233)) + frame * 37.719) * 43758.5453) - 0.5;
}

void main() {
    vec2 uv = texCoord;
    vec2 relative = uv - lens.Lens.xy;
    float radial = length(relative / max(lens.Lens.zw, vec2(0.00001)));
    // 解析椭圆边缘距离：0 在镜孔边缘，1 在正中心；圆外钳到 0（随暗角被压黑）。
    float toEdge = 1.0 - clamp(radial, 0.0, 1.0);

    float ramp = 0.0;
    float edge = 0.0;
    if (lens.Optical.z > 0.0) {
        float width = 0.155 * lens.Optical.z;
        ramp = 1.0 - smoothstep(0.0, min(width * 3.0, 1.0), toEdge);
    }
    if (lens.Optical.w > 0.0 && lens.Vision.x > 0.0) {
        float falloff = toEdge / (0.155 * lens.Vision.x);
        edge = exp(-falloff * falloff) * lens.Optical.w;
    }

    // 在屏幕空间取样，避免手部 FOV 把场景二次放大。
    vec2 sampleUv = uv - relative * lens.Optical.x * ramp;
    int mode = int(lens.Vision.y + 0.5);
    bool digital = mode == 1 || mode == 2;
    vec2 split = digital ? vec2(0.0) : relative * lens.Optical.y * ramp;
    vec3 scene = vec3(
        texture(InSampler, clampUv(sampleUv - split)).r,
        texture(InSampler, clampUv(sampleUv)).g,
        texture(InSampler, clampUv(sampleUv + split)).b
    );

    vec3 color = mix(scene, scene * lens.Tint.rgb, lens.Tint.a);
    if (mode == 1 || mode == 2) {
        // 数字传感器先转单色信号，再套荧光屏调色板（夜视绿 / 夜视白）。
        float signal = 1.0 - exp(-pow(max(luminance(scene), 0.0), 0.65) * lens.Vision.z);
        signal = clamp(signal + grain() * lens.Vision.w, 0.0, 1.0);
        vec3 phosphor = mode == 1 ? vec3(0.18, 1.0, 0.28) : vec3(0.82, 0.94, 1.0);
        color = phosphor * signal;
    }
    // A4 之前 visionMode >= 3（热成像）按普通光学镜片处理：没有热成像 target 可采样。
    fragColor = vec4(color * (1.0 - edge), 1.0);
}
