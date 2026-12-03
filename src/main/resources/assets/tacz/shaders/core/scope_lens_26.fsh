#version 330
#extension GL_ARB_separate_shader_objects : require

// M67: 26.3 版 scope_lens 片元着色器。
// 与 1.21.1 的 scope_lens.fsh 对应关系见 out/scope-lens-composite-M67.md：
//   Sampler0(场景色) -> InSampler(bind group 0, slot 0)
//   ShaderInstance.safeGetUniform 的一堆 uniform -> std140 UBO ScopeLens(bind group 0, slot 1)
//   ContourReady/Sampler2 轮廓解析、Sampler1 热成像 -> A4 待重建，本版走解析椭圆退化分支。
// M100: VisionMode>=3 的热成像视觉层已接回 —— 场景亮度作温度代理，三种调色板
//   （白热/黑热/铁红 IRONBOW）。
// M102: 真·实体热源采样 —— ThermalSampler 是实体按热源重绘的二值 silhouette，
//   Time.y=1 时优先用它（热源=白），否则降级到 M100 的场景亮度代理。

uniform sampler2D InSampler;
uniform sampler2D ThermalSampler;

layout(std140) uniform ScopeLens {
    vec4 Screen;   // width, height, 1/width, 1/height
    vec4 Lens;     // center.xy, radius.xy (uv space)
    vec4 Tint;     // rgb, strength
    vec4 Optical;  // distortion, aberration, edgeWidth, vignetteStrength
    vec4 Vision;   // vignetteWidth, visionMode, visionGain, visionNoise
    vec4 Time;     // sensorTime, thermalReady, aimProgress, viewFade
    vec4 Rim;      // ringWidth(半径比例), rgb(环底色)
    vec4 Mask;     // x=超椭圆指数, y=宽高比, z=外径, w=调试染色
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

// M100: 经典「铁红」(IRONBOW) 调色板，冷=深紫/黑，热=红→黄→白。
// 用一串色标线性插值，避免依赖额外的 LUT 纹理（26.3 下 sampler 绑定成本高）。
vec3 ironbow(float t) {
    t = clamp(t, 0.0, 1.0);
    const vec3 c0 = vec3(0.02, 0.00, 0.08); // 冷：近黑紫
    const vec3 c1 = vec3(0.28, 0.00, 0.42); // 紫
    const vec3 c2 = vec3(0.72, 0.06, 0.32); // 品红偏红
    const vec3 c3 = vec3(0.96, 0.36, 0.04); // 橙红
    const vec3 c4 = vec3(1.00, 0.82, 0.12); // 黄
    const vec3 c5 = vec3(1.00, 1.00, 0.92); // 热：白
    float s = t * 5.0;
    if (s < 1.0) return mix(c0, c1, s);
    if (s < 2.0) return mix(c1, c2, s - 1.0);
    if (s < 3.0) return mix(c2, c3, s - 2.0);
    if (s < 4.0) return mix(c3, c4, s - 3.0);
    return mix(c4, c5, s - 4.0);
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
    } else if (mode >= 3) {
        // M102: 真·实体热源优先。热 target 里热源 silhouette=白、背景=透明，
        // 采样屏幕空间同一 uv；Time.y 表示 target 本帧就绪。
        float heat;
        if (lens.Time.y > 0.5) {
            float source = texture(ThermalSampler, clampUv(sampleUv)).a;
            // 用 3x3 邻域轻微扩散，避免二值边缘过硬导致的锯齿（小半径）。
            vec2 px = lens.Screen.zw * 1.5;
            source = max(source, texture(ThermalSampler, clampUv(sampleUv + vec2( px.x, 0.0))).a);
            source = max(source, texture(ThermalSampler, clampUv(sampleUv + vec2(-px.x, 0.0))).a);
            source = max(source, texture(ThermalSampler, clampUv(sampleUv + vec2(0.0,  px.y))).a);
            source = max(source, texture(ThermalSampler, clampUv(sampleUv + vec2(0.0, -px.y))).a);
            heat = clamp(source + grain() * lens.Vision.w * 0.5, 0.0, 1.0);
        } else {
            // M100 降级：场景亮度作温度代理。
            heat = 1.0 - exp(-pow(max(luminance(scene), 0.0), 0.62) * lens.Vision.z);
            heat = clamp(heat + grain() * lens.Vision.w, 0.0, 1.0);
        }
        if (mode == 3) {
            color = vec3(heat);                 // 白热：越热越白
        } else if (mode == 4) {
            color = vec3(1.0 - heat);           // 黑热：越热越黑
        } else {
            color = ironbow(heat);              // 铁红
        }
    }
    // M135：本通道是一条全屏三角形，但镜片效果只该落在解析圆内。
    // 1.21.1 用目镜轮廓裁出的曲面作几何，天然不覆盖圆外；26.3 退化成解析椭圆后，
    // 若直接整屏写 alpha=1 的黑色（vignette_strength=1 时 edge 在圆外恒为 1），
    // 会把枪体、周围世界一起刷黑——这正是「满进度开镜枪体完全不在画面里」的真因。
    // 所以圆外改为回写未畸变的原画面，效果等价于「只在圆内生效」。
    vec3 plain = texture(InSampler, clampUv(uv)).rgb;
    // 1 像素级羽化，避免硬切边出现锯齿。
    float feather = max(2.0 * lens.Screen.w / max(lens.Lens.w, 0.00001), 0.0001);
    float inside = clamp((1.0 - radial) / feather, 0.0, 1.0);

    // M137：目镜筒边环。
    //
    // 1.20.1 的那圈黑边是「几何」：目镜壳体的面片正对相机，模板序列把镜孔从壳体里
    // 挖掉，剩下的环自然是「筒壁」。26.3 没有模板序列（M121 起关闭），M136 改用逐像素
    // 圆剔除代替，但壳体面片在全开镜时正好落在相机原点 = 近裁剪切面上，被 GPU 整块剪掉，
    // 于是只剩一个悬空的圆，没有筒。眼距（把模型沿视线推远）能把它推回可见区，但代价是
    // 整个枪体同时变小、且远近随开镜进度变化，观感不稳。
    //
    // 这里改用解析环：与镜孔严格同心、宽度按半径比例（随分辨率/窗口自适应），
    // 内外缘各一级羽化。等价于把 1.20.1 的筒壁近似成一条环带 —— 视觉上就是原版那圈
    // 黑边。Rim.x=0 时整段失效（回退到 M136 的「悬空圆」观感）。
    // M157：镜孔半径随开镜进度收缩（1.20.1 是 rad *= getClientAimingProgress），
    // 但枪体挖孔（gun_clip.fsh，0.42 NDC）不变 —— 收缩后让出来的那圈必须由筒壁环盖住，
    // 否则会露出被剔除掉的枪体（一圈"世界色"的洞）。所以环外径取 max(1+rim, 1/progress)：
    // radial 是以镜孔半径为 1 归一化的，镜孔在 1/progress 处正好还是 0.42 NDC。
    float progress = max(lens.Time.z, 0.02);
    // M157：镜内画面整体可见度。换弹时 1.20.1 的镜筒会随模型离开，这里只能淡出等效。
    float viewFade = clamp(lens.Time.w, 0.0, 1.0);
    // M158：镜框轮廓不再是一条与镜孔同心的环，而是「超椭圆减去镜孔圆」。
    //
    // 1.20.1 的镜框是目镜板减去镜孔圆，外轮廓等于目镜几何的剪影 —— 圆筒镜是圆，
    // 方盒镜（Elcan / 全息）是方，扁镜（C79 / AMG-10）是宽椭圆。端口从 M136 起只有
    // 一条解析环，所以 68 把瞄具全长一个样（用户报的第 ③ 条）。
    //
    // 真几何剪影在本移植里不可用：ADS 姿态下目镜投影半径只有镜孔的 37%（见
    // ScopeFrameShape 的说明），拿它当遮罩会缩成中间一个小点。所以改成把
    // 「有多方、有多宽」两个特征量出来，用超椭圆 |x/a|^n + |y|^n = 1 还原：
    // n=2 是圆/椭圆，n 越大越接近圆角方框，a 是宽高比。
    float exponent = max(lens.Mask.x, 2.0);
    float aspect = max(lens.Mask.y, 1.0);
    // 外径取三者最大值：M137 的环宽、M158 的形状外径、以及「盖住枪体挖孔」所需的 1/progress。
    float rimOuter = max(max(1.0 + max(lens.Rim.x, 0.0), lens.Mask.z), 1.0 / progress);
    vec2 shaped = vec2(abs(relative.x / max(lens.Lens.z, 0.00001)) / aspect,
                       abs(relative.y / max(lens.Lens.w, 0.00001)));
    float contour = pow(pow(shaped.x, exponent) + pow(shaped.y, exponent), 1.0 / exponent);
    // contour: 0=镜孔中心，1=超椭圆边缘；内缘 = 镜孔圆（radial=1）。
    float softRim = clamp((rimOuter - contour) / (feather * 2.0), 0.0, 1.0);
    float ringMask = clamp(softRim - inside, 0.0, 1.0) * viewFade;
    // M158 dev：把镜框整块染成品红，确认形状（-PtaczMaskDebug）。
    // 筒壁的受光：上沿亮、下沿暗，模拟顶光擦过金属环口。
    float up = clamp(-relative.y / max(lens.Lens.w, 0.00001), -1.0, 1.0);
    vec3 rimColor = lens.Rim.yzw * (0.62 + 0.34 * max(up, 0.0));
    if (lens.Mask.w > 0.5) {
        rimColor = vec3(1.0, 0.0, 1.0);
    }

    // M161：镜框之外压暗成瞄具壳体，而不是照常透出世界。
    //
    // 1.20.1 的眼点在目镜口上，框外那一片就是镜筒/机匣本身；端口的 ADS 姿态是一臂距离
    // （M160 实测：把 z 从 -0.72 推到 -0.25 或 -1.0，壳几何都不出现，只有枪体大小变），
    // 只能在这里等效：把超椭圆轮廓之外的场景色按开镜进度压向筒壁色。
    // 用 smoothstep 而不是硬切，收瞄时随 viewFade 一起退掉，不会留下矩形黑块。
    // 过渡带整段藏在镜框内部（ringMask=1 的区域），框外已经是完全压暗 —— 否则框缘
    // 会露出一条亮色描边。此前把过渡放在框外，实机就是一圈"光晕"。
    float surround = smoothstep(rimOuter - 0.30, rimOuter - 0.02, contour) * viewFade;
    vec3 shaded = mix(plain, rimColor * 0.55, surround * 0.85);
    vec3 result = mix(shaded, rimColor, ringMask);
    result = mix(result, color * (1.0 - edge), inside * viewFade);
    fragColor = vec4(result, 1.0);
}
