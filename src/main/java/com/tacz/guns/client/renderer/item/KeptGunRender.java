package com.tacz.guns.client.renderer.item;

import com.tacz.guns.api.client.other.KeepingItemRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

/**
 * D1-3：收枪动画的「保持渲染」窗口。
 *
 * <p>1.21.1 的 {@code KeepingItemRenderer#keep} 依赖 {@code ItemInHandRenderer} 延迟销毁渲染状态；
 * 26.3 没有这个宿主，{@code AnimateGeoItemRenderer#tryExit} 里的 {@code exit()} 又是即时且不可逆的，
 * 于是切枪时状态机在触发 {@code INPUT_PUT_AWAY} 的同一帧被销毁，收枪动画永远看不到
 * （M86 的证伪记录）。
 *
 * <p>本类把窗口拆成两半：
 * <ul>
 *   <li>{@code tryExit} 只触发切出信号并登记「到点再 exit」的截止时间（单调时钟，
 *       不能用 {@code GunTime}，它会被 {@code resetEpoch()} 重置 —— M86 §6）；</li>
 *   <li>{@code FirstPersonRenderEvent} 在主手已经不是枪时，继续用登记的渲染器/物品栈
 *       调 {@code renderFirstPerson}，由它每帧 {@code stateMachine.update()} 把动画推完，
 *       截止后调用 {@code finishDeferredExit()} 真正退出。</li>
 * </ul>
 *
 * <p>默认行为不变：{@code putAwayTime <= 0} 的枪仍然立即退出，不登记窗口。
 */
public final class KeptGunRender implements KeepingItemRenderer {
    public static final KeptGunRender INSTANCE = new KeptGunRender();

    private AnimateGeoItemRenderer<?, ?> renderer;
    private ItemStack stack = ItemStack.EMPTY;
    private long deadlineNanos;

    private KeptGunRender() {
    }

    /** 渲染器侧登记：{@code timeMs} 是剩余保持时长（已含余量）。 */
    public static void keep(AnimateGeoItemRenderer<?, ?> renderer, ItemStack stack, long timeMs) {
        INSTANCE.renderer = renderer;
        INSTANCE.stack = stack.copy();
        INSTANCE.deadlineNanos = System.nanoTime() + Math.max(0L, timeMs) * 1_000_000L;
    }

    /**
     * 接口方法保留给外部调用，但没有渲染器就无法驱动动画；实际登记走
     * {@link #keep(AnimateGeoItemRenderer, ItemStack, long)}。
     */
    @Override
    public void keep(ItemStack itemStack, long timeMs) {
    }

    @Override
    public ItemStack getCurrentItem() {
        if (isActive()) {
            return stack;
        }
        Minecraft minecraft = Minecraft.getInstance();
        return minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
    }

    public static boolean isActive() {
        return INSTANCE.renderer != null && System.nanoTime() < INSTANCE.deadlineNanos;
    }

    public static AnimateGeoItemRenderer<?, ?> renderer() {
        return INSTANCE.renderer;
    }

    public static ItemStack stack() {
        return INSTANCE.stack;
    }

    /**
     * 每帧驱动一次。
     *
     * @return {@code true} 表示窗口仍有效，本帧应继续渲染旧枪；{@code false} 表示已结束或未登记
     */
    public static boolean tick() {
        if (INSTANCE.renderer == null) {
            return false;
        }
        if (System.nanoTime() < INSTANCE.deadlineNanos) {
            return true;
        }
        finish();
        return false;
    }

    /** 立即结束窗口并真正退出状态机（幂等）。 */
    public static void finish() {
        AnimateGeoItemRenderer<?, ?> current = INSTANCE.renderer;
        INSTANCE.renderer = null;
        INSTANCE.stack = ItemStack.EMPTY;
        INSTANCE.deadlineNanos = 0L;
        if (current != null) {
            current.finishDeferredExit();
        }
    }

    /** 指定渲染器接管时调用：不退出它的状态机，只丢弃窗口（由调用方决定是否 exit）。 */
    public static void clearIf(AnimateGeoItemRenderer<?, ?> renderer) {
        if (INSTANCE.renderer == renderer) {
            INSTANCE.renderer = null;
            INSTANCE.stack = ItemStack.EMPTY;
            INSTANCE.deadlineNanos = 0L;
        }
    }
}
