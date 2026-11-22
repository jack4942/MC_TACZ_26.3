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

    /**
     * M122 dev：挂枪位姿预设（`hotbar_show` 从 1.20.1 起就没渲染过，枪包里的数值从未被目视校对）。
     * 索引对应 {@link #PRESETS} 的行，每一行是 `px,py,pz,rx,ry,rz,s`；-1 表示用枪包原值。
     */
    public static int devHotbarPosePreset = -1;
    /** M122 dev：上一次已打印的预设号，避免每帧刷屏。 */
    private static int devPoseLogged = -1;
    /** M122 dev：已经打过原点位移的预设号。 */
    private static final java.util.Set<Integer> devPoseOriginLogged = new java.util.HashSet<>();

    /** M122 dev：候选位姿。pos 单位是 1/16 格，rot 是角度，scale 是等比缩放。 */
    private static final float[][] PRESETS = {
            // M124：用正/负 pz 各拍一张正面图定死了方向 —— pz 取**负**时整把枪横在胸前，
            // 取**正**才是背后（origin 的世界 z 从 -4.53 抬到 -3.47，朝相机一侧）。
            // 之前 pz=+7 方向本来是对的，问题出在高度偏低、贴得不够远、枪身偏侧。
            // 这轮在 pz=8~10 区间把高度和倾角一起收口。
            {0, 18, 8, -180, 0, 35, 0.62f},    // 0 = 基准
            {0, 20, 8, -180, 0, 35, 0.62f},    // 1 = 更高
            {-2, 18, 8, -180, 0, 35, 0.62f},   // 2 = 微左
            {-2, 20, 8, -180, 0, 35, 0.62f},   // 3 = 更高 + 微左
            {0, 18, 10, -180, 0, 35, 0.62f},   // 4 = 更靠后
            {0, 18, 8, -180, 0, 25, 0.62f},    // 5 = 更平
            {0, 18, 8, -180, 0, 45, 0.62f},    // 6 = 更斜
            {-4, 19, 9, -180, 0, 30, 0.62f},   // 7 = 居中 + 抬高的综合档
    };

    /** M122 dev：候选组数，供探针排时序。 */
    public static int presetCount() {
        return PRESETS.length;
    }

    /**
     * M122：挂枪默认位姿（mod 侧）。
     *
     * <p><b>为什么不再用枪包里的 `hotbar_show`</b>：这个字段从 1.20.1 起就没有真正渲染过
     * （`Map&lt;String, LayerGunShow&gt;` 声明 + 整数键查询的错配，M120 已取证并修掉查询），
     * 所以 70 个枪包里的 70 组数值**从来没有被人眼校过一次**。实测 ak47 的
     * `pos[-3,20,3] rotate[-180,0,120]` 会把枪身一半埋进躯干、剩下半截斜着顶到脖子后面，
     * 正是用户报的「位置歪 / 穿模」。
     *
     * <p>六个候选轮次（见 out/tp-layer-M120.md 第 7 节）实测出两条硬结论：
     * <ul>
     *   <li>`py` 越大挂得越高（py=24 ≈ 颈肩、20 ≈ 上背、14 ≈ 中背、10 ≈ 腰）；</li>
     *   <li>`pz` 必须明显大于 3 才能脱离躯干 —— 躯干半深 0.125 格，pz=3 只有 0.1875 格，
     *       枪身自身厚度就把它吃回去了，看起来就是「插进后背」。</li>
     * </ul>
     * 取 py=16（上背）、pz=6（离背约 0.3 格）、rz=30（轻微斜挎，不像原值 120° 那样竖到脖后）。
     *
     * <p>想回到枪包数值：`-Dtacz.dev.packHotbarPose=true`。
     */
    private static final float[] DEFAULT_HOTBAR_POSE = {0, 18, 8, -180, 0, 35, 0.62f};

    /** M122：是否沿用枪包 `hotbar_show` 的原始数值（默认否，见 {@link #DEFAULT_HOTBAR_POSE}）。 */
    private static final boolean USE_PACK_HOTBAR_POSE = Boolean.getBoolean("tacz.dev.packHotbarPose");

    private static void renderGunItem(LivingEntity entity, PoseStack matrixStack, SubmitNodeCollector collector, int packedLight, ItemStack itemStack, LayerGunShow offhandShow) {
        Vector3f pos = offhandShow.getPos();
        Vector3f rotate = offhandShow.getRotate();
        Vector3f scale = offhandShow.getScale();
        float[] override = null;
        if (devHotbarPosePreset >= 0 && devHotbarPosePreset < PRESETS.length) {
            override = PRESETS[devHotbarPosePreset];
        } else if (!USE_PACK_HOTBAR_POSE) {
            override = DEFAULT_HOTBAR_POSE;
        }
        if (override != null) {
            pos = new Vector3f(override[0], override[1], override[2]);
            rotate = new Vector3f(override[3], override[4], override[5]);
            scale = new Vector3f(override[6], override[6], override[6]);
            if (devPoseLogged != devHotbarPosePreset) {
                devPoseLogged = devHotbarPosePreset;
                com.tacz.guns.GunMod.LOGGER.info("[M122] pose applied: source={}, pos=({}, {}, {}) rot=({}, {}, {}) scale={}",
                        devHotbarPosePreset >= 0 ? "preset " + devHotbarPosePreset : "mod default",
                        pos.x(), pos.y(), pos.z(), rotate.x(), rotate.y(), rotate.z(), scale.x());
            }
        }
        matrixStack.pushPose();
        matrixStack.translate(-pos.x() / 16f, 1.5 - pos.y() / 16f, pos.z() / 16f);
        matrixStack.scale(-scale.x(), -scale.y(), scale.z());
        Quaternionf rotation = new Quaternionf();
        MathUtil.toQuaternion((float) Math.toRadians(rotate.x), (float) Math.toRadians(rotate.y), (float) Math.toRadians(rotate.z), rotation);
        matrixStack.rotate(rotation);
        if (devHotbarPosePreset >= 0 && devPoseLogged == devHotbarPosePreset
                && !devPoseOriginLogged.contains(devHotbarPosePreset)) {
            devPoseOriginLogged.add(devHotbarPosePreset);
            org.joml.Matrix4f m = matrixStack.last().pose();
            com.tacz.guns.GunMod.LOGGER.info("[M122] preset {} origin in layer space = ({}, {}, {})",
                    devHotbarPosePreset, m.m30(), m.m31(), m.m32());
        }
        // 26.3: ItemRenderer#renderStatic 与 Minecraft#getItemRenderer 均删除，
        // 改为「解析成 ItemStackRenderState 再提交」的两阶段写法（与原版 ItemInHandLayer 同款）。
        ItemStackRenderState itemState = new ItemStackRenderState();
        Minecraft.getInstance().getItemModelResolver().updateForTopItem(itemState, itemStack,
                ItemDisplayContext.FIXED, entity.level(), null, entity.getId());
        itemState.submit(matrixStack, collector, packedLight, OverlayTexture.NO_OVERLAY, 0);
        matrixStack.popPose();
    }
}
