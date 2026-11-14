package com.tacz.guns.client.event;

/**
 * M61：区分 26.3 里 {@code bobHurt/bobView} 的两次调用属于哪一条 pass。
 *
 * <p>1.21.1 用 {@code getFov(Camera,float,boolean)} 的 {@code pUseFovSetting} 做这个
 * 判断（旧 {@code GameRendererMixin#switchRenderType}）；26.3 删除了 {@code getFov}，
 * 而 {@link FovPassState} 标记的是 {@code Camera#calculateHudFov} 的 extract 阶段，
 * 与 {@code render} 阶段的 bob 调用并不同步，不能拿来代替。
 *
 * <p>新链路：{@code GameRendererMixin} 在 {@code renderItemInHand} 的 HEAD 置位、
 * 每个 RETURN 前复位；{@code ScopeFrameEvent} 在 {@code RenderFrameEvent.Pre/Post}
 * 再做一次帧级兜底复位，避免提前 return 或异常路径把标志带进下一帧。
 * 只有手部 pass 会发 {@code RenderItemInHandBobEvent}，世界 pass 发
 * {@code RenderLevelBobEvent}，与 1.21.1 语义一致。
 */
public final class HandPassState {

    private static boolean inHandPass;

    private HandPassState() {
    }

    public static void setInHandPass(boolean value) {
        inHandPass = value;
    }

    public static boolean isInHandPass() {
        return inHandPass;
    }
}
