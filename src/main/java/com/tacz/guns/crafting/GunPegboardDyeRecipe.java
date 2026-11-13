package com.tacz.guns.crafting;

import com.tacz.guns.item.GunPegboardItem;
import com.tacz.guns.init.ModRecipe;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.DyeItem;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

public class GunPegboardDyeRecipe extends CustomRecipe {
    public static final com.mojang.serialization.MapCodec<GunPegboardDyeRecipe> CODEC =
            com.mojang.serialization.codecs.RecordCodecBuilder.mapCodec(instance -> instance.group(
                    CraftingBookCategory.CODEC.optionalFieldOf("category", CraftingBookCategory.MISC)
                            .forGetter(GunPegboardDyeRecipe::category)
            ).apply(instance, GunPegboardDyeRecipe::new));
    public static final net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, GunPegboardDyeRecipe> STREAM_CODEC =
            net.minecraft.network.codec.StreamCodec.composite(
                    CraftingBookCategory.STREAM_CODEC, GunPegboardDyeRecipe::category, GunPegboardDyeRecipe::new);

    private final CraftingBookCategory category;

    public GunPegboardDyeRecipe(CraftingBookCategory category) {
        this.category = category;
    }

    @Override
    public CraftingBookCategory category() {
        return this.category;
    }

    @Override
    public boolean matches(CraftingInput container, Level level) {
        boolean pegboard = false;
        boolean dye = false;
        for (int slot = 0; slot < container.size(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            if (stack.getItem() instanceof GunPegboardItem) {
                if (pegboard) return false;
                pegboard = true;
            } else if (stack.getItem() instanceof DyeItem) {
                dye = true;
            } else {
                return false;
            }
        }
        return pegboard && dye;
    }

    @Override
    public ItemStack assemble(CraftingInput container) {
        ItemStack pegboard = ItemStack.EMPTY;
        List<DyeColor> dyes = new ArrayList<>();
        for (int slot = 0; slot < container.size(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty()) continue;
            if (stack.getItem() instanceof GunPegboardItem && pegboard.isEmpty()) {
                pegboard = stack;
            } else if (stack.getItem() instanceof DyeItem) {
                dyes.add(stack.getOrDefault(net.minecraft.core.component.DataComponents.DYE, DyeColor.WHITE));
            } else {
                return ItemStack.EMPTY;
            }
        }
        return pegboard.isEmpty() || dyes.isEmpty() ? ItemStack.EMPTY : DyedItemColor.applyDyes(pegboard, dyes);
    }

    @Override
    public RecipeSerializer<? extends CustomRecipe> getSerializer() {
        return ModRecipe.GUN_PEGBOARD_DYE_RECIPE_SERIALIZER.get();
    }
}
