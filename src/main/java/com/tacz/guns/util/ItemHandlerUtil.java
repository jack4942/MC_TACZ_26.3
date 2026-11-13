package com.tacz.guns.util;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * M54 / D2-C：替代 NeoForge 26.3 已删除的 {@code ItemHandlerHelper}。
 * 只保留 TaCZ 实际用到的两个语义。
 */
public final class ItemHandlerUtil {
    private ItemHandlerUtil() {
    }

    /** 等价于旧 {@code ItemHandlerHelper.giveItemToPlayer}：先塞背包，塞不下就丢在地上。 */
    public static void giveItemToPlayer(Player player, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false, net.minecraft.util.Prediction.PREDICTED);
        }
    }

    /**
     * 等价于旧 {@code ItemHandlerHelper.insertItemStacked(handler, stack, false)}：
     * 逐格尝试合并/放入，返回塞不下的剩余。
     */
    public static ItemStack insertItemStacked(TaczItemHandler handler, ItemStack stack) {
        if (handler == null || stack.isEmpty()) {
            return stack;
        }
        ItemStack remaining = stack;
        for (int slot = 0; slot < handler.getSlots() && !remaining.isEmpty(); slot++) {
            remaining = handler.insertItem(slot, remaining, false);
        }
        return remaining;
    }
}
