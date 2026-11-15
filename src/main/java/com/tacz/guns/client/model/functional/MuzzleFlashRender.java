package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.IFunctionalRenderer;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.tacz.guns.client.particle.ThirdPersonMuzzleParticleManager;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.pojo.display.gun.MuzzleFlash;
import com.tacz.guns.compat.iris.IrisCompat;
import com.tacz.guns.resource.modifier.custom.SilenceModifier;
import com.tacz.guns.util.time.GunTime;
import it.unimi.dsi.fastutil.Pair;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.Map;
import java.util.WeakHashMap;

public class MuzzleFlashRender implements IFunctionalRenderer {
    private static final SlotModel MUZZLE_FLASH_MODEL = new SlotModel(true);
    /**
     * 50ms 显示时间
     */
    private static final long TIME_RANGE = 50;
    public static boolean isSelf = false;
    private static long shootTimeStamp = -1;

    /**
     * M73/M75 dev-only：量化第一人称枪口火光的门禁。
     * {@code passed} 只说明「标志位 + 时间窗都过了」，{@code doRender} 说明四边形被提交，
     * {@code quadDrawn} 说明绘制回调真的执行了 —— 三者相等才叫「火光真的进到顶点流」。
     *
     * <p>M75 实测：官方枪包 68 把枪全部是 {@code "type": "renew"}，
     * {@code if (muzzleFlash.isRenew()) return;} 让这条四边形路径在默认内容下**完全不可达**，
     * 只有第三方 1.x 枪包会走到；用 {@code tacz.dev.legacyMuzzleFlash} 强制打开后才可复现。
     */
    private static int devSubmitCalls;
    private static int devGateBlocked;
    private static int devGatePassed;
    /** M75 dev-only：真正把两个四边形提交出去（`doRender` 走到底）的次数。 */
    private static int devDoRenderCalls;
    /** M75 dev-only：提交出去的四边形**被绘制回调执行**的次数（与 `doRender` 不等就说明节点没被本帧消费）。 */
    private static int devQuadDrawn;

    public static void devResetCounters() {
        devSubmitCalls = 0;
        devGateBlocked = 0;
        devGatePassed = 0;
        devDoRenderCalls = 0;
        devQuadDrawn = 0;
    }

    public static String devStats() {
        return "flash submit=" + devSubmitCalls + ", blocked=" + devGateBlocked
                + ", passed=" + devGatePassed + ", doRender=" + devDoRenderCalls
                + ", quadDrawn=" + devQuadDrawn;
    }
    private static float muzzleFlashRandomRotate = 0;
    private static Matrix3f muzzleFlashNormal = new Matrix3f();
    private static Matrix4f muzzleFlashPose = new Matrix4f();

    /**
     * 第三人称开火时间戳（按实体）：让附着在枪口骨骼上的四边形火光对任意射手生效，
     * 随枪械渲染逐帧附着（跟随枪口），其他玩家视角也始终可见。WeakHashMap 避免实体泄漏。
     */
    private static final Map<LivingEntity, Long> TP_SHOOT_TIMESTAMPS = new WeakHashMap<>();

    private final BedrockGunModel bedrockGunModel;

    public MuzzleFlashRender(BedrockGunModel bedrockGunModel) {
        this.bedrockGunModel = bedrockGunModel;
    }

    public static void onShoot() {
        // 记录开火时间戳
        shootTimeStamp = GunTime.nowMillis();
        // 随机给予枪口火焰的旋转
        muzzleFlashRandomRotate = (float) (Math.random() * 360);
    }

    /**
     * 记录某实体（任意射手）的第三人称开火时间戳，用于附着在枪口骨骼上的火光。
     */
    public static void onEntityShoot(LivingEntity entity) {
        TP_SHOOT_TIMESTAMPS.put(entity, GunTime.nowMillis());
    }

    public static void resetTimestamps() {
        shootTimeStamp = -1;
        TP_SHOOT_TIMESTAMPS.clear();
    }

    private static void renderMuzzleFlash(GunDisplayInstance display, PoseStack poseStack, long time, BedrockRenderContext context) {
        MuzzleFlash muzzleFlash = display.getMuzzleFlash();
        if (muzzleFlash == null) {
            return;
        }
        // 每帧捕获当前枪口变换，使火光逐帧跟随枪口（后坐/摆动/瞄准均跟随）
        muzzleFlashNormal = new Matrix3f(poseStack.last().normal());
        muzzleFlashPose = new Matrix4f(poseStack.last().pose());
        // M75：当场提交，不再 `delegateRender`。功能性骨骼在**绘制回调内部**被遍历，
        // 那里注册的委托只能等到下一次 `submit` 才执行 —— 火光会整体滞后一帧，
        // 位姿与 `time` 也都是上一帧的（实测连「关掉火光」的那一帧都还在画上一帧的四边形）。
        doRender(context.light(), context.overlay(), muzzleFlash, time, context.collector());
    }

