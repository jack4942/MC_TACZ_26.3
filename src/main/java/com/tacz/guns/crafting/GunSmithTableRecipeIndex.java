package com.tacz.guns.crafting;

import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.network.CommonNetworkCache;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * M53 / D4：26.3 把客户端的配方枚举能力整体删掉了 —— {@code Level.getRecipeManager()} 与
 * {@code RecipeManager.getAllRecipesFor} 全 jar 0 命中，{@code Level.recipeAccess()} 返回的
 * {@link net.minecraft.world.item.crafting.RecipeAccess} 只有 {@code propertySet()} 与
 * {@code stonecutterRecipes()} 两个方法，客户端实现 {@code ClientRecipeContainer} 里没有任何配方集合。
 *
 * <p>因此工作台配方的「按类型枚举」改由本索引统一提供：</p>
 * <ul>
 *   <li><b>服务端</b>：直接读 {@link RecipeManager#getRecipes()} 并按值类型过滤（等价于旧的
 *       {@code getAllRecipesFor}）；</li>
 *   <li><b>客户端</b>：读枪包同步过来的配方（{@code DataType.RECIPES}，由
 *       {@code CommonAssetsManager#getNetworkCache()} 在重载末尾序列化，走既有的
 *       {@code ServerMessageSyncGunPack} 通道）。</li>
 * </ul>
 */
public final class GunSmithTableRecipeIndex {
    private GunSmithTableRecipeIndex() {
    }

    @SuppressWarnings("unchecked")
    public static List<RecipeHolder<GunSmithTableRecipe>> getAll() {
        RecipeManager manager = serverRecipeManager();
        if (manager != null) {
            List<RecipeHolder<GunSmithTableRecipe>> list = new ArrayList<>();
            for (RecipeHolder<?> holder : manager.getRecipes()) {
                if (holder.value() instanceof GunSmithTableRecipe recipe) {
                    list.add((RecipeHolder<GunSmithTableRecipe>) holder);
                }
            }
            if (!list.isEmpty()) {
                return list;
            }
        }
        List<RecipeHolder<GunSmithTableRecipe>> list = new ArrayList<>();
        for (Map.Entry<Identifier, GunSmithTableRecipe> entry : CommonNetworkCache.INSTANCE.gunSmithTableRecipe.entrySet()) {
            list.add(new RecipeHolder<>(ResourceKey.create(Registries.RECIPE, entry.getKey()), entry.getValue()));
        }
        return list;
    }

    public static Optional<RecipeHolder<GunSmithTableRecipe>> getById(Identifier id) {
        RecipeManager manager = serverRecipeManager();
        if (manager != null) {
            RecipeHolder<?> holder = manager.byKey(ResourceKey.create(Registries.RECIPE, id)).orElse(null);
            if (holder != null && holder.value() instanceof GunSmithTableRecipe) {
                @SuppressWarnings("unchecked")
                RecipeHolder<GunSmithTableRecipe> casted = (RecipeHolder<GunSmithTableRecipe>) holder;
                return Optional.of(casted);
            }
        }
        GunSmithTableRecipe synced = CommonNetworkCache.INSTANCE.gunSmithTableRecipe.get(id);
        return synced == null
                ? Optional.empty()
                : Optional.of(new RecipeHolder<>(ResourceKey.create(Registries.RECIPE, id), synced));
    }

    private static RecipeManager serverRecipeManager() {
        CommonAssetsManager manager = CommonAssetsManager.getInstance();
        return manager == null ? null : manager.recipeManager;
    }
}
