package com.tacz.guns.item;
import com.tacz.guns.api.util.NbtCompat;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.TooltipDisplay;

public enum GunTooltipPart {
    DESCRIPTION,
    AMMO_INFO,
    BASE_INFO,
    EXTRA_DAMAGE_INFO,
    UPGRADES_TIP,
    PACK_INFO;

    private final int mask = 1 << this.ordinal();

    public int getMask() {
        return this.mask;
    }

    @SuppressWarnings("deprecation")
    public static int getHideFlags(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (NbtCompat.containsNumeric(tag, "HideFlags")) {
            return tag.getIntOr("HideFlags", 0);
        }
        return 0;
    }

    public static void setHideFlags(ItemStack stack, int mask) {
        // M51 / D6-2：26.3 删除了 HIDE_TOOLTIP / HIDE_ADDITIONAL_TOOLTIP 两个组件。
        // 「整体隐藏」由 TooltipDisplay.hideTooltip 表达（等价于旧 mask & 1）；
        // 「隐藏附加信息」是 TaCZ 自定义语义，写回 CUSTOM_DATA 的 HideFlags，由 ClientGunTooltip 读取。
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt("HideFlags", mask));
        stack.set(DataComponents.TOOLTIP_DISPLAY,
                new TooltipDisplay((mask & 1) == 1, TooltipDisplay.DEFAULT.hiddenComponents()));
    }
}
