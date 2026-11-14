package com.tacz.guns.client.event;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.GunMod;
import com.tacz.guns.client.renderer.scope.ScopePass;
import com.tacz.guns.client.renderer.scope.ScopeRenderTypes;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * M62 dev-only 自检：让 {@link ScopePass#renderSegment} 的自建 {@code RenderPass}
 * 链路在<b>真实 GPU 帧上下文</b>里至少执行一次。
 *
 * <p>M61 的诚实边界是：启动冒烟时玩家没进世界、没手持装镜枪，
 * {@code ScopePass.record} 从不触发，{@code replay()} 全程空队列 no-op；
 * 「编译通过」只证明 API 签名对，不证明
 * {@code FeatureRenderDispatcher.prepareFrame → createRenderPass →
 * bindDefaultUniforms → renderAllFeatures} 这一串能跑。本类把这个空白补成
 * 可复现的实机证据，而不必依赖人工开镜。
 *
 * <p><b>默认完全关闭</b>：只有 JVM 参数 {@code -Dtacz.dev.scopeSelfTest=true}
 * 时才生效（由 {@code runClient -PtaczQuickPlayWorld=<id>} 注入）。生产环境、
 * 以及不带该参数的常规 {@code runClient} 冒烟，行为与 M60/M61 基线逐字节一致。
 *
 * <p>挂在 {@link RenderFrameEvent.Post}：ClientHooks 在
 * {@code GameRenderer.render(DeltaTracker,boolean)} 返回后立即投送，此时主渲染目标
 * 仍有效且没有其它活跃的 RenderPass，正好适合自建一个 load-only pass。
 * 注意这只是<b>API 链验证</b>，不是视觉验收 —— 真实生产回放点在
 * {@code GameRendererMixin#tacz$endHandPass}（{@code renderItemInHand} RETURN）。
 *
 * <p>自检只跑一次、异常用 {@code Throwable} 捕获并记日志：即使 API 链有问题也
 * 不会让客户端崩溃，反而能把栈原样留在日志里供诊断。
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public final class ScopeSelfTest {

    private static final String PROPERTY = "tacz.dev.scopeSelfTest";
    private static final boolean ENABLED = Boolean.getBoolean(PROPERTY);
    private static final int MAX_ATTEMPTS = 3;
    private static boolean done;
    private static int attempts;

    private ScopeSelfTest() {
    }

    @SubscribeEvent
    public static void onFramePost(RenderFrameEvent.Post event) {
        if (!ENABLED || done) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameRenderer == null) {
            return;
        }
        RenderTarget main = minecraft.gameRenderer.mainRenderTarget();
        if (main == null || main.getColorTextureView() == null) {
            return;
        }
        // M62a 实机教训：Minecraft.<init> 的第一帧就会投送 Post，此时
        // ModelManager.getBlockStateModelSet() 还是 null，FeatureRenderDispatcher
        // .prepareFrame 直接 NPE("Block models not yet initialized")。这不是 API
        // 用错，而是时机太早 —— 所以只在资源就绪后尝试，且失败不永久放弃。
        try {
            if (minecraft.getModelManager().getBlockStateModelSet() == null) {
                return;
            }
        } catch (Throwable ignored) {
            return;
        }

        attempts++;
        long start = System.nanoTime();
        try {
            String depthFormat = main.getDepthTexture() == null
                    ? "<none>" : String.valueOf(main.getDepthTexture().getFormat());
            // 走与真实镜片段完全相同的 record → replay 路径；几何回调留空，
            // 目的是验证 pass 创建 / 管线绑定 / uniform 绑定，而不是画东西。
            PoseStack poseStack = new PoseStack();
            ScopePass.recordGeometry("m62_self_test", poseStack, ScopeRenderTypes.body(),
                    (pose, builder) -> { });
            int executed = ScopePass.replay();
            long micros = (System.nanoTime() - start) / 1000L;
            done = true;
            GunMod.LOGGER.info("[M62] ScopePass self-test OK on attempt {}: executed={} segment(s), depthFormat={}, {} us",
                    attempts, executed, depthFormat, micros);
        } catch (Throwable t) {
            ScopePass.discardQueue();
            if (attempts >= MAX_ATTEMPTS) {
                done = true;
                GunMod.LOGGER.error("[M62] ScopePass self-test FAILED after {} attempts; giving up", attempts, t);
            } else {
                GunMod.LOGGER.warn("[M62] ScopePass self-test attempt {} failed, will retry next frame: {}",
                        attempts, t.toString());
            }
        }
    }
}
