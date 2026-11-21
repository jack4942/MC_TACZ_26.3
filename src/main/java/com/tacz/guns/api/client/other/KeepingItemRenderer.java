package com.tacz.guns.api.client.other;

import com.tacz.guns.client.renderer.item.KeptGunRender;
import net.minecraft.world.item.ItemStack;

/**
 * 用来在收物品时，让其保持一段时间渲染的接口
 */
public interface KeepingItemRenderer {
    /**
     * 物品保持渲染的时间
     *
     * @param itemStack 保持的物品
     * @param timeMs    时间，单位毫秒
     */
    void keep(ItemStack itemStack, long timeMs);

    /**
     * 获取当前主手正在渲染的物品
     */
    ItemStack getCurrentItem();

    /**
     * 26.3 删除了 {@code ItemInHandRenderer} 与
     * {@code EntityRenderDispatcher#getItemInHandRenderer()}，原先挂在其上的 Mixin 实现不再存在。
     * D1-3 改为由 TaCZ 自己的第一人称渲染链承担：{@link KeptGunRender} 登记「旧枪 + 渲染器 +
     * 截止时间」，切枪后由 {@code FirstPersonRenderEvent} 继续渲染并推进动画，到点再真正
     * {@code exit()} 状态机。因此这里返回真实实现，而不再是 no-op 兜底。
     */
    static KeepingItemRenderer getRenderer() {
        return KeptGunRender.INSTANCE;
    }
}
