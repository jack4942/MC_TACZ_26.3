package com.tacz.guns.api.client.other;

import net.minecraft.client.Minecraft;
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
     * {@code EntityRenderDispatcher#getItemInHandRenderer()}，该接口失去宿主（原实现是
     * 对 {@code ItemInHandRenderer} 的 Mixin）。这里返回一个只读主手的兜底实现：
     * 「收枪后保持渲染」在 26.3 两阶段渲染下没有对应钩子，{@link #keep} 退化为 no-op。
     */
    KeepingItemRenderer FALLBACK = new KeepingItemRenderer() {
        @Override
        public void keep(ItemStack itemStack, long timeMs) {
        }

        @Override
        public ItemStack getCurrentItem() {
            Minecraft minecraft = Minecraft.getInstance();
            return minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
        }
    };

    static KeepingItemRenderer getRenderer() {
        return FALLBACK;
    }
}
