package com.tacz.guns.compat.jei;

import com.tacz.guns.init.ModItems;
import net.minecraft.world.item.ItemStack;

/**
 * M62：JEI 分类图标兜底。
 *
 * <p>进世界实机验证时暴露的真实错误（主菜单冒烟发现不了）：
 * 四个查询类 {@code IRecipeCategory} 都拿 {@code ModCreativeTabs.*.get().getIconItem()}
 * 当图标，而枪包未加载时这些 tab 的 icon 还是空栈（{@code minecraft:air}）。
 * JEI 31 的 {@code GuiHelper.createDrawableIngredient} 对空栈直接抛
 * {@code IllegalArgumentException: Ingredient is invalid and cannot be used as a drawable ingredient}，
 * 且这个异常会让 {@code GunModPlugin#registerCategories} 整体中断 —— 于是后面三个
 * category 也没注册上，{@code registerRecipes} 再连锁报
 * {@code There is no recipe category registered for: tacz:gun_attachment_query}。
 *
 * <p>所以「图标为空」不是外观问题，而是会让整个 JEI 插件加载失败的硬错误。
 * 这里给一个永不为空的兜底：优先用枪械物品本身，仍为空才退回原版火药。
 */
public final class JeiIcons {

    private JeiIcons() {
    }

    public static ItemStack orFallback(ItemStack preferred) {
        if (preferred != null && !preferred.isEmpty()) {
            return preferred;
        }
        ItemStack gun = new ItemStack(ModItems.MODERN_KINETIC_GUN.get());
        if (!gun.isEmpty()) {
            return gun;
        }
        return new ItemStack(net.minecraft.world.item.Items.GUNPOWDER);
    }
}
