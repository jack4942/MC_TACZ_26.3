package com.tacz.guns.crafting;

import com.tacz.guns.init.ModItems;
import com.tacz.guns.init.ModRecipe;
import net.minecraft.core.NonNullList;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.CustomRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.level.Level;

public class AmmoStorageUpgradeRecipe extends CustomRecipe {
    private final CraftingBookCategory category;
    private final boolean diamond;
    private final Item from;
    private final Item material;
    private final Item to;

    public AmmoStorageUpgradeRecipe(CraftingBookCategory category, boolean diamond) {
        this.category = category;
        this.diamond = diamond;
        if (diamond) {
            from = ModItems.AMMO_STORAGE_GOLD.get();
            material = Items.DIAMOND;
            to = ModItems.AMMO_STORAGE_DIAMOND.get();
        } else {
            from = ModItems.AMMO_STORAGE.get();
            material = Items.GOLD_INGOT;
            to = ModItems.AMMO_STORAGE_GOLD.get();
        }
    }

    @Override
    public CraftingBookCategory category() {
        return this.category;
    }

    @Override
    public boolean matches(CraftingInput container, Level level) {
        if (container.width() != 3 || container.height() != 3) {
            return false;
        }
        for (int slot = 0; slot < container.size(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (slot == 4) {
                if (!stack.is(from)) {
                    return false;
                }
            } else if (!stack.is(material)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack assemble(CraftingInput container) {
        ItemStack result = new ItemStack(to);
        var blockEntityData = container.getItem(4).get(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA);
        if (blockEntityData != null) result.set(net.minecraft.core.component.DataComponents.BLOCK_ENTITY_DATA, blockEntityData);
        return result;
    }

    /**
     * 26.3 已把 getIngredients 移出 Recipe 接口，此处仅保留给 JEI 展开 ShapedRecipe 使用。
     */
    public NonNullList<Ingredient> getIngredients() {
        Ingredient materialIngredient = Ingredient.of(material);
        NonNullList<Ingredient> ingredients = NonNullList.withSize(9, materialIngredient);
        for (int slot = 0; slot < ingredients.size(); slot++) {
            ingredients.set(slot, slot == 4 ? Ingredient.of(from) : materialIngredient);
        }
        return ingredients;
    }

    /**
     * 26.3 已把 getResultItem 移出 Recipe 接口，此处仅保留给 JEI 展开 ShapedRecipe 使用。
     */
    public ItemStack getResultItem(net.minecraft.core.HolderLookup.Provider registryAccess) {
        return new ItemStack(to);
    }

    public int getRecipeWidth() {
        return 3;
    }

    public int getRecipeHeight() {
        return 3;
    }

    @Override
    public RecipeSerializer<? extends CustomRecipe> getSerializer() {
        return ModRecipe.AMMO_STORAGE_UPGRADE_RECIPE_SERIALIZER.get();
    }

    public static final com.mojang.serialization.MapCodec<AmmoStorageUpgradeRecipe> CODEC = com.mojang.serialization.codecs.RecordCodecBuilder.mapCodec(instance -> instance.group(
            CraftingBookCategory.CODEC.optionalFieldOf("category", CraftingBookCategory.MISC).forGetter(AmmoStorageUpgradeRecipe::category),
            com.mojang.serialization.Codec.BOOL.optionalFieldOf("diamond", false).forGetter(recipe -> recipe.diamond)
    ).apply(instance, AmmoStorageUpgradeRecipe::new));
    public static final net.minecraft.network.codec.StreamCodec<net.minecraft.network.RegistryFriendlyByteBuf, AmmoStorageUpgradeRecipe> STREAM_CODEC = net.minecraft.network.codec.StreamCodec.of(
            (buffer, recipe) -> { buffer.writeEnum(recipe.category()); buffer.writeBoolean(recipe.diamond); },
            buffer -> new AmmoStorageUpgradeRecipe(buffer.readEnum(CraftingBookCategory.class), buffer.readBoolean()));
}
