package com.tacz.guns.crafting;

import com.mojang.serialization.MapCodec;
import com.tacz.guns.crafting.result.GunSmithTableResult;
import com.tacz.guns.init.ModRecipe;
import com.tacz.guns.resource.pojo.data.recipe.TableRecipe;
import net.minecraft.core.HolderLookup;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.PlacementInfo;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeBookCategories;
import net.minecraft.world.item.crafting.RecipeBookCategory;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.level.Level;

import java.util.List;

public class GunSmithTableRecipe implements Recipe<SmithingRecipeInput> {
    public static final MapCodec<GunSmithTableRecipe> CODEC = TableRecipe.CODEC.xmap(
        GunSmithTableRecipe::new,
        recipe -> new TableRecipe(recipe.inputs, recipe.result)
    );
    public static final StreamCodec<RegistryFriendlyByteBuf, GunSmithTableRecipe> STREAM_CODEC = TableRecipe.STREAM_CODEC.map(
        GunSmithTableRecipe::new,
        recipe -> new TableRecipe(recipe.inputs, recipe.result)
    );

    private final GunSmithTableResult result;
    private final List<GunSmithTableIngredient> inputs;

    public GunSmithTableRecipe(GunSmithTableResult result, List<GunSmithTableIngredient> inputs) {
        this.result = result;
        this.inputs = inputs;
    }

    public GunSmithTableRecipe(TableRecipe tableRecipe) {
        this(tableRecipe.getResult(), tableRecipe.getMaterials());
    }

    @Override
    @Deprecated
    public boolean matches(SmithingRecipeInput smithingRecipeInput, Level level) {
        return false;
    }

    @Override
    @Deprecated
    public ItemStack assemble(SmithingRecipeInput smithingRecipeInput) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean showNotification() {
        return true;
    }

    @Override
    public String group() {
        return "";
    }

    @Override
    public boolean isSpecial() {
        // M60: 26.3 RecipeManager.finalizeRecipeLoading 会对
        // !isSpecial() && placementInfo().isImpossibleToPlace() 的配方打
        // "can't be placed due to empty ingredients and will be ignored" 告警。
        // 枪械工作台配方本就不走原版合成格（matches 恒 false / assemble 恒 EMPTY），
        // 返回 NOT_PLACEABLE 是语义正确的，缺的只是把它标成 special。
        // JEI 侧走自定义 RecipeType + GunSmithTableRecipeIndex 注册，不读 isSpecial()。
        return true;
    }

    @Override
    public PlacementInfo placementInfo() {
        // M49: 26.3 用 PlacementInfo 表达配方布局；工作台配方不在原版合成格中摆放。
        return PlacementInfo.NOT_PLACEABLE;
    }

    @Override
    public RecipeBookCategory recipeBookCategory() {
        return RecipeBookCategories.SMITHING;
    }

    /**
     * 26.3 已把 getResultItem 移出 Recipe 接口，此处仅保留给 GunSmithTableMenu / JEI 使用。
     */
    public ItemStack getResultItem(HolderLookup.Provider provider) {
        return this.result.getResult().copy();
    }

    @Override
    public RecipeSerializer<? extends Recipe<SmithingRecipeInput>> getSerializer() {
        return ModRecipe.GUN_SMITH_TABLE_RECIPE_SERIALIZER.get();
    }

    @Override
    public RecipeType<? extends Recipe<SmithingRecipeInput>> getType() {
        return ModRecipe.GUN_SMITH_TABLE_CRAFTING.get();
    }

    public ItemStack getOutput() {
        return result.getResult();
    }

    public List<GunSmithTableIngredient> getInputs() {
        return inputs;
    }

    public GunSmithTableResult getResult() {
        return result;
    }

    public void init(HolderLookup.Provider provider) {
        result.init(provider);
    }

    public Identifier getTab() {
        return result.getGroup();
    }
}
