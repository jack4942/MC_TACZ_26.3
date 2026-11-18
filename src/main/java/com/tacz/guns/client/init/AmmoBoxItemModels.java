package com.tacz.guns.client.init;

import com.mojang.serialization.MapCodec;
import com.tacz.guns.GunMod;
import com.tacz.guns.item.AmmoBoxItem;
import net.minecraft.client.color.item.ItemTintSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.item.properties.numeric.RangeSelectItemModelProperty;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterRangeSelectItemModelPropertyEvent;
import org.jetbrains.annotations.Nullable;

/**
 * M83：弹药箱图标的 26.3 数据驱动接线。
 *
 * <p>1.x 用 {@code ItemProperties#register("tacz:ammo_statue", ...)} 在 9 个模型间切换，
 * 并用 {@code ItemColors} 给 tintindex 0 染色。两者在 26.3 都删除了：
 * 前者改成 {@code minecraft:range_select} + 自定义 {@link RangeSelectItemModelProperty}，
 * 后者改成 {@link ItemTintSource} + items JSON 的 {@code tints}（M82 已建立该范式）。
 */
@EventBusSubscriber(modid = GunMod.MOD_ID, value = Dist.CLIENT)
public final class AmmoBoxItemModels {

    public static final Identifier STATUE_ID =
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "ammo_statue");
    public static final Identifier TINT_ID =
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "ammo_box_color");

    private AmmoBoxItemModels() {
    }

    /** 数值属性：直接复用产品代码里的 {@code getStatue}，避免两套状态判定漂移。 */
    public enum Statue implements RangeSelectItemModelProperty {
        INSTANCE;

        public static final MapCodec<Statue> CODEC = MapCodec.unit(INSTANCE);

        @Override
        public float get(ItemStack stack, @Nullable ClientLevel level,
                         @Nullable ItemOwner owner, int seed) {
            return AmmoBoxItem.getStatue(stack, level,
                    owner instanceof LivingEntity living ? living : null, seed);
        }

        @Override
        public MapCodec<? extends RangeSelectItemModelProperty> type() {
            return CODEC;
        }
    }

    /** 染色：与 {@code AmmoBoxItem#getColor(stack, 0)} 的默认色保持一致。 */
    public enum Tint implements ItemTintSource {
        INSTANCE;

        public static final MapCodec<Tint> CODEC = MapCodec.unit(INSTANCE);
        private static final int DEFAULT_COLOR = 0xff727d6b;

        @Override
        public int calculate(ItemStack stack, @Nullable ClientLevel level,
                             @Nullable LivingEntity owner) {
            return DyedItemColor.getOrDefault(stack, DEFAULT_COLOR);
        }

        @Override
        public MapCodec<? extends ItemTintSource> type() {
            return CODEC;
        }
    }

    @SubscribeEvent
    public static void registerStatue(RegisterRangeSelectItemModelPropertyEvent event) {
        event.register(STATUE_ID, Statue.CODEC);
    }

    @SubscribeEvent
    public static void registerTint(RegisterColorHandlersEvent.ItemTintSources event) {
        event.register(TINT_ID, Tint.CODEC);
    }
}
