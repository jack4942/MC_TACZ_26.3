package com.tacz.guns.client.renderer.scope;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 瞄准镜片协调器。
 *
 * <p>26.3 之前，这里是一整条「FBO + 即时 GL + ShaderInstance」的后处理链：把主目标颜色与
 * 模板缓冲拷进自己的 {@code TextureTarget}，再用实验性镜片着色器做圆孔/畸变/边缘特效，
 * 最后把 reticle 用 {@code BufferUploader} 直接画回去。这些原语在 26.3 全部消失，
 * 因此镜片按 {@code out/scope-renderpearl-design.md} 的方案 A 重建：
 *
 * <ul>
 *   <li><b>已就位</b>：有序的模板段（{@link ScopePass} + {@link ScopeRenderTypes}）。
 *       组合镜的「写模板值 → 镜身 → 遮罩 → 划分」现在是记录/回放的多 pass 序列。</li>
 *   <li><b>待重建（A2/A4）</b>：镜片着色器改为 {@code RenderPipeline}（采样场景色 +
 *       解析遮罩），热成像与轮廓见 {@link ScopeThermalRenderer} / {@link ScopeLensContour}。</li>
 * </ul>
 *
 * <p>镜片着色器重建完成前，实验性镜片整体停用，等同于旧代码里
 * 「镜片着色器不可用时退回普通镜筒观感」的既定退化路径，因此不会出现半截渲染。
 */
@OnlyIn(Dist.CLIENT)
public final class ScopeLensRenderer {

    private ScopeLensRenderer() {
    }

    /** 帧开始：丢弃上一帧没来得及回放的段。 */
    public static void beginFrame() {
        ScopePass.discardQueue();
    }

    /** 绘制期：按记录顺序回放模板段（一段一个 pass，顺序即模板语义）。 */
    public static void render() {
        ScopePass.replay();
    }

    public static void close() {
        ScopePass.discardQueue();
        ScopePass.close();
    }
}
