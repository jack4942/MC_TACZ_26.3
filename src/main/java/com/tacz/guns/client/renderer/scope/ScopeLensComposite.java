package com.tacz.guns.client.renderer.scope;

import com.mojang.blaze3d.buffers.Std140Builder;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.client.resource.pojo.display.attachment.ScopeLensConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.OptionalDouble;

/**
 * M67：瞄准镜片的 26.3 合成通道（方案 A 的 A1′ + A2）。
 *
 * <p>1.21.1 版是在 {@code TextureTarget} 上绑 FBO、用 {@code ShaderInstance} 画一个全屏四边形，
 * 采样「主目标颜色 + 模板抠出的轮廓」做畸变/暗角/热成像。26.3 把 {@code ShaderInstance}、
 * {@code bindWrite}、即时 GL 全部移除，改成 {@code RenderPipeline} + {@code RenderPass}，
 * 因此这里按原版 {@code INTEGRATE_DEPTH} / {@code ENTITY_OUTLINE_BLIT} 的范式重建：
 *
 * <ol>
 *   <li>{@code copyColorFrom(main)} 把当前帧颜色整张拷进自己的 {@link TextureTarget}
 *       —— <b>必须中转</b>：同一张纹理不能在一个 pass 里同时作为颜色附件和采样源。</li>
 *   <li>开一个以主目标颜色为附件、{@code load} 不 clear 的 {@link RenderPass}，
 *       用 {@code core/screenquad} 全屏三角形（无顶点缓冲）采样副本并写回。</li>
 *   <li>镜头参数走自定义 std140 UBO（{@code ScopeLens}），避免每帧重建 pipeline；
 *       shader 是 26.3 格式的 GLSL 330 + separate shader objects。</li>
 * </ol>
 *
 * <p><b>当前实现范围（A2）</b>：解析椭圆镜孔（旧 shader 的 {@code ContourReady == 0}
 * 退化分支）、畸变、色差、暗角、镜片染色、夜视绿/白数字传感器。
 * <b>尚未实现（A4）</b>：模板轮廓解析、热成像目镜（需要额外的实体重绘 target 与第二个 sampler）、
 * 多目镜分层合成。这些在 {@code out/scope-lens-composite-M67.md} 里逐条列明。
 *
 * <p><b>M135 边界</b>：本通道是一条全屏三角形（{@code pass.draw(3, 1, 0, 0)}），但镜片效果必须
 * 只落在解析圆内 —— 圆外回写未畸变的原画面，详见 {@code scope_lens_26.fsh} 的 {@code inside}。
 * 1.21.1 用目镜轮廓裁出的曲面作几何，天然不覆盖圆外；26.3 没有模板轮廓，只能靠这条遮罩
 * 来避免把枪体和周围世界一起刷黑（那正是「满进度开镜枪体完全不在画面里」的一半原因）。
 *
 * <p><b>M137 目镜筒边环</b>：M136 把镜孔做成居中正圆后，画面里只剩一个悬空的圆 ——
 * 1.20.1 那圈厚实的黑色筒壁不见了。原因是几何而非着色：全开镜时瞄具 {@code view} 节点
 * 对齐到相机原点，目镜壳体面片正好落在近裁剪切面上被整块剪掉。眼距（把模型沿视线推远）
 * 能推回壳体，但同时把整个枪体缩小、且远近随开镜进度漂移。这里改为在同一通道里画一条
 * <b>与镜孔严格同心的解析环</b>（{@link #RIM_WIDTH_RATIO}），效果等价、参数稳定。
 *
 * <p>激活条件：本帧由 {@code BedrockAttachmentModel} 登记了镜片配置、玩家正在 ADS、
 * 且 {@code -Dtacz.dev.noLens} 未设置。任何渲染异常只影响镜片，降级为「普通镜筒观感」，
 * 不会中断渲染帧。
 *
 * <p><b>M68 更正</b>：M67 曾认为「真实 ADS 在 26.3 下不可达」并加了 {@code forceLens}
 * 兜底；实为 dev 脚本没有模拟「按住右键」，被 {@code AimKey} 每 tick 的 HOLD_TO_AIM
 * 同步覆盖成 {@code aim(false)}。修复 dev 输入模拟后，本门禁已由生产路径自然满足，
 * 兜底开关已移除。详见 {@code out/real-ads-restore-M68.md}。
 */