    private static void doRender(int light, int overlay, MuzzleFlash muzzleFlash, long time, SubmitNodeCollector collector) {
        if (muzzleFlashNormal != null && muzzleFlashPose != null) {
            devDoRenderCalls++;
            float scale = 0.5f * muzzleFlash.getScale();
            float scaleTime = TIME_RANGE / 2.0f;
            scale = time < scaleTime ? (scale * (time / scaleTime)) : scale;

            // 推送到指定位置
            PoseStack poseStack2 = new PoseStack();
            poseStack2.last().normal().mul(muzzleFlashNormal);
            poseStack2.last().pose().mul(muzzleFlashPose);

            // 两个阶段各提交一个自己的渲染类型节点：半透明背景 + 发光叠加
            poseStack2.pushPose();
            {
                poseStack2.scale(scale, scale, scale);
                poseStack2.rotate(Axis.ZP.rotationDegrees(muzzleFlashRandomRotate));
                poseStack2.translate(0, -1, 0);
                RenderType renderTypeBg = RenderTypes.entityTranslucent(muzzleFlash.getTexture());
                collector.submitCustomGeometry(poseStack2, renderTypeBg,
                        (pose, buffer) -> {
                            devQuadDrawn++;
                            MUZZLE_FLASH_MODEL.render(BedrockRenderContext.newStack(pose), buffer, light, overlay);
                        });
            }
            poseStack2.popPose();

            poseStack2.pushPose();
            {
                poseStack2.scale(scale / 2, scale / 2, scale / 2);
                poseStack2.rotate(Axis.ZP.rotationDegrees(muzzleFlashRandomRotate));
                poseStack2.translate(0, -0.9, 0);
                RenderType renderTypeLight = RenderTypes.energySwirl(muzzleFlash.getTexture(), 1, 1);
                collector.submitCustomGeometry(poseStack2, renderTypeLight,
                        (pose, buffer) -> MUZZLE_FLASH_MODEL.render(BedrockRenderContext.newStack(pose), buffer, light, overlay));
            }
            poseStack2.popPose();
        }
    }

    @Override
    public void submit(PoseStack poseStack, BedrockRenderContext context) {
        ItemDisplayContext transformType = context.transformType();
        int light = context.light();
        int overlay = context.overlay();
        devSubmitCalls++;
        if (IrisCompat.isRenderShadow()) {
            return;
        }
        long time;
        if (transformType.firstPerson()) {
            // 第一人称：仅本机玩家开火；renew 枪械由 FP 粒子系统表现
            if (!isSelf) {
                devGateBlocked++;
                return;
            }
            if (!GunTime.isWithin(shootTimeStamp, TIME_RANGE + 1)) {
                devGateBlocked++;
                return;
            }
            devGatePassed++;
            time = GunTime.nowMillis() - shootTimeStamp;
        } else {
            // 第三人称：任意实体（本机 F5 + 其他玩家），按实体计时，附着枪口渲染（跟随枪口）
            LivingEntity entity = ThirdPersonMuzzleParticleManager.currentEntity;
            if (entity == null) {
                return;
            }
            Long ts = TP_SHOOT_TIMESTAMPS.get(entity);
            if (ts == null) {
                return;
            }
            time = GunTime.nowMillis() - ts;
            if (time < 0 || time > TIME_RANGE) {
                TP_SHOOT_TIMESTAMPS.remove(entity);
                return;
            }
        }
        ItemStack currentGunItem = bedrockGunModel.getCurrentGunItem();

        TimelessAPI.getGunDisplay(currentGunItem).ifPresent(display -> {
            MuzzleFlash muzzleFlash = display.getMuzzleFlash();
            if (muzzleFlash == null) {
                return;
            }
            // renew 枪械的枪口火光由 snowstorm 粒子表现（第一人称 FP 粒子 / 第三人称锚点跟随世界粒子），
            // 不再渲染旧四边形火光；default 枪械保留四边形火光（第一人称本机 + 第三人称按实体）
            // M75 dev-only：`tacz.dev.legacyMuzzleFlash` 强制把 renew 枪械也走四边形路径 ——
            // 官方枪包里 68 把枪全是 renew，这条路径在默认内容下不可达，只有第三方 1.x 枪包会走到。
            if (muzzleFlash.isRenew() && !Boolean.getBoolean("tacz.dev.legacyMuzzleFlash")) {
                return;
            }
            ItemStack muzzleAttachment = bedrockGunModel.getCurrentAttachmentItem().get(AttachmentType.MUZZLE);
            IAttachment iAttachment = IAttachment.getIAttachmentOrNull(muzzleAttachment);
            if (iAttachment != null) {
                Identifier attachmentId = iAttachment.getAttachmentId(muzzleAttachment);
                TimelessAPI.getCommonAttachmentIndex(attachmentId).ifPresent(index -> {
                    var modifier = index.getData().getModifier();
                    if (modifier.containsKey(SilenceModifier.ID) && modifier.get(SilenceModifier.ID).getValue() instanceof Pair<?, ?> pair) {
                        // 如果安装了消音器，则不渲染枪口火光
                        if (((Pair<Integer, Boolean>) pair).right()) {
                            return;
                        }
                    }
                    renderMuzzleFlash(display, poseStack, time, context);
                });
            } else {
                renderMuzzleFlash(display, poseStack, time, context);
            }
        });
    }
}
