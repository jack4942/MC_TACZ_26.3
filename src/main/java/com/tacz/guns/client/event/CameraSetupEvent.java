package com.tacz.guns.client.event;

// M7: Shoulder Surfing 26.3 removed IShoulderSurfingCamera from the API used
// here. The optional camera branch is disabled; see the two notes below.
import com.tacz.guns.GunMod;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.event.BeforeRenderHandEvent;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.client.other.KeepingItemRenderer;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.event.common.GunFireEvent;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.api.item.nbt.AttachmentItemDataAccessor;
import com.tacz.guns.api.modifier.ParameterizedCachePair;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import com.tacz.guns.client.resource.pojo.display.gun.AdsCurve;
import com.tacz.guns.client.resource.pojo.display.gun.AdsFov;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientAttachmentVariantIndex;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.resource.modifier.custom.RecoilModifier;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.math.Easing;
import com.tacz.guns.util.math.MathUtil;
import com.tacz.guns.util.math.SecondOrderDynamics;
import com.tacz.guns.util.time.GunTime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ComputeFovModifierEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import com.tacz.guns.client.renderer.item.ItemAnimationRendererRegistry;
import org.apache.commons.math3.analysis.polynomials.PolynomialSplineFunction;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public class CameraSetupEvent {
    /**
     * 用于平滑 FOV 变化
     */
    public static final SecondOrderDynamics WORLD_FOV_DYNAMICS = new SecondOrderDynamics(0.5f, 1.2f, 0.5f, 0);
    public static final SecondOrderDynamics ITEM_MODEL_FOV_DYNAMICS = new SecondOrderDynamics(0.5f, 1.2f, 0.5f, 0);
    /**
     * M69 运行时探针：记录 {@code ViewportEvent.ComputeFov} 的投送次数。
     * 26.3 仍由 {@code Camera#modifyFovBasedOnDeathOrFluid} → {@code ClientHooks#getFieldOfView}
     * 每帧投送 2 次（世界 / 手部）；此计数用于确认投送链未被后续版本改动。
     */
    private static final AtomicInteger COMPUTE_FOV_DISPATCHES = new AtomicInteger();
    private static int fovDiagCount;
    private static PolynomialSplineFunction pitchSplineFunction;
    private static PolynomialSplineFunction yawSplineFunction;
    private static long shootTimeStamp = -1L;
    private static double xRotO = 0;
    private static double yRotO = 0;

    @SubscribeEvent
    public static void applyLevelCameraAnimation(ViewportEvent.ComputeCameraAngles event) {
        if (!Minecraft.getInstance().options.bobView().get()) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
        // 尝试调用物品的自定义相机动画
        AnimateGeoItemRenderer<?, ?> renderer = ItemAnimationRendererRegistry.get(stack);
        if (renderer != null) {
            renderer.applyLevelCameraAnimation(event, stack, player);
        }

    }

    @SubscribeEvent
    public static void applyItemInHandCameraAnimation(BeforeRenderHandEvent event) {
        if (!Minecraft.getInstance().options.bobView().get()) {
            return;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
        // 尝试调用物品的自定义相机动画
        AnimateGeoItemRenderer<?, ?> renderer = ItemAnimationRendererRegistry.get(stack);
        if (renderer != null) {
            renderer.applyItemInHandCameraAnimation(event, stack, player);
        }
    }

    /**
     * M69：纯计数订阅，<b>不修改 FOV</b>。
     *
     * <p>26.3 <b>仍在投送</b> {@code ViewportEvent.ComputeFov}：
     * {@code Camera#modifyFovBasedOnDeathOrFluid} → {@code ClientHooks#getFieldOfView} →
     * {@code EventBus.post} → {@code event.getFOV()} 作为 {@code calculateFov} /
     * {@code calculateHudFov} 的返回值。M69c 调用栈实证每帧 2 次，
     * {@code hudPass} 分别为 false / true，与 1.21.1 {@code usedConfiguredFov()} 语义一致。
     * 所以 M68 §5 的「FOV 断代」结论不成立（它比较的两张图都是 ADS，FOV 本来就相同）。
     *
     * <p>倍镜缩放已迁到 {@code CameraMixin} 的 RETURN 注入。这里保留订阅只为：
     * ① 运行时计数，防 NeoForge 日后改动投送点；② dev 下打印前 2 次调用栈；
     * ③ <b>不 setFOV</b>，避免与新通道双重缩放，也不覆盖其它 mod 对同一事件的修改。
     */
    @SubscribeEvent
    public static void observeComputeFov(ViewportEvent.ComputeFov event) {
        if (!Boolean.getBoolean("tacz.dev.scopeSelfTest")) {
            return;
        }
        int n = COMPUTE_FOV_DISPATCHES.incrementAndGet();
        if (n > 2) {
            return;
        }
        ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
        String callers = StackWalker.getInstance().walk(frames -> frames.limit(7)
                .map(f -> f.getClassName() + "#" + f.getMethodName())
                .collect(Collectors.joining(" <- ")));
        GunMod.LOGGER.info("[M69] ComputeFov dispatch #{}: fov={}, hudPass={}, isGun={}, partialTick={}, callers={}",
                n, event.getFOV(), FovPassState.isHudPass(), stack.getItem() instanceof IGun,
                event.getPartialTick(), callers);
    }

    public static int computeFovDispatchCount() {
        return COMPUTE_FOV_DISPATCHES.get();
    }

    /**
     * 世界 FOV：对应 26.3 {@code Camera#calculateFov} 的返回值，最终落到
     * {@code CameraRenderState#projectionMatrix}，决定世界（含镜孔内场景）的放大倍率。
     */
    public static float computeWorldFov(Entity entity, float baseFov, float partialTick) {
        if (Boolean.getBoolean("tacz.dev.noFov")) {
            return baseFov; // dev 对照：同机位产出「无缩放」基线
        }
        if (!(entity instanceof LivingEntity livingEntity)) {
            return baseFov;
        }
        ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
        if (!(stack.getItem() instanceof IGun iGun)) {
            return WORLD_FOV_DYNAMICS.update(baseFov);
        }
        float zoom = iGun.getAimingZoom(stack);
        AdsFov.Channel curve = TimelessAPI.getGunDisplay(stack)
                .map(GunDisplayInstance::getAdsFov).map(AdsFov::getWorld).orElse(null);
        float fovProgress = getFovProgress(livingEntity, partialTick, curve);
        float targetFov = (float) MathUtil.magnificationToFov(1 + (zoom - 1) * fovProgress, baseFov);
        float smoothedFov = WORLD_FOV_DYNAMICS.update(targetFov);
        float result = curve == null || curve.isSmooth() ? smoothedFov : targetFov;
        if (Boolean.getBoolean("tacz.dev.scopeSelfTest") && fovDiagCount++ % 20 < 1 && fovDiagCount <= 401) {
            GunMod.LOGGER.info("[M69] world fov: base={}, zoom={}, progress={}, target={}, result={} (ComputeFov posts={})",
                    baseFov, zoom, fovProgress, targetFov, result, COMPUTE_FOV_DISPATCHES.get());
        }
        return result;
    }

    /**
     * 手部 / HUD FOV：对应 26.3 {@code Camera#calculateHudFov} 的返回值（基准 70°），
     * 最终落到 {@code CameraRenderState#hudFov}，决定第一人称枪模型的透视。
     */
    public static float computeHudFov(Entity entity, float baseFov, float partialTick) {
        if (Boolean.getBoolean("tacz.dev.noFov")) {
            return baseFov;
        }
        if (!(entity instanceof LivingEntity livingEntity)) {
            return baseFov;
        }
        ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
        if (!(stack.getItem() instanceof IGun iGun)) {
            return ITEM_MODEL_FOV_DYNAMICS.update(baseFov);
        }
        Identifier scopeItemId = iGun.getAttachmentId(stack, AttachmentType.SCOPE);
        if (scopeItemId.equals(DefaultAssets.EMPTY_ATTACHMENT_ID)) {
            scopeItemId = iGun.getBuiltInAttachmentId(stack, AttachmentType.SCOPE);
        }
        Optional<GunDisplayInstance> gunDisplay = TimelessAPI.getGunDisplay(stack);
        // M144 dev：1.20.1 的默认资源包没有 model_fov（=70），26.3 的包显式写了 60。
        // 用一个探针覆盖值做同机位 A/B，判断"枪体不精细"是否来自这份 FOV 差异。
        // 必须保持 final：下游 orElseGet/lerp 的 lambda 会捕获它。
        float devModelFov = Float.parseFloat(System.getProperty("tacz.dev.modelFov", "0"));
        final float modelFov = devModelFov > 0.0F ? devModelFov
                : gunDisplay.map(GunDisplayInstance::getModelFov).orElse(baseFov);
        CompoundTag scopeTag = iGun.getAttachmentTag(stack, AttachmentType.SCOPE);
        int zoomNumber = AttachmentItemDataAccessor.getZoomNumberFromTag(scopeTag);
        Optional<ClientAttachmentVariantIndex> scopeVariant = TimelessAPI.getClientAttachmentVariantIndex(iGun.getAttachment(com.tacz.guns.client.util.ClientRegistryAccess.registries(), stack, AttachmentType.SCOPE));
        Identifier resolvedScopeItemId = scopeItemId;
        // 常驻状态使用枪械本身 model_fov；开镜状态优先使用配件 fov，若无则使用枪械本身 zoom_model_fov。
        float modifiedFov = scopeVariant
                .map(index -> {
                    float[] viewsFov = index.getViewsFov();
                    return viewsFov[zoomNumber % viewsFov.length];
                })
                .orElseGet(() -> TimelessAPI.getClientAttachmentIndex(resolvedScopeItemId)
                        .map(index -> {
                            float[] viewsFov = index.getViewsFov();
                            return viewsFov[zoomNumber % viewsFov.length];
                        })
                        .orElse(
                                gunDisplay
                                        .map(GunDisplayInstance::getZoomModelFov)
                                        .orElse(modelFov)
                        ));
        AdsFov.Channel curve = gunDisplay.map(GunDisplayInstance::getAdsFov).map(AdsFov::getModel).orElse(null);
        float fovProgress = getFovProgress(livingEntity, partialTick, curve);
        float targetFov = Mth.lerp(fovProgress, modelFov, modifiedFov);
        float smoothedFov = ITEM_MODEL_FOV_DYNAMICS.update(targetFov);
        return curve == null || curve.isSmooth() ? smoothedFov : targetFov;
    }

    private static float getFovProgress(LivingEntity entity, float partialTick, AdsCurve curve) {
        float progress = entity instanceof LocalPlayer localPlayer
                ? IClientPlayerGunOperator.fromLocalPlayer(localPlayer).getClientAimingProgress(partialTick)
                : IGunOperator.fromLivingEntity(entity).getSynAimingProgress();
        if (curve == null) {
            return (float) Easing.easeInExpo(progress);
        }
        return curve.evaluate(progress);
    }

    @SubscribeEvent
    public static void initialCameraRecoil(GunFireEvent event) {
        if (event.getLogicalSide().isClient()) {
            LivingEntity shooter = event.getShooter();
            LocalPlayer player = Minecraft.getInstance().player;
            if (!shooter.equals(player)) {
                return;
            }
            ItemStack mainHandItem = player.getMainHandItem();
            if (!(mainHandItem.getItem() instanceof IGun iGun)) {
                return;
            }
            AttachmentCacheProperty cacheProperty = IGunOperator.fromLivingEntity(player).getCacheProperty();
            if (cacheProperty == null) {
                return;
            }
            Identifier gunId = iGun.getGunId(mainHandItem);
            Optional<ClientGunIndex> gunIndexOptional = TimelessAPI.getClientGunIndex(gunId);
            if (gunIndexOptional.isEmpty()) {
                return;
            }
            ClientGunIndex gunIndex = gunIndexOptional.get();
            GunData gunData = gunIndex.getGunData();
            // 获取所有配件对摄像机后坐力的修改
            ParameterizedCachePair<Float, Float> attachmentRecoilModifier = cacheProperty.getCache(RecoilModifier.ID);
            IClientPlayerGunOperator clientPlayerGunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
            float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
            float aimingProgress = clientPlayerGunOperator.getClientAimingProgress(partialTicks);
            float zoom = iGun.getAimingZoom(mainHandItem);
            float aimingRecoilModifier = 1 - aimingProgress + aimingProgress / (float) Math.min(Math.sqrt(zoom), 1.5);
            // 如果是趴下，那么后坐力按 data 设计减少（默认为降低一半）
            if (!player.isSwimming() && player.getPose() == Pose.SWIMMING) {
                aimingRecoilModifier = aimingRecoilModifier * gunData.getCrawlRecoilMultiplier();
            }
            pitchSplineFunction = gunData.getRecoil().genPitchSplineFunction((float) attachmentRecoilModifier.left().eval(aimingRecoilModifier));
            yawSplineFunction = gunData.getRecoil().genYawSplineFunction((float) attachmentRecoilModifier.right().eval(aimingRecoilModifier));
            shootTimeStamp = GunTime.nowMillis();
            // M87：**不要**把 xRotO/yRotO 归零。
            // 归零会让新曲线（起点 value=0）把 `value - yRotO` 算成整段偏移，
            // 于是每一发都在玩家已经偏转的朝向上再叠一次 —— 连发时表现为
            // 「镜头慢慢往左倾斜」。保留上一发的残留后，新曲线第一帧的
            // `0 - 旧值` 正好把上一发未回正的部分还回去，净偏移不再累积。
        }
    }

    /** M87 dev：每帧 ComputeCameraAngles 的调用次数（>1 说明后坐力会被重复应用）。 */
    public static int devRecoilCallsPerFrame;
    public static int devRecoilCallsTotal;
    public static int devRecoilApplied;
    public static final StringBuilder devYawTrace = new StringBuilder();

    /** 上一帧 ComputeCameraAngles 的实际调用次数。 */
    public static int devRecoilCallsLastFrame;

    @SubscribeEvent
    public static void resetRecoilFrameCounter(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event) {
        devRecoilCallsLastFrame = devRecoilCallsPerFrame;
        devRecoilCallsPerFrame = 0;
    }

    /** M116：相机姿态异常检测状态（低噪常驻，正常游玩无日志）。 */
    private static int m116CamDiagFrames;
    private static float tac$lastPitch = Float.NaN;
    private static float tac$lastYaw = Float.NaN;
    private static int tac$camBurst;

    @SubscribeEvent
    public static void applyCameraRecoil(ViewportEvent.ComputeCameraAngles event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (Boolean.getBoolean("tacz.dev.inputDiag")) {
            devRecoilCallsPerFrame++;
            devRecoilCallsTotal++;
        }
        long timeTotal = GunTime.nowMillis() - shootTimeStamp;
        // M116：相机姿态异常检测（低噪常驻）—— 开火后若 pitch/yaw 单帧跳变超过 3 度即记录，
        // 用来判断用户报告的"开火后画面倾斜/抖动"是否为后坐力曲线未回正。正常游玩无日志。
        if (shootTimeStamp >= 0 && m116CamDiagFrames++ >= 0) {
            float pitch = player.getXRot();
            float yaw = player.getYRot();
            boolean jump = !Float.isNaN(tac$lastPitch) && (Math.abs(pitch - tac$lastPitch) > 3.0f || Math.abs(yaw - tac$lastYaw) > 3.0f);
            if (jump && tac$camBurst < 30) {
                com.tacz.guns.GunMod.LOGGER.warn(
                        "[M116] cam JUMP dt={} pitch={} (prev={}) yaw={} (prev={}) xRotO={} yRotO={}",
                        timeTotal, pitch, tac$lastPitch, yaw, tac$lastYaw, xRotO, yRotO);
                tac$camBurst++;
            }
            tac$lastPitch = pitch;
            tac$lastYaw = yaw;
        }
        if (shootTimeStamp >= 0 && timeTotal >= 0 && pitchSplineFunction != null && pitchSplineFunction.isValidPoint(timeTotal)) {
            double value = pitchSplineFunction.value(timeTotal);
            // M7: optional Shoulder Surfing camera path disabled (26.3 API change).
            player.setXRot(player.getXRot() - (float) (value - xRotO));
            xRotO = value;
        }
        if (shootTimeStamp >= 0 && timeTotal >= 0 && yawSplineFunction != null && yawSplineFunction.isValidPoint(timeTotal)) {
            double value = yawSplineFunction.value(timeTotal);
            // M7: optional Shoulder Surfing camera path disabled (26.3 API change).
            player.setYRot(player.getYRot() - (float) (value - yRotO));
            yRotO = value;
            if (Boolean.getBoolean("tacz.dev.inputDiag")) {
                devRecoilApplied++;
                devYawTrace.append(String.format("%.3f(%.3f) ", value, player.getYRot()));
                if (devYawTrace.length() > 1200) {
                    devYawTrace.setLength(0);
                }
            }
        }
    }

    public static void resetTimestamp() {
        shootTimeStamp = -1;
        pitchSplineFunction = null;
        yawSplineFunction = null;
        xRotO = 0;
        yRotO = 0;
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onComputeMovementFov(ComputeFovModifierEvent event) {
        if (!RenderConfig.DISABLE_MOVEMENT_ATTRIBUTE_FOV.get()) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        float f = 1.0f;
        if (player.getMainHandItem().getItem() instanceof AbstractGunItem) {
            if (player.getAbilities().flying) {
                f *= 1.1F;
            }
            event.setNewFovModifier(player.isSprinting() ? 1.15f * f : f);
        }
    }
}
