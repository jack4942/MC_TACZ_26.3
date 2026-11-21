package com.tacz.guns.client.renderer.other;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.pojo.display.gun.LayerGunShow;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.util.math.MathUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public class HumanoidOffhandRender {
    /** M103 dev：副手层命中计数，用于验证钩子是否真的跑在第三人称渲染里。 */
    public static int devLayerCalls;
    public static int devOffhandDrawn;
    public static int devHotbarDrawn;

    public static void renderGun(LivingEntity entity, PoseStack matrixStack, SubmitNodeCollector collector, int packedLight) {
        devLayerCalls++;
        if (RenderConfig.DISABLE_THIRD_PERSON_OFFHAND_AND_HOTBAR_GUN_RENDER.get()) {
            return;
        }
        renderOffhandGun(entity, matrixStack, collector, packedLight);
        renderHotbarGun(entity, matrixStack, collector, packedLight);
    }

    private static void renderOffhandGun(LivingEntity entity, PoseStack matrixStack, SubmitNodeCollector collector, int packedLight) {
        ItemStack itemStack = entity.getOffhandItem();
        if (itemStack.isEmpty()) {
            return;
        }
        IGun iGun = IGun.getIGunOrNull(itemStack);
        if (iGun == null) {
            return;
        }
        TimelessAPI.getGunDisplay(itemStack).ifPresent(index -> {
            LayerGunShow offhandShow = index.getOffhandShow();
            devOffhandDrawn++;
            renderGunItem(entity, matrixStack, collector, packedLight, itemStack, offhandShow);
        });
    }

    private static void renderHotbarGun(LivingEntity entity, PoseStack matrixStack, SubmitNodeCollector collector, int packedLight) {
        if (!(entity instanceof Player player)) {
            return;
        }
        Inventory inventory = player.getInventory();
        for (int i = 0; i < 9; i++) {
            if (i == inventory.getSelectedSlot()) {
                continue;
            }
            ItemStack stack = inventory.getItem(i);
            renderHotbarGun(entity, matrixStack, collector, packedLight, stack, i);
        }
    }

    private static void renderHotbarGun(LivingEntity entity, PoseStack matrixStack, SubmitNodeCollector collector, int packedLight, ItemStack itemStack, int inventoryIndex) {
        if (itemStack.isEmpty()) {
            return;
        }
        IGun iGun = IGun.getIGunOrNull(itemStack);
        if (iGun == null) {
            return;
        }
        TimelessAPI.getGunDisplay(itemStack).ifPresent(display -> {
            var hotbarShow = display.getHotbarShow();
            if (hotbarShow == null || hotbarShow.isEmpty()) {
                return;
            }
            if (!hotbarShow.containsKey(inventoryIndex)) {
                return;
            }
            LayerGunShow gunShow = hotbarShow.get(inventoryIndex);
            devHotbarDrawn++;
            renderGunItem(entity, matrixStack, collector, packedLight, itemStack, gunShow);
        });
    }

    private static void renderGunItem(LivingEntity entity, PoseStack matrixStack, SubmitNodeCollector collector, int packedLight, ItemStack itemStack, LayerGunShow offhandShow) {
        Vector3f pos = offhandShow.getPos();
        Vector3f rotate = offhandShow.getRotate();
        Vector3f scale = offhandShow.getScale();
        matrixStack.pushPose();
        matrixStack.translate(-pos.x() / 16f, 1.5 - pos.y() / 16f, pos.z() / 16f);
        matrixStack.scale(-scale.x(), -scale.y(), scale.z());
        Quaternionf rotation = new Quaternionf();
        MathUtil.toQuaternion((float) Math.toRadians(rotate.x), (float) Math.toRadians(rotate.y), (float) Math.toRadians(rotate.z), rotation);
        matrixStack.rotate(rotation);
        // 26.3: ItemRenderer#renderStatic 与 Minecraft#getItemRenderer 均删除，
        // 改为「解析成 ItemStackRenderState 再提交」的两阶段写法（与原版 ItemInHandLayer 同款）。
        ItemStackRenderState itemState = new ItemStackRenderState();
        Minecraft.getInstance().getItemModelResolver().updateForTopItem(itemState, itemStack,
                ItemDisplayContext.FIXED, entity.level(), null, entity.getId());
        itemState.submit(matrixStack, collector, packedLight, OverlayTexture.NO_OVERLAY, 0);
        matrixStack.popPose();
    }
}
