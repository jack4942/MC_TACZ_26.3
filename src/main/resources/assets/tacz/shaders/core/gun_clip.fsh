#version 330
#extension GL_ARB_separate_shader_objects : require

// M136：与 minecraft:core/entity 的片元着色器一一对应，新增的只有 main() 开头那段
// 「镜孔圆剔除」。
//
// 1.20.1 靠模板缓冲把目镜「挖孔」：先用圆形三角扇把目镜区域的值取反，再把目镜板
// 画在「圆外」，把分划画在「圆内」。于是开镜时能看到一圈厚实的黑色镜筒边环，
// 环内是干净的远景 —— 那正是「确实在透过瞄具看」的观感来源。
//
// 26.3 的模板序列从 M121 起默认关闭，本移植改用几何剔除来等价：开镜时把落在
// 镜孔圆内的枪体/镜身几何整块 discard 掉，剩下的目镜板自然成为那圈黑边环。
// 圆的参数与镜片合成通道（assets/tacz/shaders/core/scope_lens_26.fsh 的
// Lens.zw = uv 空间半径 0.48）保持同一份，换算到 NDC 就是 0.96。
// 宽高比从 ProjMat 反推，不依赖屏幕尺寸 uniform。

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>
// M136：ProjMat 属于独立的 Projection UBO（顶点阶段由 projection.glsl 引入）。
// separate shader objects 下片元阶段要自己再引入一次，否则 ProjMat 未声明。
#include <minecraft:projection.glsl>
#include <minecraft:oit.glsl>

uniform sampler2D Sampler0;

#ifdef DISSOLVE
uniform sampler2D DissolveMaskSampler;
#endif

#ifdef GLINT
uniform sampler2D GlintSampler;
#endif

layout(location = 0) in float sphericalVertexDistance;
layout(location = 1) in float cylindricalVertexDistance;
#ifdef PER_FACE_LIGHTING
layout(location = 2) in vec4 vertexPerFaceColorBack;
layout(location = 3) in vec4 vertexPerFaceColorFront;
#else
layout(location = 2) in vec4 vertexColor;
#endif

#ifndef EMISSIVE
layout(location = 4) in vec4 lightMapColor;
#endif

#ifndef NO_OVERLAY
layout(location = 5) in vec4 overlayColor;
#endif

layout(location = 6) in vec2 texCoord0;
#ifdef GLINT
layout(location = 7) in vec2 texCoordGlint;
#endif
layout(location = 8) in vec2 vNdc;

#ifndef OIT_ALPHA_ONLY
layout(location = 0) out vec4 fragColor;
#endif

vec4 calculateFinalColor(vec4 color) {
    #ifndef NO_OVERLAY
    color.rgb = mix(overlayColor.rgb, color.rgb, overlayColor.a);
    #endif

    #ifndef EMISSIVE
    color *= lightMapColor;
    #endif

    #ifdef GLINT
    vec4 glintColor = GlintAlpha * texture(GlintSampler, texCoordGlint);
    // Matches BlendFuntion.GLINT
    color.rgb += glintColor.rgb * glintColor.rgb;
    #endif

    #ifdef OIT_ACCUMULATE
    color = sampleColorForAccumulation(color);
    vec4 fogColor = vec4(FogColor.rgb * color.a, FogColor.a);
    #else
    vec4 fogColor = FogColor;
    #endif

    return apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, fogColor);
}

void main() {
    // M136：镜孔圆内整块剔除。0.42 = 0.21(uv 半径) * 2(uv→NDC)；
    // x 方向乘宽高比，把 NDC 的椭圆还原成屏幕上的正圆。
    float clipAspect = ProjMat[1][1] / max(abs(ProjMat[0][0]), 1e-6);
    if (length(vec2(vNdc.x * clipAspect, vNdc.y)) < 0.42) {
        discard;
    }

    vec4 color = texture(Sampler0, texCoord0);

    #ifdef OIT_ADDITIVE
    color.a = min(0.99, color.a);
    #endif

    #ifdef ALPHA_CUTOUT
    if (color.a < ALPHA_CUTOUT) {
        discard;
    }
    #endif

    #ifdef PER_FACE_LIGHTING
    vec4 faceVertexColor = gl_FrontFacing ? vertexPerFaceColorFront : vertexPerFaceColorBack;
    #else
    vec4 faceVertexColor = vertexColor;
    #endif

    #ifdef DISSOLVE
    if (faceVertexColor.a < texture(DissolveMaskSampler, texCoord0).a) {
        discard;
    }
    // The dissolve effect entirely replaces translucency
    faceVertexColor.a = 1.0;
    #endif

    color *= faceVertexColor * ColorModulator;

    #ifdef GLINT
    color.a = max(color.a, GlintAlpha);
    #endif

    #ifdef OIT_ALPHA_ONLY
    executeAlphaOnlyPhase(gl_FragCoord.z, color.a);
    #else
    fragColor = calculateFinalColor(color);
    #endif
}
