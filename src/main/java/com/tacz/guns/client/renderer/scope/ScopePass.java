package com.tacz.guns.client.renderer.scope;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.tacz.guns.GunMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderType;

import com.tacz.guns.client.model.bedrock.BedrockRenderContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Consumer;

/**
 * 在 26.3 的两阶段渲染下「自己控制绘制顺序」的最小通道。
 *
 * <p>为什么需要它：内置提交通道会把同一个阶段里的几何按 {@code RenderType} 装进
 * {@code HashMap} 再下发（见 {@code SimpleFeatureRenderPhase#sortFeatureInto}），
 * 因此「先写模板值，再读模板值」这种跨渲染类型的顺序**无法用一次提交表达**。
 * 但原版自己是「一个 {@code SubmitNodeStorage} → 一个 {@code PreparedFrame} →
 * 一个 {@code RenderPass}」直连的（{@code GameRenderer} 的 "Item in hand" pass），
 * 于是我们可以反过来用：**一段几何 = 一个 storage = 一个 frame = 一个 pass**，
 * 段序由调用方代码决定，状态由该段 {@code RenderType} 的 pipeline 声明。
 *
 * <p>附件用 {@code Optional.empty()}（load 而非 clear），所以多个 pass 可以依次
 * 叠加在同一个主目标上，这正是旧代码 {@code stencilFunc/stencilOp} 交错的等价物。
 */
public final class ScopePass {
    private static FeatureRenderDispatcher dispatcher;

    /**
     * 采集期记录、绘制期回放的段队列。
     *
     * <p>模型渲染发生在「收集阶段」（此时还没有真正的 pass 可写），而段的顺序必须等
     * 收集结束、主目标可写时才生效，所以这里只记录「矩阵快照 + 渲染类型 + 几何回调」，
     * 由外层钩子在手部渲染结束后按记录顺序 {@link #replay()}。
     */
    private record Segment(String label, Consumer<SubmitNodeCollector> submitter) {
    }

    private static final List<Segment> QUEUE = new ArrayList<>();

    /**
     * M63 dev：最近一次 {@link #replay()} 实际执行的段数。
     * 自检只能证明「空几何也能跑通 pass」，这个计数才能证明**真实镜片段**被执行过。
     */
    private static int lastExecutedSegments;

    public static int lastExecutedSegments() {
        return lastExecutedSegments;
    }

    /** M64：段失败只完整报一次，避免每帧刷屏。 */
    private static boolean degradeReported;

    private ScopePass() {
    }

    /**
     * 记录一段提交（不立即绘制）。段内可以有任意多条 {@code submitCustomGeometry}，
     * 只要它们同属一个模板状态（即同一个 RenderType 的 pipeline）。
     */
    public static void record(String label, Consumer<SubmitNodeCollector> submitter) {
        QUEUE.add(new Segment(label, submitter));
    }

    /** 记录一条自定义几何。 */
    public static void recordGeometry(String label, PoseStack poseStack, RenderType renderType,
                                      SubmitNodeCollector.CustomGeometryRenderer geometry) {
        record(label, collector -> collector.submitCustomGeometry(poseStack, renderType, geometry));
    }

    public static boolean hasQueuedSegments() {
        return !QUEUE.isEmpty();
    }

    /**
     * 按记录顺序，一段一个 pass 地绘制。可安全在记录为空时调用。
     *
     * @return 真正执行了 {@code createRenderPass} 的段数；主目标不可用的段会被跳过。
     *         M62：返回值供 dev-only 自检把「队列为空 no-op」与「真的画了」区分开。
     */
    public static int replay() {
        int executed = 0;
        try {
            for (Segment segment : QUEUE) {
                try {
                    if (renderSegment(segment.label, segment.submitter)) {
                        executed++;
                    }
                } catch (Throwable t) {
                    // M64: 单个段失败（典型是 `Missing uniform Sampler1`）不应该让整个
                    // 渲染帧崩掉、进而杀掉客户端。跳过该段，调用方已经画过普通枪体，
                    // 视觉上退化为「没有镜片分层」，但游戏可继续。
                    degrade(segment.label, t);
                }
            }
        } finally {
            // M62: renderSegment 抛异常时也必须清空，否则残留段会跨帧堆积，
            // 并在下一帧帧首被 beginFrame 丢掉（静默失效）。
            QUEUE.clear();
            lastExecutedSegments = executed;
        }
        return executed;
    }

