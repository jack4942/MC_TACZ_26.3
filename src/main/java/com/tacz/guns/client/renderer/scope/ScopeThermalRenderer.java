package com.tacz.guns.client.renderer.scope;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 热成像目镜（{@code ScopeVisionMode.THERMAL}）。
 *
 * <p><b>26.3 下暂时停用，属未完成特性，不是已交付功能。</b>
 *
 * <p>旧实现依赖 26.3 已整体移除的两样东西：
 * <ol>
 *   <li>{@code MultiBufferSource} 包装——在实体渲染时把顶点截留下来（原
 *       {@code EntityRenderDispatcherMixin} 的 {@code WrapOperation}，其目标方法签名
 *       在 26.3 已不存在，已随本批删除）；</li>
 *   <li>即时 GL 的 FBO 通道（{@code TextureTarget.bindWrite} / {@code glFramebufferTexture2D}
 *       / {@code glDrawBuffers} / {@code ShaderInstance} 直接绑定）。</li>
 * </ol>
 *
 * <p>重建路径（{@code out/scope-renderpearl-design.md} 的 A4）：用 {@code RenderPass} 把实体
 * 按热成像管线重画进一张 {@code RenderTarget}，再作为纹理喂给镜片合成。在镜片合成（A2）
 * 完成前没有承载它的通道，因此这里保持关闭并保留类型，避免上层调用点散落。
 */
@OnlyIn(Dist.CLIENT)
public final class ScopeThermalRenderer {

    private ScopeThermalRenderer() {
    }

    /** 热成像是否可用。A4 之前恒为 {@code false}。 */
    public static boolean enabled() {
        return false;
    }

    /** 帧开始。关闭状态下无事可做。 */
    public static void beginFrame() {
    }

    /** 供上层查询热成像纹理是否就绪。 */
    public static boolean isReady(int width, int height) {
        return false;
    }

    /**
     * 取热成像纹理，未就绪时返回后备纹理。
     *
     * @param fallback 调用方自己的场景纹理 id（旧实现在没有热成像时绑它，用 shader 开关屏蔽采样）
     */
    public static int textureOr(int fallback, int width, int height) {
        return fallback;
    }

    public static void close() {
    }
}
