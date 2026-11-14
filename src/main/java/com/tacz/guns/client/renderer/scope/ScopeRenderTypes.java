package com.tacz.guns.client.renderer.scope;

import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import net.neoforged.neoforge.client.stencil.StencilOperation;
import net.neoforged.neoforge.client.stencil.StencilPerFaceTest;
import net.neoforged.neoforge.client.stencil.StencilTest;

import java.util.ArrayList;
import java.util.List;

/**
 * 组合镜（多目镜分层）用的模板管线族。
 *
 * <p>旧实现是「画一段 → 改 {@code stencilFunc}/{@code stencilOp} → 再画一段」的即时状态交错；
 * 26.3 把这些状态全部搬进 {@code RenderPipeline}。因为「一段状态 = 一个 pass」，
 * 每层目镜需要自己的一个渲染类型：
 *
 * <table>
 *   <tr><th>用途</th><th>比较</th><th>参考值</th><th>通过时写</th><th>颜色</th><th>深度</th></tr>
 *   <tr><td>{@code write(i)}：写模板值</td><td>&gt; i</td><td>i+1</td><td>REPLACE</td><td>不写</td><td>不写</td></tr>
 *   <tr><td>{@code body}：镜身（模板值 0 的区域）</td><td>= 0</td><td>0</td><td>KEEP</td><td>写</td><td>写</td></tr>
 *   <tr><td>{@code mask(i)}：目镜遮罩</td><td>= i+1</td><td>i+1</td><td>KEEP</td><td>写</td><td>不测不写</td></tr>
 *   <tr><td>{@code division(i)}：划分线</td><td>= ~(i+1)</td><td>~(i+1)</td><td>KEEP</td><td>写</td><td>不测不写</td></tr>
 * </table>
 *
 * 管线基线统一取原版实体管线（顶点格式 {@code DefaultVertexFormat.ENTITY}，与 SBM 的
 * {@code POSITION_COLOR_TEX_LIGHTMAP}+normal 一致），只替换深度/模板状态。
 */
@OnlyIn(Dist.CLIENT)
public final class ScopeRenderTypes {
    /** 旧代码用 1 字节模板值分层，实际同时开镜的目镜层数远小于此值。 */
    public static final int MAX_LAYERS = 8;

    /**
     * M64：这些 pipeline 基于 {@code ENTITY_CUTOUT}，shader 声明了 Sampler0/1/2
     * （主纹理 / overlay / lightmap）。{@code RenderSetup} 必须三样都给：
     * <ul>
     *   <li>Sampler0 → 一张 1x1 白纹理（模板写段不写颜色，遮罩段靠顶点色）；</li>
     *   <li>Sampler1 → {@code useOverlay()}；</li>
     *   <li>Sampler2 → {@code useLightmap()}。</li>
     * </ul>
     * 缺任何一项，{@code FrontendRenderPass.validateDraw} 会直接抛
     * {@code Missing uniform SamplerN}，并让整个渲染帧崩溃。
     */
    private static final Identifier SCOPE_WHITE =
            Identifier.fromNamespaceAndPath(com.tacz.guns.GunMod.MOD_ID, "textures/scope/white.png");

    private static final List<RenderPipeline> PIPELINES = new ArrayList<>();
    private static final RenderType[] WRITE = new RenderType[MAX_LAYERS];
    private static final RenderType[] MASK = new RenderType[MAX_LAYERS];
    private static final RenderType[] DIVISION = new RenderType[MAX_LAYERS];
    private static RenderType body;

    private ScopeRenderTypes() {
    }

    /** 由 {@code RegisterPipelinesEvent} 调用；每次注册后清掉已缓存的 RenderType。 */
    public static void registerPipelines(java.util.function.Consumer<RenderPipeline> registrar) {
        PIPELINES.clear();
        clearCache();

        for (int i = 0; i < MAX_LAYERS; i++) {
            int reference = i + 1;
            // 写模板值：GREATER + REPLACE，颜色/深度都不写
            add(registrar, stencilPipeline("pipeline/tacz_scope_write_" + i,
                    CompareOp.GREATER_THAN, reference, StencilOperation.REPLACE,
                    ColorTargetState.WRITE_NONE, false, false));
            // 目镜遮罩：只有该层通过，深度不测不写
            add(registrar, stencilPipeline("pipeline/tacz_scope_mask_" + i,
                    CompareOp.EQUAL, reference, StencilOperation.KEEP,
                    ColorTargetState.WRITE_ALL, true, false));
            // 划分线：取反后的层号（INVERT 写进去的 ~(i+1)）
            add(registrar, stencilPipeline("pipeline/tacz_scope_division_" + i,
                    CompareOp.EQUAL, (~reference) & 0xFF, StencilOperation.KEEP,
                    ColorTargetState.WRITE_ALL, true, false));
        }
        add(registrar, stencilPipeline("pipeline/tacz_scope_body",
                CompareOp.EQUAL, 0, StencilOperation.KEEP,
                ColorTargetState.WRITE_ALL, false, true));
    }

