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
    /** M120 dev：hotbar_show 运行时类型/键集合只打前 3 次，避免刷屏。 */
    private static int devHotbarDiagCount;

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
            // M120：字段声明是 Map<String, LayerGunShow>，但实际反序列化出来的是 fastutil 的
            // Int2ObjectOpenHashMap（键是整数槽位）——按字符串键查会 ClassCastException
            // （M120 实测崩溃日志已取证）。这里按整数键查，并对运行时类型做防御。
            Object raw = ((java.util.Map<?, ?>) hotbarShow).get(inventoryIndex);
            if (Boolean.getBoolean("tacz.dev.offhandLayer") && devHotbarDiagCount < 3) {
                devHotbarDiagCount++;
                com.tacz.guns.GunMod.LOGGER.info("[M120] hotbar_show runtime type={}, size={}, keys={}, lookup={} -> {}",
                        hotbarShow.getClass().getName(), hotbarShow.size(), hotbarShow.keySet(),
                        inventoryIndex, raw);
            }
            if (!(raw instanceof LayerGunShow gunShow)) {
                return;
            }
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
