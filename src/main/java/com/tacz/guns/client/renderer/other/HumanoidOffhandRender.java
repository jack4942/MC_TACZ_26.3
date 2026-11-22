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
        // M125：改装界面（Z）里玩家本体不参与绘制，1.20.1 的这层只在渲染实体时触发，
        // 所以改装界面天然看不到挂枪。26.3 的 ItemInHandLayer 提交在改装界面里仍在跑，
        // 挂枪被画在拉近的相机附近，就是用户报的「按 Z 时枪下方多出一块贴图」。
        // 这里按同一语义补门禁：改装界面动画期间（含开/关 0.25s）不画**自己**的挂枪，
        // 别人身上的挂枪照常（多人同屏时不该被我的界面连带隐藏）。
        if (entity == Minecraft.getInstance().player
                && com.tacz.guns.client.animation.screen.RefitTransform.isActive()) {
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

    /** M125 dev：候选位姿。pos 单位是 1/16 格，rot 是角度，scale 是等比缩放。 */
    private static final float[][] PRESETS = {
            // M125：上一轮（M124）定稿的 rz=35 + rx=-180 在用户实机上是「背后看不到、胸前有枪」，
            // 说明 rx=-180 很可能把枪管从背后翻过来穿到了胸前。这轮把 rx 与 rz 两两正交拆开，
            // 先看「不翻 x」与「翻 x」在同样 pz 下的区别，再挑倾角。
            {0, 18, 6, 0, 0, 0, 0.62f},      // 0 = 无旋转基线（看枪模型原生朝向）
            {0, 18, 6, -180, 0, 0, 0.62f},   // 1 = 只翻 x（M124 的 rx 单独看）
            {0, 18, 6, 0, 0, 35, 0.62f},     // 2 = 斜挎（不翻 x）
            {0, 18, 6, -180, 0, 35, 0.62f},  // 3 = 斜挎（翻 x）= M124 定稿
            {0, 18, 6, 0, 0, 90, 0.62f},     // 4 = 竖着背
            {0, 18, 6, 0, 0, -35, 0.62f},    // 5 = 反向斜挎
            {0, 18, 6, 0, 180, 0, 0.62f},    // 6 = 绕 y 翻 180（左右镜像）
            {0, 18, 6, 0, 180, 35, 0.62f},   // 7 = 绕 y 翻 180 + 斜挎
            // M125b：枪包自带的 FIXED 朝向每把枪都不一样（ak47 自带 ~30° 斜，m4a1/kar98 基本水平），
            // 所以「只用原生朝向」做不到一致的斜挎。这四组给一个统一的躯干平面内倾角再看。
            {0, 18, 6, 0, 0, 30, 0.62f},     // 8 = 统一 +30°
            {0, 18, 6, 0, 0, -30, 0.62f},    // 9 = 统一 -30°
            {0, 18, 6, 0, 0, 50, 0.62f},     // 10 = 统一 +50°
            {0, 18, 6, 0, 0, 0, 0.72f},      // 11 = 原生朝向但放大到 0.72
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
    private static final float[] DEFAULT_HOTBAR_POSE = {0, 18, 6, 0, 0, 30, 0.62f};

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
