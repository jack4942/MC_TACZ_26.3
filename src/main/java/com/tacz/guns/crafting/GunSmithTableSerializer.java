package com.tacz.guns.crafting;

import net.minecraft.world.item.crafting.RecipeSerializer;

/**
 * 工作台配方序列化器。
 *
 * <p>26.3 把 {@code RecipeSerializer} 从 interface 改成 {@code record(MapCodec, StreamCodec)}，
 * 无法再 implements，因此改为静态工厂，由 {@code ModRecipe} 注册时构造 record 实例。</p>
 */
public final class GunSmithTableSerializer {
    private GunSmithTableSerializer() {
    }

    public static RecipeSerializer<GunSmithTableRecipe> create() {
        return new RecipeSerializer<>(GunSmithTableRecipe.CODEC, GunSmithTableRecipe.STREAM_CODEC);
    }
}
