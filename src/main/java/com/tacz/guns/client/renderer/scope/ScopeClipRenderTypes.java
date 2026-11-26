package com.tacz.guns.client.renderer.scope;

import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.tacz.guns.GunMod;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * M136：开镜时的「镜孔挖空」渲染类型。
 *
 * <p><b>为什么需要它。</b>1.20.1 的开镜观感由模板序列构成：
 * {@code renderOcularAndDivision} 先用一个半径随开镜进度增长的圆形三角扇把模板值取反，
 * 然后把目镜板画在「圆外」、把分划画在「圆内」。于是玩家看到的是
 * <b>一圈厚实的黑色镜筒边环 + 环内干净的远景</b> —— 这就是「确实在透过瞄具看」的来源。
 *
 * <p>26.3 的模板序列自 M121 起默认关闭（开启会出现白色残影），本移植改用<b>几何剔除</b>
 * 做等价：开镜时把落在镜孔圆内的枪体 / 镜身几何整块 {@code discard} 掉，
 * 剩下的目镜板自然成为那圈黑边环，圆内则由镜片合成通道
 * （{@link ScopeLensComposite}）填上畸变后的远景。
 *
 * <p><b>圆的口径只认一处。</b>{@code scope_lens_26.fsh} 里 {@code Lens.zw} 的 uv 半径是
 * 0.48，换算到 NDC 就是 0.96；{@code gun_clip.fsh} 用同一个 0.96 判定。
 * 改镜孔大小必须两处同步，见本类常量 {@link #HOLE_RADIUS_NDC}。
 *
 * <p><b>为什么不用模板。</b>模板要「写一段 → 读一段」，在 26.3 里只能靠
 * {@link ScopePass} 一段一个 pass 地重放，代价是整条枪体渲染都要改成分段提交；
 * 而且 M121 的白色残影问题仍挂在 {@link ScopeStencilTarget} 上。逐像素圆剔除
 * 是单条管线的事，失败面小得多。
 */
public final class ScopeClipRenderTypes {

    /**
     * 镜孔半径（NDC 单位）。与 {@code ScopeLensComposite#writeUbo} 里
     * {@code radiusY = 0.21f} 对应：uv 半径 0.21 → NDC 半径 0.42。
     */
    public static final float HOLE_RADIUS_NDC = 0.42F;

    /** 着色器路径：{@code assets/tacz/shaders/core/gun_clip.{vsh,fsh}}。 */
    private static final Identifier SHADER =
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "core/gun_clip");

    /**
     * 与 {@code RenderPipelines.ENTITY_CUTOUT} 同构，只把顶点 / 片元着色器换成带圆剔除的版本。
     * 顶点格式、光照 UBO、overlay / lightmap 绑定全部沿用实体管线，保证枪体外观不受影响。
     */
    public static final RenderPipeline CLIP_PIPELINE = RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
            .withLocation("pipeline/tacz_gun_clip")
            .withVertexShader(SHADER)
            .withFragmentShader(SHADER)
            .withShaderDefine("ALPHA_CUTOUT", 0.1F)
            .withShaderDefine("PER_FACE_LIGHTING")
            .withBindGroupLayout(BindGroupLayouts.SAMPLER1)
            .withCull(false)
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();

    private static final Map<Identifier, RenderType> CLIPPED = new HashMap<>();
    /** clipped → 未剔除的同纹理类型，供镜内分划使用（分划本来就该画在圆内）。 */
    private static final Map<RenderType, RenderType> PLAIN_OF_CLIPPED = new HashMap<>();

    private ScopeClipRenderTypes() {
    }

    /** 拿（或建）该纹理的「挖孔」渲染类型。 */
    public static RenderType clipped(Identifier texture) {
        RenderType cached = CLIPPED.get(texture);
        if (cached != null) {
            return cached;
        }
        RenderSetup setup = RenderSetup.builder(CLIP_PIPELINE)
                .withTexture("Sampler0", texture)
                .useLightmap()
                .useOverlay()
                .affectsCrumbling()
                .setOutline(RenderSetup.OutlineProperty.NONE)
                .createRenderSetup();
        RenderType built = RenderType.create("tacz:gun_clip/" + texture, setup);
        CLIPPED.put(texture, built);
        PLAIN_OF_CLIPPED.put(built, RenderTypes.entityCutout(texture));
        return built;
    }

    /**
     * 把「挖孔」类型换回同纹理的普通实体类型。
     *
     * <p>镜内分划（{@code division_illuminated} 等）必须走这一条：它在圆内，
     * 若跟着枪体一起被剔除就完全看不见了 —— M133/M134 补回来的瞄点会整块消失。
     */
    public static RenderType unclipped(RenderType type) {
        return PLAIN_OF_CLIPPED.getOrDefault(type, type);
    }

    /** 是否为挖孔类型（供诊断）。 */
    public static boolean isClipped(RenderType type) {
        return PLAIN_OF_CLIPPED.containsKey(type);
    }
}
