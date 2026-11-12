package com.tacz.guns.client.renderer.item;

import com.tacz.guns.api.item.gun.AbstractGunItem;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 26.3 删除了 {@code Item#initializeClient} 与
 * {@code IClientItemExtensions#getCustomRenderer()}，物品不能再通过客户端扩展挂一个
 * BEWLR 单例。TaCZ 的 7 个客户端动画事件原本靠这个钩子找到
 * {@link AnimateGeoItemRenderer}（动画状态机的宿主），这里用按 Item 实例懒加载的
 * 显式注册表替代，语义保持一致。
 *
 * <p>原实现的 {@code instanceof AnimateGeoItemRenderer} 检查只可能命中
 * {@link GunItemRendererWrapper}：{@code AmmoItemRenderer} /
 * {@code AttachmentItemRenderer} / {@code GunSmithTableItemRenderer} 继承的是
 * {@code BlockEntityWithoutLevelRenderer}。因此本注册表同样只对
 * {@link AbstractGunItem} 返回实例，其余物品返回 {@code null}，与旧行为等价。
 *
 * <p>这里只负责「动画状态机入口」。26.3 的物品渲染挂接改为数据驱动的
 * {@code SpecialModelRenderer} + 物品模型 JSON，属于后续批次（M41），
 * 本类不承担渲染注册。
 */
public final class ItemAnimationRendererRegistry {
    private static final Map<Item, GunItemRendererWrapper> RENDERERS = new IdentityHashMap<>();

    private ItemAnimationRendererRegistry() {
    }

    @Nullable
    public static AnimateGeoItemRenderer<?, ?> get(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof AbstractGunItem)) {
            return null;
        }
        return RENDERERS.computeIfAbsent(stack.getItem(), item -> new GunItemRendererWrapper());
    }

    /** 资源重载或世界切换时清空，避免持有过期的模型/状态机。 */
    public static void clear() {
        RENDERERS.clear();
    }
}
