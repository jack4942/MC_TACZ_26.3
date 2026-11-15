package com.tacz.guns.client.event;

import com.github.mcmodderanchor.simplebedrockmodel.v1.client.animation.PausedClientAnimationClock;
import com.tacz.guns.GunMod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

/**
 * M67：驱动 SBM 的 {@link PausedClientAnimationClock}，恢复 {@code GunTime} 的时间推进。
 *
 * <p><b>为什么会冻结</b>：{@code PausedClientAnimationClock#nowNanos()} 返回的是
 * {@code logicalNanos}，只有外部周期性调用 {@code update()} 才会累加
 * {@code System.nanoTime()} 的差值（暂停时跳过）。SBM 1.21.1 版由自己的客户端 tick
 * 钩子驱动，但内联进本项目时那个钩子没有一起迁移；全仓只有 {@code GunTime} 引用
 * {@code AnimationClocks.client()}，没有任何 {@code update()} 调用点。
 *
 * <p><b>后果（M67 实机取证）</b>：时钟恒为 0 → {@code GunTime.nowMillis()} 恒等于
 * EPOCH_OFFSET 的 100000；{@code LocalPlayerDraw#getDrawTime} 把
 * {@code clientDrawTimestamp} 设成「现在 + 切枪时长」这个未来值，于是
 * {@code LocalPlayerAim#tickAimingProgress} 每 tick 都判定「正在收枪」并强制
 * {@code clientIsAiming=false}、{@code aimingProgress=0} —— 表现为
 * {@code aim(true)} 立刻成功、3 秒后状态被清空，ADS / FOV / 镜片 / 待机动画全部不生效。
 * M66 遗留的「第一人称手臂停在默认竖直姿态」也是同一个时钟不推进的结果。
 *
 * <p>挂在 {@code RenderFrameEvent.Pre} 而不是 {@code ClientTickEvent}：动画按渲染帧
 * 推进才平滑；{@code update()} 内部自带暂停判定，单人暂停语义保持不变。
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public final class ClientAnimationClockTicker {

    private ClientAnimationClockTicker() {
    }

    @SubscribeEvent
    public static void onFramePre(RenderFrameEvent.Pre event) {
        PausedClientAnimationClock.getInstance().update();
    }
}