    private static void add(java.util.function.Consumer<RenderPipeline> registrar, RenderPipeline pipeline) {
        registrar.accept(pipeline);
        PIPELINES.add(pipeline);
    }

    private static RenderPipeline stencilPipeline(String location, CompareOp compare, int reference,
                                                  StencilOperation pass, int colorWriteMask,
                                                  boolean depthTestOff, boolean writeDepth) {
        // 前后两面同参数：旧代码的 stencilFunc/stencilOp 是「双面统一」语义
        StencilPerFaceTest perFace = new StencilPerFaceTest(StencilOperation.KEEP, StencilOperation.KEEP, pass, compare);
        StencilTest test = new StencilTest(perFace, 0xFF, 0xFF, reference);
        CompareOp depthCompare = depthTestOff ? CompareOp.ALWAYS_PASS : CompareOp.GREATER_THAN_OR_EQUAL;

        return RenderPipelines.ENTITY_CUTOUT.toBuilder()
                .withLocation(location)
                .withColorTargetState(new ColorTargetState(java.util.Optional.empty(),
                        com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM, colorWriteMask))
                .withDepthStencilState(new DepthStencilState(depthCompare, writeDepth, 0.0F, 0.0F, test))
                .build();
    }

    private static void clearCache() {
        body = null;
        java.util.Arrays.fill(WRITE, null);
        java.util.Arrays.fill(MASK, null);
        java.util.Arrays.fill(DIVISION, null);
    }

    /** 写模板值（该层区域内模板值 = i+1）。 */
    public static RenderType write(int layer) {
        RenderType cached = WRITE[layer];
        if (cached == null) {
            cached = RenderType.create("tacz:scope_write_" + layer,
                    RenderSetup.builder(PIPELINES.get(layer * 3))
                            .withTexture("Sampler0", SCOPE_WHITE)
                            .useOverlay()
                            .useLightmap()
                            .setOutline(RenderSetup.OutlineProperty.NONE)
                            .createRenderSetup());
            WRITE[layer] = cached;
        }
        return cached;
    }

    /** 目镜遮罩（只在该层区域内可见）。 */
    public static RenderType mask(int layer) {
        RenderType cached = MASK[layer];
        if (cached == null) {
            cached = RenderType.create("tacz:scope_mask_" + layer,
                    RenderSetup.builder(PIPELINES.get(layer * 3 + 1))
                            .withTexture("Sampler0", SCOPE_WHITE)
                            .useOverlay()
                            .useLightmap()
                            .setOutline(RenderSetup.OutlineProperty.NONE)
                            .createRenderSetup());
            MASK[layer] = cached;
        }
        return cached;
    }

    /** 划分线（在该层区域内、但模板值被 INVERT 过的区域）。 */
    public static RenderType division(int layer) {
        RenderType cached = DIVISION[layer];
        if (cached == null) {
            cached = RenderType.create("tacz:scope_division_" + layer,
                    RenderSetup.builder(PIPELINES.get(layer * 3 + 2))
                            .withTexture("Sampler0", SCOPE_WHITE)
                            .useOverlay()
                            .useLightmap()
                            .setOutline(RenderSetup.OutlineProperty.NONE)
                            .createRenderSetup());
            DIVISION[layer] = cached;
        }
        return cached;
    }

    /** 镜身（模板值仍为 0 的区域）。 */
    public static RenderType body() {
        if (body == null) {
            body = RenderType.create("tacz:scope_body",
                    RenderSetup.builder(PIPELINES.get(PIPELINES.size() - 1))
                            .withTexture("Sampler0", SCOPE_WHITE)
                            .useOverlay()
                            .useLightmap()
                            .setOutline(RenderSetup.OutlineProperty.NONE)
                            .createRenderSetup());
        }
        return body;
    }

}
