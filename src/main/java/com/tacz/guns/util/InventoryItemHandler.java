package com.tacz.guns.util;

import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/**
 * M54 / D2-C：把 {@code Inventory}/{@code Container} 包成 {@link TaczItemHandler}，
 * 复刻旧 {@code IItemHandler} 的 slot 语义（getSlots / getStackInSlot / insertItem / extractItem），
 * 供 TaCZ 内部「背包寻弹」使用。
 *
 * <p>不对外暴露 capability：26.3 的物品栏能力已换成 {@code ResourceHandler<ItemResource>}
 * 的事务模型，语义与旧的 {@code IItemHandler} 不同，强行适配会引入「部分成功不回滚」。</p>
 */
public final class InventoryItemHandler implements TaczItemHandler {
    private final Container container;

    private InventoryItemHandler(Container container) {
        this.container = container;
    }

    public static @Nullable TaczItemHandler of(@Nullable Entity entity) {
        if (entity instanceof Player player) {
            return new InventoryItemHandler(player.getInventory());
        }
        if (entity instanceof Container container) {
            return new InventoryItemHandler(container);
        }
        return null;
    }

    @Override
    public int getSlots() {
        return this.container.getContainerSize();
    }

    @Override
    public ItemStack getStackInSlot(int slot) {
        return this.container.getItem(slot);
    }

    @Override
    public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack current = this.container.getItem(slot);
        int limit = stack.getMaxStackSize();
        if (!current.isEmpty()) {
            if (!ItemStack.isSameItemSameComponents(current, stack)) {
                return stack;
            }
            limit -= current.getCount();
        }
        if (limit <= 0) {
            return stack;
        }
        int moved = Math.min(limit, stack.getCount());
        if (!simulate) {
            if (current.isEmpty()) {
                this.container.setItem(slot, stack.copyWithCount(moved));
            } else {
                current.grow(moved);
                this.container.setItem(slot, current);
            }
            this.container.setChanged();
        }
        return stack.copyWithCount(stack.getCount() - moved);
    }

    @Override
    public ItemStack extractItem(int slot, int amount, boolean simulate) {
        ItemStack current = this.container.getItem(slot);
        if (current.isEmpty() || amount <= 0) {
            return ItemStack.EMPTY;
        }
        int taken = Math.min(amount, current.getCount());
        ItemStack extracted = current.copyWithCount(taken);
        if (!simulate) {
            ItemStack remaining = current.copyWithCount(current.getCount() - taken);
            this.container.setItem(slot, remaining.isEmpty() ? ItemStack.EMPTY : remaining);
            this.container.setChanged();
        }
        return extracted;
    }
}
