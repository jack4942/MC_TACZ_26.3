package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.renderer.scope.ScopeLensComposite;
import com.tacz.guns.client.renderer.scope.ScopeLensRenderer;
import com.tacz.guns.client.renderer.scope.ScopePass;
import com.tacz.guns.client.renderer.scope.ThermalCapture;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * M61：26.3 渲染状态对象化之后，恢复瞄准镜片队列的帧级生命周期管理。
 *
 * <p>1.21.1 的 {@code GameRendererMixin} 把钩子挂在 {@code renderLevel(DeltaTracker)}
 * 的 HEAD 与第 2 个 {@code ProfilerFiller.popPush}，以及 {@code renderItemInHand} 里
 * {@code ScreenEffectRenderer.renderScreenEffect} 的调用点。26.3 里这三个位置全部消失：
 * {@code renderLevel()} 变成无参、手部渲染搬进 {@code render3dHud}、
 * {@code ScreenEffectRenderer} 改成提交流水线里的 {@code submit(...)}。
 *
 * <p><b>关键时序（M61 侦察结论，别把回放挂在 AfterLevel 上）</b>：26.3 的
 * {@code GameRenderer#renderLevel} 依次是
 * {@code LevelRenderer.render → RenderLevelStageEvent.AfterLevel → render3dHud →
 * renderItemInHand}。而 {@code BedrockGunModel} / {@code BedrockAttachmentModel}
 * 只在 {@code ItemDisplayContext#firstPerson()} 时调用 {@link ScopePass#record}，
 * 也就是<b>手部渲染阶段</b>。因此 {@code AfterLevel} 触发时队列必然是空的，
 * 真正的回放点必须在 {@code renderItemInHand} 之后 —— 由
 * {@code GameRendererMixin#tacz$endHandPass} 承担，本类只负责帧边界。
 *
 * <p>曾评估 {@code RenderLevelStageEvent.AfterLevel}：它的
 * {@code getRenderPass()} 返回 {@code null}，技术上确实允许自建 pass，但阶段太早，
 * 故不采用；保留此结论供后续若出现「世界内瞄准镜几何」时参考。
 *
 * <p>本类三个职责：
 * <ul>
 *   <li>{@link RenderFrameEvent.Pre}：帧开始，清空上一帧残留段并复位
 *       {@link HandPassState}。旧版这一步在 {@code renderLevel} HEAD。</li>
 *   <li>{@link RenderFrameEvent.Post}：帧结束，若因第三人称 / 无玩家 / 提前返回
 *       导致段未被回放，直接丢弃，避免跨帧堆积或画到 GUI 之上。</li>
 *   <li>帧级兜底复位 {@code HandPassState}，防止 mixin 的提前 return / 异常路径
 *       把「手部 pass」标志带进下一帧的 {@code bobHurt/bobView}。</li>
 * </ul>
 *
 * <p>镜片着色器（方案 A 的 A2/A4）尚未重建，当前恢复的是<b>调度链路</b>，
 * 视觉验收仍按 {@code out/d1-item-render-map-26.3.md} §6。
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public final class ScopeFrameEvent {

    /** M61 迁移期可观测性：事件没被订阅是静默失败，各打一条一次性 INFO 作为实机证据。 */
    private static boolean preLogged;
    private static boolean postLogged;

    private ScopeFrameEvent() {
    }

    @SubscribeEvent
    public static void onFramePre(RenderFrameEvent.Pre event) {
        HandPassState.setInHandPass(false);
        // M102：在 beginFrame 清空 active 之前，用上一帧登记的镜片配置决定本帧是否
        // 开启热源几何截留（实体渲染发生在 Pre 之后、手部镜片登记之前）。
        boolean captureThermal = ScopeLensComposite.thermalActive();
        ThermalCapture.beginFrame(captureThermal);
        ScopeLensRenderer.beginFrame();
        if (!preLogged) {
            preLogged = true;
            GunMod.LOGGER.info("[M61] scope frame hook active: RenderFrameEvent.Pre");
        }
    }

    @SubscribeEvent
    public static void onFramePost(RenderFrameEvent.Post event) {
        HandPassState.setInHandPass(false);
        // 没有手部渲染的帧不该把镜片几何留到下一帧，更不该画在 GUI 上面。
        if (ScopePass.hasQueuedSegments()) {
            ScopePass.discardQueue();
        }
        if (!postLogged) {
            postLogged = true;
            GunMod.LOGGER.info("[M61] scope frame hook active: RenderFrameEvent.Post");
        }
    }
}