public final class ScopeLensComposite {

    /** 26.3 shader 路径：{@code assets/tacz/shaders/core/scope_lens_26.fsh}。 */
    private static final Identifier FRAGMENT_SHADER =
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "core/scope_lens_26");

    /** 自定义 std140 UBO，名字必须与 {@code pass.setUniform("ScopeLens", ...)} 一致。 */
    public static final BindGroupLayout LENS_INFO = BindGroupLayout.builder()
            .withUniform("ScopeLens", UniformType.UNIFORM_BUFFER)
            .build();

    /**
     * M102：第二 sampler（热成像 target），保留 shader 里 InSampler/ThermalSampler 命名。
     * 用独立 layout 而非 {@code BindGroupLayouts.IN_SAMPLER}，避免改动现有 InSampler 绑定。
     */
    private static final BindGroupLayout THERMAL_SAMPLER = BindGroupLayout.builder()
            .withUniform("ThermalSampler", UniformType.COMBINED_IMAGE_SAMPLER)
            .build();

    /**
     * M158：镜框形状（超椭圆）。不额外绑纹理 —— 形状是加载期从目镜几何量出来的两个数
     * （指数 + 宽高比），走 UBO 的 {@code Mask} 槽位，见 {@link ScopeFrameShape}。
     */

    /**
     * 全屏合成管线。刻意不带 {@code GLOBALS_SNIPPET}：本 shader 不用 {@code Globals}，
     * 也不调用 {@code RenderSystem.bindDefaultUniforms(pass)}，与原版
     * {@code RenderPipelines.INTEGRATE_DEPTH} 的形状完全一致。
     */
    public static final RenderPipeline LENS_PIPELINE = RenderPipeline.builder()
            .withLocation("pipeline/tacz_scope_lens")
            .withVertexShader("core/screenquad")
            .withFragmentShader(FRAGMENT_SHADER)
            .withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
            .withBindGroupLayout(THERMAL_SAMPLER)
            .withBindGroupLayout(LENS_INFO)
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .withDepthStencilState(new DepthStencilState(CompareOp.ALWAYS_PASS, false))
            .build();

    /** 8 个 vec4：Screen / Lens / Tint / Optical / Vision / Time / Rim / Mask。std140 下每个 vec4 正好 16 字节。 */
    private static final int UBO_SIZE = 8 * 16;

    /**
     * M157：镜内画面的最低开镜进度。
     *
     * <p>必须与 {@code FirstPersonRenderEvent#isScopeHoleActive} 的阈值一致 —— 那边管
     * 「枪体挖孔」，这边管「镜片合成」，两者是同一块镜孔的两半。之前一边用二值
     * {@code isAim()}、一边用进度，松手时镜片先灭、镜孔后灭，实机就是两段跳。
     */
    private static final float MIN_PROGRESS = 0.02F;

    /** M157：镜内画面可见度每帧逼近的步长。0.22 ≈ 5 帧（80ms）完成淡入淡出。 */
    private static final float FADE_STEP = 0.22F;

    /**
     * M157：镜内画面可见度。0 = 完全退场，1 = 完整。
     *
     * <p>1.20.1 的镜筒壁与镜片边缘都是<b>模型几何</b>，换弹动画把瞄具带走时，镜框自然
     * 跟着离开画面；端口的筒壁是解析环（M137），不会跟着模型走。换弹期间把本值压到 0，
     * 让镜框/镜片退场，等效成 1.20.1 那个观感（世界仍然保持放大，与 1.20.1 一致）。
     */
    private static float viewFade = 1.0F;

    /**
     * M137：目镜筒边环宽度，单位是<b>镜孔半径的比例</b>（不是屏幕比例）。
     *
     * <p>0.09 对应半径的 9%：480p（半径约 100px）下约 9px，1080p（半径约 226px）下约 20px，
     * 与 1.20.1 官方开镜截图里那圈筒壁的占比一致。改这个值不影响镜孔、
     * 不影响几何剔除半径（那由 {@code radiusY} 决定），只改变环带厚度。
     * 取值实测见 {@code out/scope-rim-M137.md}（0.055 偏细、0.13 起开始吃掉镜孔）。
     *
     * <p>可用 {@code -Dtacz.dev.rimWidth=<比例>} 覆盖（0 表示关掉边环，回退到 M136 观感）。
     */
    private static final float RIM_WIDTH_RATIO =
            Float.parseFloat(System.getProperty("tacz.dev.rimWidth", "0.09"));

    /** M137：筒壁底色（近黑，略偏冷），实际亮度由 shader 按受光方向在 0.62～0.96 间缩放。 */
    private static final float RIM_R = 0.070f;
    private static final float RIM_G = 0.072f;
    private static final float RIM_B = 0.080f;

    /**
     * M158：镜框外径（以镜孔半径为 1）。决定框有多厚 —— 1.18 对应半径的 18%。
     *
     * <p>与 M137 的环宽不同：环宽只描述「一条与圆同心的带子」，而这里的外轮廓可以是
     * 圆角方框（Elcan）、椭圆（C79）或圆（ACOG），厚度是轮廓到镜孔的距离。
     */
    private static final float RIM_OUTER_SCALE =
            Float.parseFloat(System.getProperty("tacz.dev.rimOuter", "1.15"));

    /** 与 {@code GpuDevice#createBuffer} 的 usage 位一致（沿用 {@code GlobalSettingsUniform} 的值）。 */
    private static final int UBO_USAGE = 136;

    private static TextureTarget sceneCopy;
    private static GpuBuffer lensUbo;
    private static ScopeLensConfig active;
    private static boolean degradeReported;
    /** 只在 dev 自检下打一次，证明通道真的被激活过。 */
    private static boolean activationLogged;
    /** M102 dev：热 target 渲染日志只打一次。 */
    private static boolean thermalRenderLogged;
    /** M67 定位用：ADS 期间只打前几条门禁状态，避免每帧刷屏。 */
    private static boolean activateLogged;
    private static int aimDiagCount;
    /** M158：本帧镜框形状（由瞄具模型在提交时带进来）。 */
    private static ScopeFrameShape activeShape = ScopeFrameShape.ROUND;

    private ScopeLensComposite() {
    }

    /** 帧开始（{@code RenderFrameEvent.Pre}）：清掉上一帧登记的镜片配置。 */
    public static void beginFrame() {
        active = null;
    }

    /**
     * 由 {@code BedrockAttachmentModel#submit} 在第一人称镜片段登记时调用。
     * 只保存引用，真正的激活判定（是否 ADS）留到绘制期。
     */
    public static void activate(ScopeLensConfig config, ScopeFrameShape shape) {
        if (config != null) {
            active = config;
            activeShape = shape == null ? ScopeFrameShape.ROUND : shape;
        }
    }

    /** 兼容旧调用点（没有形状信息时按正圆处理）。 */
    public static void activate(ScopeLensConfig config) {
        activate(config, ScopeFrameShape.ROUND);
    }

    /** 供 dev 自检查询。 */
    public static boolean hasActiveLens() {
        return active != null;
    }

    /**
     * 在手部 pass 回放之后执行：把主目标颜色经镜片着色器写回主目标。
     *
     * <p>调用点必须满足「主目标已经画完世界 + 手部 + 镜片段、但 2D HUD 还没画」，
     * 26.3 的 {@code renderItemInHand} RETURN 正好是这个位置。
     */
    public static void render() {
        boolean dev = Boolean.getBoolean("tacz.dev.scopeSelfTest");
        boolean noLens = Boolean.getBoolean("tacz.dev.noLens");
        // M68: 移除 M67 的 forceLens 兜底。ADS 被 AimKey 每 tick 覆盖的根因修好后，
        // 生产门禁 isAim() 本身就是可达的，不需要任何渲染层旁路。
        Minecraft minecraft = Minecraft.getInstance();
        LocalPlayer player = minecraft.player instanceof LocalPlayer localPlayer ? localPlayer : null;
        // M157：门禁改用连续进度，与枪体挖孔同源。1.20.1 的镜孔半径乘了开镜进度
        // （BedrockAttachmentModel#renderOcularAndDivision：rad *= getClientAimingProgress），
        // 端口原先写死 0.42，收瞄时圆不缩，于是「瞄具收了镜片没收」。
        float progress = player == null ? 0.0F
                : Mth.clamp(IClientPlayerGunOperator.fromLocalPlayer(player).getClientAimingProgress(1.0F), 0.0F, 1.0F);
        boolean reloading = player != null
                && IGunOperator.fromLivingEntity(player).getSynReloadState().getStateType().isReloading();
        RenderTarget main = minecraft.gameRenderer == null ? null : minecraft.gameRenderer.mainRenderTarget();
        boolean targetOk = main != null && main.getColorTextureView() != null && main.width > 0 && main.height > 0;
        boolean eligible = active != null && targetOk && progress > MIN_PROGRESS;

        if (dev && eligible && aimDiagCount++ < 4) {
            GunMod.LOGGER.info("[M157] lens gate: active={}, progress={}, reloading={}, noLens={}, targetOk={}, segments={}",
                    active != null, progress, reloading, noLens, targetOk, ScopePass.lastExecutedSegments());
        }

        // M157：换弹 → 镜内画面淡出（等效 1.20.1 里镜筒随换弹动画离开），其余情况淡入。
        float target = eligible && !reloading && !noLens ? 1.0F : 0.0F;
        viewFade += Mth.clamp(target - viewFade, -FADE_STEP, FADE_STEP);
        if (!eligible) {
            // 已经退到阈值以下：孔与镜片都该关，且下次开镜要从完整可见开始。
            viewFade = 1.0F;
            return;
        }
        // M157：镜内画面再乘一道随开镜进度下降的淡出。
        //
        // 枪体挖孔的半径仍是写死的 0.42 NDC（进程内改不了，见 gun_clip.fsh 说明），
        // 而筒壁环要负责把它盖住 —— 于是进度越低、黑盘越大。1.20.1 的黑区边界是
        // 目镜板本身（只有目镜那么大），不会涨成一个半屏黑饼。这里用淡出等效：
        // 0.75 起开始变淡，0.30 全透明，黑盘还没来得及变大就已经化掉了。
        float picture = Mth.clamp((progress - 0.30F) / 0.45F, 0.0F, 1.0F);
        float fade = viewFade * picture;
        if (noLens || fade <= 0.001F) {
            return;
        }

        if (dev && !activationLogged) {
            activationLogged = true;
            GunMod.LOGGER.info("[M67] lens composite active: aim=true, size={}x{}, segments={}, "
                            + "distortion={}, vignette={}, visionMode={}",
                    main.width, main.height, ScopePass.lastExecutedSegments(),
                    active.getDistortion(), active.getVignetteStrength(), active.getVisionMode());
        }

        try {
            // M158：传 fade（进度淡出 × 换弹淡出）而不是 viewFade。镜框外径按 1/progress
            // 补宽来盖住枪体挖孔，进度越低盘越大；不乘这里的话，收瞄到 p≈0.4 时会甩出
            // 一块占满半屏的黑/色圆盘。1.20.1 的黑区始终只有目镜板那么大。
            renderLens(minecraft, main, active, progress, fade);
        } catch (Throwable t) {
            // 一次完整栈 + 后续 debug：任何单帧失败都退化成「没有镜片特效」，
            // 枪体/镜筒/世界照常可见，绝不让整个渲染帧崩掉。
            if (!degradeReported) {
                degradeReported = true;
                GunMod.LOGGER.error("[M67] scope lens composite failed; degrading to plain scope for "
                        + "the rest of the session", t);
            } else {
                GunMod.LOGGER.debug("[M67] scope lens composite failed again: {}", t.toString());
            }
        }
    }

    private static void renderLens(Minecraft minecraft, RenderTarget main, ScopeLensConfig config,
                                   float progress, float fade) {
        int width = main.width;
        int height = main.height;
        if (sceneCopy == null) {
            sceneCopy = new TextureTarget("tacz_scope_scene", width, height, GpuFormat.RGBA8_UNORM, null);
        } else if (sceneCopy.width != width || sceneCopy.height != height) {
            sceneCopy.resize(width, height);
        }

        // 同一张纹理不能同时当附件与采样源：先整张拷进自己的 target。
        sceneCopy.copyColorFrom(main);

        GpuBuffer ubo = ensureUbo();

        // M102：本帧若开启热成像采集，先把热源几何画进离屏 target，再当第二 sampler 采样。
        boolean thermalReady = false;
        GpuTextureView thermalView = null;
        if (thermalActive()) {
            thermalReady = ThermalRenderer.render(ThermalCapture.heatStorage());
            if (thermalReady) {
                thermalView = ThermalRenderer.view();
                thermalReady = thermalView != null;
            }
            if (Boolean.getBoolean("tacz.dev.thermalScope") && !thermalRenderLogged) {
                thermalRenderLogged = true;
                GunMod.LOGGER.info("[M102] thermal target rendered: ready={}", thermalReady);
            }
        }
        // M158：目镜剪影（由 ScopeLensRenderer 在本通道之前画好）。就绪时镜框形状改由它决定，
        // 解析环退化成「只负责盖住枪体挖孔的一圈」，不再主导观感。
        writeUbo(ubo, width, height, config, thermalReady, progress, fade);

        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        try (RenderPass pass = RenderSystem.getDevice()
                .createCommandEncoder()
                .createRenderPass(() -> "tacz:scope_lens",
                        main.getColorTextureView(), Optional.empty(),
                        main.getDepthTextureView(), OptionalDouble.empty())) {
            pass.setUniform("InSampler", sceneCopy.getColorTextureView(), sampler);
            // M102：第二 sampler 必须始终绑定（即便未就绪，绑一张占位纹理避免 Missing uniform）。
            // 未就绪时 Time.y=0，shader 不会采样它。
            pass.setUniform("ThermalSampler",
                    thermalReady ? thermalView : sceneCopy.getColorTextureView(), ThermalRenderer.sampler());
            pass.setUniform("ScopeLens", ubo);
            pass.setPipeline(RenderSystem.getCompiledPipeline(LENS_PIPELINE));
            pass.draw(3, 1, 0, 0);
        }
    }

    /**
     * M102：本帧是否需要热成像采集。判定与 writeUbo 的 VisionMode 同源（dev 覆盖优先），
     * 供帧首钩子开启几何截留。要求已登记镜片配置。
     */
    public static boolean thermalActive() {
        if (active == null || Boolean.getBoolean("tacz.dev.noLens")) {
            return false;
        }
        int forcedMode = Integer.getInteger("tacz.dev.forceVisionMode", -1);
        ScopeVisionMode mode = forcedMode >= 0 && forcedMode <= 5
                ? ScopeVisionMode.values()[forcedMode] : active.getVisionMode();
        return mode.isThermal();
    }

    private static GpuBuffer ensureUbo() {
        if (lensUbo == null) {
            lensUbo = RenderSystem.getDevice().createBuffer(() -> "TaCZ Scope Lens UBO", UBO_USAGE, UBO_SIZE);
        }
        return lensUbo;
    }

    private static void writeUbo(GpuBuffer ubo, int width, int height, ScopeLensConfig config,
                                 boolean thermalReady, float progress, float fade) {
        // 屏幕空间的解析椭圆：纵向半径取 0.21，横向按宽高比换算，保证屏幕上是个正圆。
        //
        // 0.48（M136 首选）的圆直径占屏幕高度 96%，几乎吃掉整屏 —— 枪体、镜筒全都落在
        // 圆内，逐像素剔除后画面里什么也不剩；0.30 仍把镜身剔光。收到 0.21 后，
        // 镜孔约占 42% 屏高，与 1.20.1 官方开镜截图的镜孔占比一致，枪体留在圆外。
        // 改这里必须同步 ScopeClipRenderTypes#HOLE_RADIUS_NDC（= radiusY * 2）。
        //
        // M157：半径再乘开镜进度 —— 1.20.1 是 `rad *= getClientAimingProgress`，
        // 收瞄时镜孔同步收缩（虹膜收拢），镜片/筒壁一起收回。写死在 0.21 就变成
        // 「枪已经收走、圆形镜框还钉在屏幕中心」，用户报的就是这个。
        // 枪体挖孔的半径（0.42 NDC）保持不变，筒壁环由 shader 按同一进度补宽盖住。
        float radiusY = 0.21f * Math.max(progress, MIN_PROGRESS);
        float radiusX = radiusY * (float) height / (float) width;
        int tint = config.getTint();
        float r = ((tint >> 16) & 0xFF) / 255.0f;
        float g = ((tint >> 8) & 0xFF) / 255.0f;
        float b = (tint & 0xFF) / 255.0f;
        float sensorTime = System.nanoTime() / 1_000_000_000.0f;
        // M100 dev-only: 覆盖 VisionMode 以便同一把枪依次验证 3/4/5 三种热成像
        // 视觉；未设置时完全沿用枪包配置的模式，产品默认行为不变。
        int forcedMode = Integer.getInteger("tacz.dev.forceVisionMode", -1);
        int visionMode = forcedMode >= 0 ? forcedMode : config.getVisionMode().ordinal();

        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer data = Std140Builder.onStack(stack, UBO_SIZE)
                    .putVec4(width, height, 1.0f / width, 1.0f / height)
                    .putVec4(0.5f, 0.5f, radiusX, radiusY)
                    .putVec4(r, g, b, config.getTintStrength())
                    .putVec4(config.getDistortion(), config.getAberration(),
                            config.getEdgeWidth(), config.getVignetteStrength())
                    .putVec4(config.getVignetteWidth(), visionMode,
                            config.getVisionGain(), config.getVisionNoise())
                    // M157：Time.z = 开镜进度（shader 用它把筒壁环外径补到镜孔边缘），
                    // Time.w = 镜内画面可见度（换弹/退场淡出）。
                    .putVec4(sensorTime, thermalReady ? 1.0f : 0.0f, progress, fade)
                    // M137：目镜筒边环（宽度按半径比例，rgb 为环底色）。
                    .putVec4(RIM_WIDTH_RATIO, RIM_R, RIM_G, RIM_B)
                    // M158：镜框形状 —— x=超椭圆指数（2 圆 / 6 方），y=宽高比，
                    // z=外径（以镜孔半径为单位），w=dev 调试染色开关。
                    .putVec4(activeShape.exponent(), activeShape.aspect(), RIM_OUTER_SCALE,
                            Boolean.getBoolean("tacz.dev.maskDebug") ? 1.0f : 0.0f)
                    .get();
            RenderSystem.getDevice().createCommandEncoder().writeToBuffer(ubo.slice(), data);
        }
    }

    /** 客户端关闭 / 换资源时释放 GPU 资源（{@code ClientGunTimeResetEvent} 调用）。 */
    public static void close() {
        if (sceneCopy != null) {
            sceneCopy.destroyBuffers();
            sceneCopy = null;
        }
        if (lensUbo != null) {
            lensUbo.close();
            lensUbo = null;
        }
        active = null;
        // M114：独立 stencil 附件随客户端重置/换资源一起释放，避免跨会话持有旧尺寸 GPU 纹理。
        ScopeStencilTarget.close();
        ThermalRenderer.close();
    }
}
