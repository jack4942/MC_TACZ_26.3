#version 330
#extension GL_ARB_separate_shader_objects : require

// M102 真·实体热成像：把热源实体的几何重绘成纯白 silhouette（1.21.1 的二值热源 mask）。
// 顶点侧沿用原版 core/entity.vsh（DefaultVertexFormat.ENTITY），本片元只做：
//   1) 采样 Sampler0 的 alpha 做 cutout 裁剪（藤蔓/镂空纹理保持剪影正确）；
//   2) 输出纯白不透明，忽略光照/染色/叠加 —— 温度由「是否热源」二值决定。
// 输入 location 必须与 core/entity.vsh 在 ENTITY_CUTOUT（PER_FACE_LIGHTING）下一致。

uniform sampler2D Sampler0;

#ifdef PER_FACE_LIGHTING
layout(location = 2) in vec4 vertexPerFaceColorBack;
layout(location = 3) in vec4 vertexPerFaceColorFront;
#else
layout(location = 2) in vec4 vertexColor;
#endif

#ifndef NO_OVERLAY
layout(location = 5) in vec4 overlayColor;
#endif

layout(location = 6) in vec2 texCoord0;

layout(location = 0) out vec4 fragColor;

void main() {
    vec4 texel = texture(Sampler0, texCoord0);
    if (texel.a < 0.1) {
        discard;
    }
    // 二值热源：白、不透明。ShaderDrawParameters.ColorModulator 不参与，
    // 保证任何模型材质/染色下热源轮廓都是同一个纯白值。
    fragColor = vec4(1.0, 1.0, 1.0, 1.0);
}
