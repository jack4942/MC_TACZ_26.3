package com.tacz.guns.util;

import net.minecraft.world.item.ItemStack;

/**
 * M54 / D2-C：26.3 的 Transfer Rework 把 {@code net.neoforged.neoforge.items} 整包删掉了
 * （{@code IItemHandler} / {@code ItemHandlerHelper} 全 jar 0 文件），能力接口改成
 * {@code ResourceHandler<ItemResource>}（长整型数量 + 事务式插入抽取）。
 *
 * <p>但 TaCZ 的 {@code IItemHandler} 用法几乎都是「在自己的背包里找同类弹药 / 回填弹药盒」，
 * 本来就不需要通用 handler 抽象与 capability 语义。因此这里保留一个**纯内部**的最小接口，
 * 由 {@link InventoryItemHandler} 包一层 {@code Inventory}；不再对外注册任何物品栏 capability。</p>
 */
public interface TaczItemHandler {
    int getSlots();

    ItemStack getStackInSlot(int slot);

    ItemStack insertItem(int slot, ItemStack stack, boolean simulate);

    ItemStack extractItem(int slot, int amount, boolean simulate);
}
