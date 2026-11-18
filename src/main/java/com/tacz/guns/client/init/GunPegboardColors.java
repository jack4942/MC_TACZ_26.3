package com.tacz.guns.client.init;

import com.tacz.guns.GunMod;
import com.tacz.guns.block.entity.GunPegboardBlockEntity;
import com.tacz.guns.init.ModBlocks;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.bus.api.SubscribeEvent;

@net.neoforged.fml.common.EventBusSubscriber(modid = GunMod.MOD_ID, value = Dist.CLIENT)
public final class GunPegboardColors {

    /**
     * 26.3 的方块染色改为 {@link BlockTintSource}：旧签名
     * {@code (state, level, pos, tintIndex)} 被拆成 {@code color(state)} 与
     * {@code colorInWorld(state, level, pos)}，返回 {@code -1} 表示不染色，
     * 与旧 lambda 的「无 BE 或无颜色就不染色」逐位等价。
     */
    private static final BlockTintSource PEGBOARD_TINT = new BlockTintSource() {
        @Override
        public int color(BlockState state) {
            return -1;
        }

        @Override
        public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
            if (level.getBlockEntity(pos) instanceof GunPegboardBlockEntity pegboard && pegboard.getColor() >= 0) {
                return net.minecraft.util.ARGB.opaque(pegboard.getColor());
            }
            return -1;
        }
    };

    @SubscribeEvent
    public static void blockColors(RegisterColorHandlersEvent.BlockTintSources event) {
        event.register(java.util.List.of(PEGBOARD_TINT), ModBlocks.GUN_PEGBOARD.get(), ModBlocks.GLOW_GUN_PEGBOARD.get());
    }

    /**
     * M82：物品侧染色注册。26.3 的写法是「注册 tint type + 在 items JSON 里引用」，
     * 旧的 {@code ItemColors} / {@code ItemProperties} 整类删除。
     * tint source 本体见 {@link PegboardItemTint}，颜色直接读 DYED_COLOR 组件。
     */
    @SubscribeEvent
    public static void itemColors(RegisterColorHandlersEvent.ItemTintSources event) {
        event.register(net.minecraft.resources.Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "pegboard_color"),
                PegboardItemTint.CODEC);
    }
}
