package com.tacz.guns.client.init;

import com.mojang.serialization.MapCodec;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.component.DataComponents;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

/**
 * M82：挂板物品图标染色（D1-5）。
 *
 * <p>26.3 删掉了 {@code ItemColors} / {@code ItemProperties}，图标染色改为
 * 「注册一个 {@link ItemTintSource} codec + 在 {@code assets/<ns>/items/<item>.json}
 * 的 {@code tints} 字段里引用」。方块侧的 {@link GunPegboardColors} 已经用
 * {@code BlockTintSource} 恢复，这里补上物品侧。
 *
 * <p>颜色取自 {@link DataComponents#DYED_COLOR}（与 {@code GunPegboardItem#setColor}
 * 写入的组件一致），未染色时返回白色。
 */
@OnlyIn(Dist.CLIENT)
public enum PegboardItemTint implements ItemTintSource {
    INSTANCE;

    public static final MapCodec<PegboardItemTint> CODEC = MapCodec.unit(INSTANCE);

    @Override
    public int calculate(ItemStack stack, @Nullable ClientLevel level, @Nullable LivingEntity owner) {
        // items JSON 直接引用带 tintindex 的灰度模型（旧 override 谓词 tacz:dyed
        // 在 26.3 已删除），所以未染色时必须返回白色，而不是 -1。
        if (stack.has(DataComponents.DYED_COLOR)) {
            return ARGB.opaque(stack.get(DataComponents.DYED_COLOR).rgb());
        }
        return 0xFFFFFFFF;
    }

    @Override
    public MapCodec<? extends ItemTintSource> type() {
        return CODEC;
    }
}
