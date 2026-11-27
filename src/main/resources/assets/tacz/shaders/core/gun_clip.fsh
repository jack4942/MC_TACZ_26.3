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
// Lens.zw = uv 空间半径 0.21）保持同一份，换算到 NDC 就是 0.42。
// 宽高比从 ProjMat 反推，不依赖屏幕尺寸 uniform。
//
// M140：同一份着色器加 TACZ_CLIP_INSIDE 定义后语义反转为「只保留圆内」，
// 给分划板用 —— 那就是 1.20.1 模板序列对 division 做的事。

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
layout(location = 8) in vec4 vClipPos;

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
    // 0.42 = 0.21(uv 半径) * 2(uv→NDC)；x 方向乘宽高比，把 NDC 的椭圆还原成屏幕上的正圆。
    // M140：NDC 在片元里由裁剪空间坐标除 w 得到 —— 见 gun_clip.vsh 顶部关于
    // 「比值不能插值」的说明。近裁剪保证 w > 0，但仍加个下限防 0 除。
    float clipAspect = ProjMat[1][1] / max(abs(ProjMat[0][0]), 1e-6);
    // M141：相机背后的几何（m1866 的木质枪托在开镜时整段落到 w<0）必须先丢掉。
    // 之前用 max(w, 1e-6) 防除零，负 w 被钳成极小正数 → NDC 变得极大 → 被判成「圆外」
    // 而保留下来，实机就是镜孔里那块棕色楔形。
    if (vClipPos.w <= 0.0) {
        discard;
    }
    vec2 clipNdc = vClipPos.xy / vClipPos.w;
    float clipRadius = length(vec2(clipNdc.x * clipAspect, clipNdc.y));
#ifdef TACZ_CLIP_INSIDE
    // M140：圆内保留。分划板（1.20.1 的 division，整块 96～250 单位宽）走这一条 ——
    // 原版靠模板把它裁进眼框，这里用同一个解析圆裁出同样的形状。
    // 少了这一条，分划板要么整块糊满屏幕，要么被尺寸上限整个挡掉 ——
    // 1866 4x / 1873 6x / Retro 2x 就是后者，开镜只剩一片镜片辉光。
    if (clipRadius >= 0.42) {
        discard;
    }
#else
    // M136：镜孔圆内整块剔除（枪体 / 镜身用）。
    if (clipRadius < 0.42) {
        discard;
    }
#endif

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
