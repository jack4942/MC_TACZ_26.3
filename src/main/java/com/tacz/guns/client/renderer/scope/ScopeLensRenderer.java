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
 *   <li><b>M33/M64 已就位</b>：有序的模板段（{@link ScopePass} + {@link ScopeRenderTypes}）。
 *       组合镜的「写模板值 → 镜身 → 遮罩 → 划分」是记录/回放的多 pass 序列，
 *       实机已验证单帧执行 7 段。</li>
 *   <li><b>M67 已就位</b>：{@link ScopeLensComposite} 的全屏合成通道 —— 自建
 *       {@code TextureTarget} 中转主目标颜色，{@code RenderPipeline} + 自定义 GLSL 330
 *       片元着色器 + std140 UBO，实现解析椭圆镜孔 / 畸变 / 色差 / 暗角 / 染色 / 夜视。</li>
 *   <li><b>仍是 A4</b>：模板轮廓解析（真镜孔形状）、热成像目镜（需第二个 sampler 与实体重绘
 *       target）、多目镜分层合成。见 {@code out/scope-lens-composite-M67.md}。</li>
 * </ul>
 *
 * <p>调用顺序很关键：先 {@link ScopePass#replay()} 把镜筒/遮罩几何画进主目标，
 * 再 {@link ScopeLensComposite#render()} 采样整帧颜色做合成 —— 两者都在
 * {@code renderItemInHand} 的 RETURN 之后、2D HUD 之前。
 */
@OnlyIn(Dist.CLIENT)
public final class ScopeLensRenderer {

    private ScopeLensRenderer() {
    }

    /** 帧开始：丢弃上一帧没来得及回放的段，并清掉上一帧登记的镜片配置。 */
    public static void beginFrame() {
        ScopePass.discardQueue();
        ScopeLensComposite.beginFrame();
    }

    /** 绘制期：按记录顺序回放模板段（一段一个 pass），再做全屏镜片合成。 */
    public static void render() {
        ScopePass.replay();
        ScopeLensComposite.render();
    }

    public static void close() {
        ScopePass.discardQueue();
        ScopePass.close();
        ScopeLensComposite.close();
    }
}
