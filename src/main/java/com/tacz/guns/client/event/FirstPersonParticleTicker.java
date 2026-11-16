package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.particle.MuzzleParticleManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * M76：驱动第一人称粒子系统的物理 tick。
 *
 * <p>SBM 1.21.1 由自己的 {@code FirstPersonRenderHandler#onClientTick} 驱动；
 * 那个 handler 连同动画/切手状态机在 M56 一起被摘掉，本项目已用
 * {@code GunItemRendererWrapper} 接回枪械渲染，但粒子 tick 一直没有挂回。
 * 挂在 {@code RenderFrameEvent.Pre} 与 {@link ClientAnimationClockTicker} 同范式：
 * 粒子按渲染帧推进，暂停时由调用方的时间戳差值自然停住。
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public final class FirstPersonParticleTicker {

    private static long lastFrameNanos = 0L;
    /** M76 dev：累计 tick 次数，用来区分「没挂上 tick」与「没创建发射器」。 */
    public static int devTicks;

    private FirstPersonParticleTicker() {
    }

    @SubscribeEvent
    public static void onFramePre(RenderFrameEvent.Pre event) {
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 0.0F : (now - lastFrameNanos) / 1_000_000_000.0F;
        lastFrameNanos = now;
        // 卡顿 / 后台切回时不要把粒子一次性推完整个生命周期。
        if (dt > 0.1F) {
            dt = 0.1F;
        }
        if (dt > 0.0F) {
            devTicks++;
        }
        MuzzleParticleManager.tickParticles(dt);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        lastFrameNanos = 0L;
        devTicks = 0;
        MuzzleParticleManager.resetParticles();
    }
}