    /** 首次失败打完整栈，后续只打 debug，避免每帧刷屏。 */
    private static void degrade(String label, Throwable failure) {
        if (!degradeReported) {
            degradeReported = true;
            Minecraft minecraft = Minecraft.getInstance();
            Object overlayView = minecraft.gameRenderer == null ? "no-game-renderer"
                    : minecraft.gameRenderer.overlayTexture().getTextureView();
            Object lightmapView = minecraft.gameRenderer == null ? "no-game-renderer"
                    : minecraft.gameRenderer.lightmap();
            // M64 诊断：RenderType.prepare() 就是拿这两个 view 去 prepareTextures 的，
            // 任一为 null 都会让对应的 sampler 没绑定（Sampler1=overlay，Sampler2=lightmap）。
            GunMod.LOGGER.error("[M64] scope pass segment '{}' failed; degrading to plain gun rendering "
                            + "for the rest of the session (overlayView={}, lightmapView={})",
                    label, overlayView, lightmapView, failure);
        } else {
            GunMod.LOGGER.debug("[M64] scope pass segment '{}' failed again: {}", label, failure.toString());
        }
    }

    /** 丢弃未回放的记录（换世界 / 开镜中断时调用）。 */
    public static void discardQueue() {
        QUEUE.clear();
    }

    /**
     * M102：把任意 {@link SubmitNodeStorage} 备成可绘制的 frame（供热成像离屏 pass 复用同一 dispatcher）。
     * 调用方负责 try-with-resources 关闭返回的 PreparedFrame。
     */
    public static FeatureRenderDispatcher.PreparedFrame prepare(SubmitNodeStorage storage) {
        return dispatcher().prepareFrame(storage);
    }

    private static FeatureRenderDispatcher dispatcher() {
        if (dispatcher == null) {
            Minecraft minecraft = Minecraft.getInstance();
            dispatcher = new FeatureRenderDispatcher(
                    minecraft.gameRenderer.renderBuffers(),
                    minecraft.getModelManager(),
                    minecraft.getAtlasManager(),
                    minecraft.font,
                    minecraft.gameRenderer.gameRenderState());
        }
        return dispatcher;
    }

    public static void close() {
        if (dispatcher != null) {
            dispatcher.close();
            dispatcher = null;
        }
    }

    /**
     * 把一段几何提交成独立的一帧独立的一个 pass，绘制到主渲染目标（颜色/深度均保留）。
     *
     * @param submitter 往给定 collector 里提交几何；渲染类型决定这一段的混合/深度/模板状态
     * @return 是否真的执行了（主目标不可用或深度附件缺失时返回 false，调用方应退化处理）
     */
    public static boolean renderSegment(String label, Consumer<SubmitNodeCollector> submitter) {
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.gameRenderer.mainRenderTarget();
        if (main.getColorTextureView() == null) {
            return false;
        }

        SubmitNodeStorage storage = new SubmitNodeStorage();
        submitter.accept(storage);

        // M114：模板段的 depth/stencil 附件改用独立 target，主目标保持纯深度 D32_FLOAT，
        // 避免 Vulkan + OIT 下带 stencil 的主深度破坏云深度边界。颜色仍写主目标保持可见。
        RenderTarget stencilTarget = ScopeStencilTarget.ensureForMain();
        if (stencilTarget.getDepthTextureView() == null) {
            return false;
        }

        try (FeatureRenderDispatcher.PreparedFrame frame = dispatcher().prepareFrame(storage);
             RenderPass pass = RenderSystem.getDevice()
                     .createCommandEncoder()
                     .createRenderPass(() -> "tacz:scope/" + label,
                             main.getColorTextureView(), Optional.empty(),
                             stencilTarget.getDepthTextureView(), OptionalDouble.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            FeatureRenderDispatcher.renderAllFeatures(pass, frame);
        }
        return true;
    }

    /**
     * 便利重载：单条 {@code submitCustomGeometry} 的段落。
     */
    public static boolean renderGeometry(String label, PoseStack poseStack, RenderType renderType,
                                         SubmitNodeCollector.CustomGeometryRenderer geometry) {
        return renderSegment(label, collector -> collector.submitCustomGeometry(poseStack, renderType, geometry));
    }
}
