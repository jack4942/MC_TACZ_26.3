package com.tacz.guns.client.renderer.item;

import com.github.mcmodderanchor.simplebedrockmodel.v1.common.resource.pojo.ParticleEffectData;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.guns.api.client.event.BeforeRenderHandEvent;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.animation.screen.RefitTransform;
import com.tacz.guns.client.animation.statemachine.GunAnimationConstant;
import com.tacz.guns.client.animation.statemachine.GunAnimationStateContext;
import com.tacz.guns.client.event.CameraSetupEvent;
import com.tacz.guns.client.event.FirstPersonRenderEvent;
import com.tacz.guns.client.event.FirstPersonRenderGunEvent;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.functional.MuzzleFlashRender;
import com.tacz.guns.client.model.functional.ShellRender;
import com.tacz.guns.client.particle.MuzzleParticleManager;
import com.tacz.guns.client.renderer.scope.ScopeClipRenderTypes;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.util.FirstPersonRenderMath;
import com.tacz.guns.client.util.ItemSlotGeometry;
import com.tacz.guns.client.util.ParticleRenderMath;
import com.tacz.guns.util.RenderDistance;
import com.tacz.guns.util.math.MathUtil;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.apache.commons.lang3.tuple.Pair;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.List;
import java.util.Optional;

import static com.tacz.guns.client.particle.ThirdPersonMuzzleParticleManager.currentEntity;
import static com.tacz.guns.client.particle.ThirdPersonMuzzleParticleManager.onMuzzleRendered;
import static net.minecraft.world.item.ItemDisplayContext.*;

/**
 * 负责主要的枪械动画模型渲染。额外的效果见 {@link com.tacz.guns.client.event.FirstPersonRenderGunEvent}
 */
public class GunItemRendererWrapper extends AnimateGeoItemRenderer<BedrockGunModel, GunAnimationStateContext> {
    private static final SlotModel SLOT_GUN_MODEL = new SlotModel();
    private static BedrockGunModel lastModel = null;
    public static final Vector3f muzzleRenderOffset = new Vector3f();
    /** M70 dev：第一人称动画诊断限流计数，仅 tacz.dev.scopeSelfTest 下使用。 */
    private static int m70DiagFrames;
    /** M116/M118：走路抖动诊断状态（`-Dtacz.dev.walkDiag=true` 才写入，默认零开销且不刷日志）。 */
    private static int devWalkDiagFrames;
    private static float tac$lastWalkDist = Float.NaN;
    private static float tac$lastOffX;
    private static float tac$lastOffY;
    private static int tac$diagBurst;
    /** M117 dev：本帧 / 上一帧第一人称提交次数（>1 说明同一把枪被画了两遍）。 */
    public static int devFpCallsThisFrame;
    public static int devFpCallsLastFrame;

    /** M118 dev：把走路抖动诊断的帧计数与跳变基线归零，供探针在「开始走」那一刻采样。 */
    public static void resetWalkDiag() {
        devWalkDiagFrames = 0;
        tac$lastWalkDist = Float.NaN;
        tac$lastOffX = 0f;
        tac$lastOffY = 0f;
        tac$diagBurst = 0;
    }

    /**
     * M73：待归还的手部开关。改装界面打开时 {@code renderHand} 会被置 false，
     * 但读取它的是帧末骨骼遍历里的 {@code LeftHandRender} —— 因此不能在本帧提交末尾归还，
     * 只能记下「模型 + 原值」，下一次第一人称渲染入口再还。枪械模型按枪包索引共享，
     * 同一时刻只会有一个第一人称模型处于这一状态，单槽足够。
     */
    private static @Nullable BedrockGunModel PENDING_RENDER_HAND_MODEL;
    private static boolean PENDING_RENDER_HAND_VALUE = true;

    private static void restorePendingRenderHand() {
        if (PENDING_RENDER_HAND_MODEL != null) {
            PENDING_RENDER_HAND_MODEL.setRenderHand(PENDING_RENDER_HAND_VALUE);
            PENDING_RENDER_HAND_MODEL = null;
        }
    }

    public GunItemRendererWrapper() {
        super();
    }

    @Override
    public GunAnimationStateContext initContext(ItemStack stack, Player player, float partialTick) {
        GunAnimationStateContext context = new GunAnimationStateContext();
        this.updateContext(context, stack, player, partialTick);
        return context;
    }

    @Override
    public void updateContext(GunAnimationStateContext context, ItemStack stack, Player player, float partialTick) {
        context.setPartialTicks(partialTick);
        context.setCurrentGunItem(stack);
    }

    @Override
    public void tryInit(ItemStack stack, Player player, float partialTick) {
        super.tryInit(stack, player, partialTick);
    }

    @Override
    public void tryExit(ItemStack stack, long putAwayTime) {
        var stateMachine = getStateMachine(stack);
        if (stateMachine == null) {
            return;
        }
        stateMachine.processContextIfExist(context -> {
            context.setPutAwayTime(putAwayTime / 1000F);
            context.setCurrentGunItem(stack);
        });
        if (Boolean.getBoolean("tacz.dev.keepProbe")) {
            GunMod.LOGGER.info("[M103] tryExit(): putAway={}, initialized={}",
                    putAwayTime, stateMachine.isInitialized());
        }
        if(stateMachine.isInitialized()) {
            stateMachine.trigger(GunAnimationConstant.INPUT_PUT_AWAY);
            // D1-3：与基类一致，延迟 exit 让切出动画播完；窗口由 KeptGunRender 驱动。
            if (putAwayTime > 0) {
                keepForDeferredExit(stack, putAwayTime);
            } else {
                stateMachine.exit();
                stateMachine.setExitingTime(0L);
            }
        }
    }

    /** D1-3：登记延迟退出窗口（字段在基类）。 */
    private void keepForDeferredExit(ItemStack stack, long putAwayTime) {
        // M128：必须把**这个物品解析出来的状态机**一起登记 —— 基类那个 stateMachine 字段
        // 全仓没有赋值点，`getStateMachine(stack)` 才是枪械真正在用的那一个。
        markDeferredExit(getStateMachine(stack), putAwayTime);
        KeptGunRender.keep(this, stack, putAwayTime + 50L);
    }

    @Override
    public long getPutAwayTime(ItemStack stack) {
        if (stack.getItem() instanceof IGun iGun) {
            return TimelessAPI.getCommonGunIndex(iGun.getGunId(stack))
                    .map(index -> (long) (index.getGunData().getPutAwayTime() * 1000L))
                    .orElse(0L);
        }
        return 0;
    }

    @Nullable
    @Override
    public LuaAnimationStateMachine<GunAnimationStateContext> getStateMachine(ItemStack stack) {
        return TimelessAPI.getGunDisplay(stack).map(GunDisplayInstance::getAnimationStateMachine).orElse(null);
    }

    @Override
    public BedrockGunModel getModel(ItemStack stack) {
        return TimelessAPI.getGunDisplay(stack).map(GunDisplayInstance::getGunModel).orElse(null);
    }

    @Override
    public Identifier getTextureLocation(ItemStack stack) {
        return TimelessAPI.getGunDisplay(stack).map(GunDisplayInstance::getModelTexture).orElse(null);
    }

    @Override
    public void applyLevelCameraAnimation(ViewportEvent.ComputeCameraAngles event, ItemStack stack, LocalPlayer player) {
        if (!(stack.getItem() instanceof IGun iGun)) {
            return;
        }
        Optional.ofNullable(getModel(stack)).ifPresent(model -> {
            if (lastModel != model) {
                // 切换枪械模型的时候清理一下摄像机动画数据，以避免上一次播放到一半的摄像机动画影响观感。
                model.cleanCameraAnimationTransform();
                lastModel = model;
            }
            IClientPlayerGunOperator clientPlayerGunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
            float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
            float aimingProgress = clientPlayerGunOperator.getClientAimingProgress(partialTicks);
            float zoom = iGun.getAimingZoom(stack);
            float multiplier = 1 - aimingProgress + aimingProgress / (float) Math.sqrt(zoom);
            this.applyLevelCameraAnimation(event, stack, multiplier);
        });
    }

    @Override
    public void applyItemInHandCameraAnimation(BeforeRenderHandEvent event, ItemStack stack, LocalPlayer player) {
        if (!(stack.getItem() instanceof IGun iGun)) {
            return;
        }
        Optional.ofNullable(getModel(stack)).ifPresent(model -> {
            PoseStack poseStack = event.getPoseStack();
            IClientPlayerGunOperator clientPlayerGunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
            float partialTicks = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
            float aimingProgress = clientPlayerGunOperator.getClientAimingProgress(partialTicks);
            float zoom = iGun.getAimingZoom(stack);
            float multiplier = 1 - aimingProgress + aimingProgress / (float) Math.sqrt(zoom);
            Quaternionf quaternion = MathUtil.multiplyQuaternion(model.getCameraAnimationObject().rotationQuaternion, multiplier);
            poseStack.rotate(quaternion);
            // 截至目前，摄像机动画数据已消费完毕。是否有更好的清理动画数据的方法？
            model.cleanCameraAnimationTransform();
        });
    }

    @Override
    public void renderFirstPerson(LocalPlayer player, ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack, SubmitNodeCollector collector,
                                  int light, float partialTick) {
        if (!(stack.getItem() instanceof IGun)) {
            return;
        }
        // M149 dev：出「背景板」。枪体屏幕尺寸只能靠「有枪帧 - 无枪帧」精确分割 ——
        // 场景会随日光/小地图缓慢漂移，逐帧阈值分割量不准（M148 踩过）。只在探针里打开。
        if (Boolean.getBoolean("tacz.dev.hideGun")) {
            return;
        }

        TimelessAPI.getGunDisplay(stack).ifPresent(display -> {
            BedrockGunModel gunModel = display.getGunModel();
            var animationStateMachine = display.getAnimationStateMachine();
            if (gunModel == null) {
                return;
            }
            devFpCallsThisFrame++;

            // M70：26.3 两阶段渲染下，BedrockModel.submitGeometry 只是登记惰性节点，
            // 骨骼树的遍历（含 FunctionalBedrockPart 捕获的手臂 pose）要等到帧末
            // ScopePass.replay() -> renderAllFeatures 才真正发生。1.21.1 的
            // 「提交完立刻 cleanAnimationTransform」在 26.3 等于绘制前就把
            // BedrockPart 的 offset / additionalQuaternion 清零，绘制阶段只能读到
            // 默认姿态 —— 实机表现就是第一人称两根竖直柱状手臂、枪体 idle/ADS 动画全丢。
            // 因此把清理移到「本帧写入动画之前」：上一帧的动画已绘制完毕，可以安全清掉，
            // 而本帧写入的动画会一直存活到帧末绘制完成。
            gunModel.cleanAnimationTransform();

            // M73：第一人称「自渲染」标志位（{@code MuzzleFlashRender.isSelf} /
            // {@code ShellRender.isSelf} / {@code BedrockGunModel#renderHand}）都是
            // <b>提交期写入、绘制期读取</b>：功能骨骼（左/右手、抛壳、枪口火光）要等
            // 帧末 {@code ScopePass.replay()} → {@code renderAllFeatures} 的骨骼遍历
            // 才会被调用。1.21.1 的「提交完立刻复位」在 26.3 下等于绘制前清零，
            // 门禁必读 {@code false} —— M73a 实测：一次连发里 110 次骨骼遍历、
            // 110 次被 {@code isSelf} 挡下、0 次通过（抛壳与 default 型枪口火光全灭，
            // 改装界面也关不掉手臂）。
            // 复位点因此改到「下一次第一人称渲染的入口」，与 M70 的 cleanAnimationTransform
            // 同一范式：标志位覆盖整个「写入 → 绘制完成」区间。
            boolean legacyFpFlags = Boolean.getBoolean("tacz.dev.legacyFpFlags");
            if (!legacyFpFlags) {
                restorePendingRenderHand();
            }

            // 在渲染之前，先更新动画，让动画数据写入模型
            List<ParticleEffectData> pendingParticles = null;
            if (animationStateMachine != null) {
                animationStateMachine.processContextIfExist(context -> {
                    updateContext(context, stack, player, partialTick);
                });
                animationStateMachine.update();
                // 消费本帧动画 particle_effects 关键帧触发的粒子请求
                pendingParticles = animationStateMachine.getAnimationController().consumePendingParticles();
            }

            // M70 dev：定位「第一人称手臂停在默认竖直姿态」——判断动画状态机是否真的把
            // 位移/旋转写进了 lefthand / righthand 骨骼。仅诊断，不改变任何渲染行为。
            if (Boolean.getBoolean("tacz.dev.scopeSelfTest") && m70DiagFrames++ % 40 == 0 && m70DiagFrames <= 240) {
                var controller = animationStateMachine == null ? null : animationStateMachine.getAnimationController();
                var runner = controller == null ? null : controller.getAnimation(0);
                com.tacz.guns.GunMod.LOGGER.info(
                        "[M70] fp anim: sample={}, gunTime={}, machine={}, initialized={}, context={}, "
                                + "runner0={}, progressNs={}, lefthand={}, righthand={}, lefthand_pos={}, righthand_pos={}, root={}",
                        m70DiagFrames, com.tacz.guns.util.time.GunTime.nowMillis(),
                        animationStateMachine == null ? "null" : "present",
                        animationStateMachine == null ? "n/a" : animationStateMachine.isInitialized(),
                        animationStateMachine == null || animationStateMachine.getContext() == null ? "null" : "present",
                        runner == null ? "null" : "present",
                        runner == null ? -1 : runner.getProgressNs(),
                        describePart(gunModel.getNode("lefthand")),
                        describePart(gunModel.getNode("righthand")),
                        describePart(gunModel.getNode("lefthand_pos")),
                        describePart(gunModel.getNode("righthand_pos")),
                        describePart(gunModel.getRootNode()));
            }

            poseStack.pushPose();
            // 逆转原版施加在手上的延滞效果，改为写入模型动画数据中
            float xRotOffset = Mth.lerp(partialTick, player.xBobO, player.xBob);
            float yRotOffset = Mth.lerp(partialTick, player.yBobO, player.yBob);
            float xRot = player.getViewXRot(partialTick) - xRotOffset;
            float yRot = player.getViewYRot(partialTick) - yRotOffset;
            poseStack.rotate(Axis.XP.rotationDegrees(xRot * -0.1F));
            poseStack.rotate(Axis.YP.rotationDegrees(yRot * -0.1F));
            BedrockPart rootNode = gunModel.getRootNode();
            // M118：摇摆增量单独留一份，供走路抖动诊断区分「本帧加了多少」与「累计到多少」。
            float swayBeforeX = 0f;
            float swayBeforeY = 0f;
            float swayAddX = 0f;
            float swayAddY = 0f;
            if (rootNode != null) {
                xRot = (float) Math.tanh(xRot / 25) * 25;
                yRot = (float) Math.tanh(yRot / 25) * 25;
                swayBeforeX = rootNode.offsetX;
                swayBeforeY = rootNode.offsetY;
                swayAddX = yRot * 0.1F / 16F / 3F;
                swayAddY = -xRot * 0.1F / 16F / 3F;
                rootNode.offsetX += swayAddX;
                rootNode.offsetY += swayAddY;
                rootNode.additionalQuaternion.mul(Axis.XP.rotationDegrees(xRot * 0.05F));
                rootNode.additionalQuaternion.mul(Axis.YP.rotationDegrees(yRot * 0.05F));
            }
            // M116/M118：走路抖动诊断。**默认关闭**（M117 之前的版本是常驻的，把用户 latest.log
            // 刷了 50 行 WARN，属于诊断泄漏）。用 -Dtacz.dev.walkDiag=true 打开：
            //   · 默认只记「非连续跳变」（walkDist 或 root offset 单帧位移 > 阈值）；
            //   · 再加 -Dtacz.dev.walkDiagDump=true 则逐帧全量打印，用于判断偏移是
            //     「每帧清零后重新累加」还是「跨帧累加」（后者才是看得见的抖）。
            if (Boolean.getBoolean("tacz.dev.walkDiag")) {
                var m = display.getAnimationStateMachine();
                final float[] wd = {Float.NaN};
                if (m != null) {
                    m.processContextIfExist(c -> {
                        if (c instanceof com.tacz.guns.client.animation.statemachine.GunAnimationStateContext gc) {
                            wd[0] = gc.getWalkDist();
                        }
                    });
                }
                devWalkDiagFrames++;
                float curOffX = rootNode == null ? 0f : rootNode.offsetX;
                float curOffY = rootNode == null ? 0f : rootNode.offsetY;
                if (Boolean.getBoolean("tacz.dev.walkDiagDump") && devWalkDiagFrames <= 120) {
                    com.tacz.guns.GunMod.LOGGER.info(
                            "[M118] walk FRAME f={} pt={} xRot={} yRot={} before=({},{}) add=({},{}) after=({},{}) "
                                    + "walkDist={} walkPos={} speed={} sprint={}",
                            devWalkDiagFrames, partialTick, xRot, yRot,
                            swayBeforeX, swayBeforeY, swayAddX, swayAddY, curOffX, curOffY,
                            wd[0], player.walkAnimation.position(), player.walkAnimation.speed(),
                            player.isSprinting());
                }
                boolean jump = (!Float.isNaN(wd[0]) && Math.abs(wd[0] - tac$lastWalkDist) > 1.2f)
                        || Math.abs(curOffX - tac$lastOffX) > 0.15f
                        || Math.abs(curOffY - tac$lastOffY) > 0.15f;
                if (jump && tac$diagBurst < 20) {
                    com.tacz.guns.GunMod.LOGGER.warn(
                            "[M116] walk JUMP f={} pt={} walkDist={} (prev={}) rootOff=({},{}) (prev={},{}) walkPos={} speed={} sprint={}",
                            devWalkDiagFrames, partialTick, wd[0], tac$lastWalkDist,
                            curOffX, curOffY, tac$lastOffX, tac$lastOffY,
                            player.walkAnimation.position(), player.walkAnimation.speed(), player.isSprinting());
                    tac$diagBurst++;
                }
                tac$lastWalkDist = wd[0];
                tac$lastOffX = curOffX;
                tac$lastOffY = curOffY;
            }
            // 从渲染原点 (0, 24, 0) 移动到模型原点 (0, 0, 0)
            poseStack.translate(0, 1.5f, 0);
            // 基岩版模型是上下颠倒的，需要翻转过来。
            poseStack.rotate(Axis.ZP.rotationDegrees(180f));
            // 应用持枪姿态变换，如第一人称摄像机定位
            FirstPersonRenderGunEvent.applyFirstPersonGunTransform(player, stack, poseStack, gunModel, partialTick);

            InteractionHand hand = ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                    ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
            // M76：挂回第一人称粒子层。基准 pose 必须与发射器绑定时一致，因此先捕获、
            // 再消费开火/动画粒子请求，最后把绘制登记到枪体的模板窗口内（让粒子被镜内剔除）。
            // `tacz.dev.noFpParticles` 只用于 M76 的同机位 A/B，不碰产品逻辑。
            if (!Boolean.getBoolean("tacz.dev.noFpParticles")) {
                var fpParticles = MuzzleParticleManager.getParticleSystem();
                updateParticleEmitterTransforms(fpParticles, poseStack, hand);
                MuzzleParticleManager.spawnAndBind(fpParticles, poseStack, gunModel, hand, pendingParticles);
                gunModel.setParticleWindowRenderer((particlePose, context) -> {
                    Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
                    float pitch = (float) Math.toRadians(camera.xRot());
                    float roll = com.github.mcmodderanchor.simplebedrockmodel.v1.particle.firstperson.FirstPersonParticleSystem.cameraRollRadians();
                    MuzzleParticleManager.renderParticles(hand, poseStack, context, partialTick,
                            pitch, roll, buildCameraRotation(camera, roll));
                });
            }

            // 开启第一人称弹壳和火焰渲染
            MuzzleFlashRender.isSelf = true;
            ShellRender.isSelf = true;
            // 如果正在打开改装界面，则取消手臂渲染
            boolean renderHand = gunModel.getRenderHand();
            if (RefitTransform.getOpeningProgress() != 0) {
                gunModel.setRenderHand(false);
            }
            // 调用枪械模型渲染
            RenderType renderType = display.enablesTransparency()
                    ? RenderTypes.entityTranslucent(display.getModelTexture())
                    : RenderTypes.entityCutout(display.getModelTexture());
            // M136：开镜时枪体改走「镜孔挖空」类型。这里是第一人称枪体真正提交的地方
            // （{@code AnimateGeoItemRenderer#getRenderType} 只覆盖另一条渲染路径），
            // 落在镜孔圆内的几何被逐像素丢弃后，剩下的目镜板就是原版那圈黑边环。
            if (!display.enablesTransparency() && FirstPersonRenderEvent.isScopeHoleActive(stack)) {
                renderType = ScopeClipRenderTypes.clipped(display.getModelTexture());
            }
            int modelLight = MuzzleParticleManager.getFirstPersonModelLight(stack, light);
            gunModel.submit(poseStack, stack, ctx, renderType, modelLight, OverlayTexture.NO_OVERLAY, collector);
            // 缓存枪口位置，为第一人称曳光弹渲染作准备
            cacheMuzzlePosition(poseStack, gunModel);
            // 创建并绑定第一人称枪口 snowstorm 粒子（火光/烟雾）

            // M70：此处不再清动画数据（原因见本方法开头的说明）。
            // dev 对照开关：置 tacz.dev.legacyCleanup 时复现迁移前的错误时序，用于同机位取证。
            poseStack.popPose();
            if (Boolean.getBoolean("tacz.dev.legacyCleanup")) {
                gunModel.cleanAnimationTransform();
            }
            if (legacyFpFlags) {
                // legacy：迁移前的「提交末尾立刻复位」，用于同场景 A/B 取证。
                gunModel.setRenderHand(renderHand);
                MuzzleFlashRender.isSelf = false;
                ShellRender.isSelf = false;
            } else {
                // M73：把手部开关的归还推迟到下一次第一人称渲染的入口 —— 本帧的骨骼遍历
                // （LeftHandRender 会读 getRenderHand）还没发生，现在恢复等于没关。
                PENDING_RENDER_HAND_MODEL = gunModel;
                PENDING_RENDER_HAND_VALUE = renderHand;
            }
        });
    }
    /**
     * 第一人称粒子由本渲染器在枪体渲染的模板窗口内自行渲染（让粒子被镜内剔除）。
     * M76 已把这套机制挂回：{@code gunModel.setParticleWindowRenderer(...)} 在提交期
     * 直接向本帧收集器提交粒子几何，不走 1.21.1 的 delegateRender（那会晚一帧）。
     */
    public boolean renderParticlesInModelWindow() {
        return true;
    }

    /** Minecraft 视图矩阵顺序：pitch → yaw+180 → roll，供 billboard 的朝向模式使用。 */
    private static Matrix4f buildCameraRotation(Camera camera, float rollRadians) {
        return new Matrix4f()
                .rotationX((float) Math.toRadians(camera.xRot()))
                .rotateY((float) Math.toRadians(camera.yRot() + 180f))
                .rotateZ(rollRadians);
    }

    private static void cacheMuzzlePosition(PoseStack poseStack, BedrockGunModel gunModel) {
        if (gunModel.getMuzzleFlashPosPath() != null) {
            // 计算出枪口相对于摄像机中心的坐标
            poseStack.pushPose();
            for (BedrockPart bedrockPart : gunModel.getMuzzleFlashPosPath()) {
                bedrockPart.translateAndRotateAndScale(poseStack);
            }
            double itemRenderFov = CameraSetupEvent.ITEM_MODEL_FOV_DYNAMICS.get();
            double levelRenderFov = CameraSetupEvent.WORLD_FOV_DYNAMICS.get();
            // PoseStack 包含相机逆旋转；先合并 shader 的 ModelView，再按视图轴补偿 FOV。
            muzzleRenderOffset.set(FirstPersonRenderMath.muzzleOffset(
                    RenderSystem.getModelViewMatrixCopy(), poseStack.last().pose(), itemRenderFov, levelRenderFov));
            poseStack.popPose();
        }
    }

    /**
     * SBM 第一人称粒子系统在渲染枪体前调用：捕获当前 pass 的基准矩阵，供粒子绑定变换使用。
     */
    public void updateParticleEmitterTransforms(
            com.github.mcmodderanchor.simplebedrockmodel.v1.particle.firstperson.FirstPersonParticleSystem system,
            PoseStack poseStack, InteractionHand hand) {
        MuzzleParticleManager.captureBasePose(hand, poseStack.last().pose());
    }

    /** M88 dev：wrapper 内部分支计数（父类探针看不到这里）。 */
    public static int devWrapperCalls;
    public static int devWrapperTpModel;
    public static int devWrapperTpSlotTex;
    public static int devWrapperDisplayMissing;
    public static String devLastTpScale = "";
    private static final java.util.concurrent.atomic.AtomicBoolean devLiftLogged =
            new java.util.concurrent.atomic.AtomicBoolean();
    private static final java.util.concurrent.atomic.AtomicBoolean devModelLogged =
            new java.util.concurrent.atomic.AtomicBoolean();

    @Override
    public void renderByItem(@Nonnull ItemStack stack, @Nonnull ItemDisplayContext transformType, @Nonnull PoseStack poseStack, @Nonnull SubmitNodeCollector collector,
                             int pPackedLight, int pPackedOverlay) {
        if (!(stack.getItem() instanceof IGun)) {
            return;
        }
        boolean diag = Boolean.getBoolean("tacz.dev.inputDiag");
        if (diag) {
            devWrapperCalls++;
        }
        poseStack.pushPose();

        TimelessAPI.getGunDisplay(stack).ifPresentOrElse(gunIndex -> {
            // 第一人称就不渲染了，交给别的地方
            if (transformType == FIRST_PERSON_LEFT_HAND || transformType == FIRST_PERSON_RIGHT_HAND) {
                return;
            }
            // 第三人称副手也不渲染了
            if (transformType == THIRD_PERSON_LEFT_HAND) {
                return;
            }
            // GUI 特殊渲染
            if (transformType == GUI) {
                renderSlotTexture(poseStack, collector, pPackedLight, pPackedOverlay, gunIndex.getSlotTexture());
                return;
            }

            // M56：SBM v2 静态网格（VBO）路径在 26.3 尚不可用（见交接文档），一律走普通模型提交。
            boolean outsideHighPolyDistance = !RenderDistance.inRenderHighPolyModelDistance(poseStack);
            BedrockGunModel gunModel;
            Identifier gunTexture;
            Pair<BedrockGunModel, Identifier> lodModel = gunIndex.getLodModel();
            boolean useLod = lodModel != null && outsideHighPolyDistance
                    && !Boolean.getBoolean("tacz.dev.tpNoLod");
            // M93: 第三人称手持枪必须用高模 —— 动画状态机只绑定高模（GunDisplayInstance#checkAnimation
            // 里 createControllerFromBedrock(..., gunModel)），LOD 模型是独立 bake 的、且骨骼名完全不同
            // （高模 root/camera/bolt vs LOD base/Barrels/Bolt），没有任何动画控制器绑定其上。
            // 26.3 把第三人称手持渲染改成世界坐标 poseStack，距离判定恒为 LOD（配置默认 0 = 总是 LOD），
            // 导致第三人称开火/换弹动画全部丢失。对 THIRD_PERSON context 强制高模以恢复动画。
            boolean thirdPersonHand = transformType == THIRD_PERSON_RIGHT_HAND
                    || transformType == THIRD_PERSON_LEFT_HAND;
            if (thirdPersonHand && useLod) {
                useLod = false;
            }
            if (!useLod) {
                gunModel = gunIndex.getGunModel();
                gunTexture = gunIndex.getModelTexture();
            } else {
                gunModel = lodModel.getLeft();
                gunTexture = lodModel.getRight();
            }
            if (gunModel == null) {
                if (diag && transformType == THIRD_PERSON_RIGHT_HAND) {
                    devWrapperTpSlotTex++;
                }
                renderSlotTexture(poseStack, collector, pPackedLight, pPackedOverlay, gunIndex.getSlotTexture());
                return;
            }
            if (Boolean.getBoolean("tacz.dev.tpGunSkip")
                    && (transformType == THIRD_PERSON_RIGHT_HAND || transformType == THIRD_PERSON_LEFT_HAND)) {
                // M88 dev-only：同机位 A/B 时整体跳过第三人称枪体提交。
                // 注意这里在 lambda 内，pop 由外层统一执行，不能再 pop 一次。
                return;
            }
            GunItemTransforms.apply(transformType, gunIndex.getTransform().getScale(), gunModel, poseStack);
            if (transformType == THIRD_PERSON_RIGHT_HAND || transformType == THIRD_PERSON_LEFT_HAND) {
                // M88 dev-only：偏移标定 + 可选放大，用来把枪挪回手里。
                String off = System.getProperty("tacz.dev.tpGunOffset");
                if (off != null) {
                    String[] p3 = off.split(",");
                    if (p3.length == 3) {
                        try {
                            poseStack.translate(Float.parseFloat(p3[0].trim()),
                                    Float.parseFloat(p3[1].trim()), Float.parseFloat(p3[2].trim()));
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
                String boost = System.getProperty("tacz.dev.tpGunBoost");
                if (boost != null) {
                    try {
                        float f = Float.parseFloat(boost);
                        poseStack.scale(f, f, f);
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            // M90 dev-only：在**同一个收集器、同一个位姿、同一个 RenderType** 下提交一个已知立方体。
            // 它出现 = 通道正常、问题在模型顶点；它不出现 = 这个 pass 不为该收集器产生像素。
            if (Boolean.getBoolean("tacz.dev.tpGunCube")
                    && (transformType == THIRD_PERSON_RIGHT_HAND || transformType == THIRD_PERSON_LEFT_HAND)) {
                RenderType cubeType = RenderTypes.debugFilledBox();
                collector.submitCustomGeometry(poseStack, cubeType, (pose1, consumer) -> {
                    org.joml.Matrix4f m = pose1.pose();
                    float h = 0.5F;
                    // 六个面，品红，全亮
                    quad(consumer, m, -h, -h, h, h, -h);   // -Z
                    quad(consumer, m, -h, -h, h, h, h);    // +Z
                    quadX(consumer, m, -h, -h, h, h, -h);  // -X
                    quadX(consumer, m, -h, -h, h, h, h);   // +X
                    quadY(consumer, m, -h, -h, h, h, -h);  // -Y
                    quadY(consumer, m, -h, -h, h, h, h);   // +Y
                });
            }

            // 渲染枪械模型
            float alpha = ItemPreviewRenderContext.alpha();
            RenderType renderType = ItemPreviewRenderContext.isPreview() ? RenderTypes.entityTranslucent(gunTexture) : RenderTypes.entityCutout(gunTexture);
            if (Boolean.getBoolean("tacz.dev.tpGunSolid")
                    && (transformType == THIRD_PERSON_RIGHT_HAND || transformType == THIRD_PERSON_LEFT_HAND)) {
                // M91 dev-only：不做 alpha 测试的实体类型 —— 若此时能看到枪的轮廓，
                // 说明顶点/位姿都对，问题纯粹是 UV 采样到了 alpha=0 的贴图区域。
                renderType = RenderTypes.entitySolid(gunTexture);
            }
            if (Boolean.getBoolean("tacz.dev.tpGunCutoutCull")
                    && (transformType == THIRD_PERSON_RIGHT_HAND || transformType == THIRD_PERSON_LEFT_HAND)) {
                // M92 dev-only：entityCutoutCull 与 entityCutout 的唯一差别是
                // **没有 PER_FACE_LIGHTING define**（两者都有 ALPHA_CUTOUT=0.1）。
                // 若这档可见而默认 cutout 不可见 → 根因是逐面光照把顶点色算黑；
                // 若这档也不可见 → 根因是 alpha 测试丢弃。
                renderType = RenderTypes.entityCutoutCull(gunTexture);
            }
            if (Boolean.getBoolean("tacz.dev.tpGunTranslucent")
                    && (transformType == THIRD_PERSON_RIGHT_HAND || transformType == THIRD_PERSON_LEFT_HAND)) {
                // M92 dev-only：entityTranslucent 不做 alpha 丢弃，但保留贴图与光照，
                // 用来区分「alpha 测试」与「管线/sampler 绑定」。
                renderType = RenderTypes.entityTranslucent(gunTexture);
            }
            if (Boolean.getBoolean("tacz.dev.tpGunRt")
                    && (transformType == THIRD_PERSON_RIGHT_HAND || transformType == THIRD_PERSON_LEFT_HAND)) {
                // M90 dev-only：把第三人称枪体的 RenderType 换成必定可见的无贴图类型。
                renderType = RenderTypes.debugFilledBox();
            }
            
            if (diag && transformType == THIRD_PERSON_RIGHT_HAND) {
                devWrapperTpModel++;
                devLastTpScale = String.valueOf(gunIndex.getTransform().getScale());
            }
            if (Boolean.getBoolean("tacz.dev.inputDiag") && transformType == THIRD_PERSON_RIGHT_HAND
                    && devModelLogged.compareAndSet(false, true)) {
                com.tacz.guns.GunMod.LOGGER.info("[M90] tp model: lod={}, {}, tex={}",
                        useLod, gunModel.devModelStats(), gunTexture);
            }
            if (Boolean.getBoolean("tacz.dev.tpGunLift") && transformType == THIRD_PERSON_RIGHT_HAND
                    && System.getProperty("tacz.dev.tpGunOffset") != null
                    && devLiftLogged.compareAndSet(false, true)) {
                org.joml.Vector3f p0 = poseStack.last().pose().getTranslation(new org.joml.Vector3f());
                com.tacz.guns.GunMod.LOGGER.info("[M89] lift applied? final pose=({},{},{})", p0.x, p0.y, p0.z);
            }
            // M89 dev-only：把第三人称枪体染成品红，任何品红像素就一定是这把枪。
            boolean tpDebugTint = Boolean.getBoolean("tacz.dev.tpGunTint")
                    && (transformType == THIRD_PERSON_RIGHT_HAND || transformType == THIRD_PERSON_LEFT_HAND);
            if (tpDebugTint) {
                gunModel.submit(poseStack, stack, transformType, renderType, pPackedLight, pPackedOverlay,
                        1.0F, 0.0F, 1.0F, alpha, collector);
            } else {
                gunModel.submit(poseStack, stack, transformType, renderType, pPackedLight, pPackedOverlay,
                        1.0F, 1.0F, 1.0F, alpha, collector);
            }

            // 第三人称持枪渲染：捕获枪口世界坐标，触发第三人称枪口粒子
            if (transformType == THIRD_PERSON_RIGHT_HAND) {
                captureThirdPersonMuzzle(poseStack, gunModel);
            }
        }, () -> {
            // 没有这个 gunID，渲染个错误材质提醒别人
            if (diag) {
                devWrapperDisplayMissing++;
            }
            renderSlotTexture(poseStack, collector, pPackedLight, pPackedOverlay, MissingTextureAtlasSprite.getLocation());
        });

        poseStack.popPose();
    }

    // 捕获实际的世界位置
    /** M90 dev：品红立方体（-Z/+Z 面）。 */
    private static void quad(com.mojang.blaze3d.vertex.VertexConsumer consumer, org.joml.Matrix4f m,
                             float x0, float y0, float x1, float y1, float z) {
        consumer.addVertex(m, x0, y0, z).setColor(255, 0, 255, 255);
        consumer.addVertex(m, x0, y1, z).setColor(255, 0, 255, 255);
        consumer.addVertex(m, x1, y1, z).setColor(255, 0, 255, 255);
        consumer.addVertex(m, x1, y0, z).setColor(255, 0, 255, 255);
    }

    /** M90 dev：品红立方体（±X 面）。 */
    private static void quadX(com.mojang.blaze3d.vertex.VertexConsumer consumer, org.joml.Matrix4f m,
                              float y0, float z0, float y1, float z1, float x) {
        consumer.addVertex(m, x, y0, z0).setColor(255, 0, 255, 255);
        consumer.addVertex(m, x, y0, z1).setColor(255, 0, 255, 255);
        consumer.addVertex(m, x, y1, z1).setColor(255, 0, 255, 255);
        consumer.addVertex(m, x, y1, z0).setColor(255, 0, 255, 255);
    }

    /** M90 dev：品红立方体（±Y 面）。 */
    private static void quadY(com.mojang.blaze3d.vertex.VertexConsumer consumer, org.joml.Matrix4f m,
                              float x0, float z0, float x1, float z1, float y) {
        consumer.addVertex(m, x0, y, z0).setColor(255, 0, 255, 255);
        consumer.addVertex(m, x1, y, z0).setColor(255, 0, 255, 255);
        consumer.addVertex(m, x1, y, z1).setColor(255, 0, 255, 255);
        consumer.addVertex(m, x0, y, z1).setColor(255, 0, 255, 255);
    }

    public static void captureThirdPersonMuzzle(PoseStack poseStack, BedrockGunModel gunModel) {
        if (currentEntity == null) return;
        List<BedrockPart> muzzlePath = gunModel.getMuzzleFlashPosPath();
        if (muzzlePath == null) return;
        poseStack.pushPose();
        for (BedrockPart part : muzzlePath) {
            part.translateAndRotateAndScale(poseStack);
        }
        captureThirdPersonMuzzle(poseStack.last().pose());
        poseStack.popPose();
    }

    public static void captureThirdPersonMuzzle(Matrix4f pose) {
        if (currentEntity == null) return;

        Camera camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Vec3 camPos = camera.position();

        // 实体物品的 PoseStack 已是世界朝向，相机旋转由全局 ModelView 处理。
        Matrix4f muzzleWorld = ParticleRenderMath.worldPose(pose, camPos.x, camPos.y, camPos.z);
        onMuzzleRendered(currentEntity, muzzleWorld);
    }

    /** M70 dev：把骨骼的静态位姿与动画分量打成一行，用于判断动画是否真的写入模型。 */
    private static String describePart(BedrockPart part) {
        if (part == null) {
            return "null";
        }
        return String.format("xyz=(%.2f,%.2f,%.2f) rot=(%.3f,%.3f,%.3f) off=(%.3f,%.3f,%.3f) q=%s",
                part.x, part.y, part.z, part.xRot, part.yRot, part.zRot,
                part.offsetX, part.offsetY, part.offsetZ, part.additionalQuaternion);
    }

    private static void renderSlotTexture(PoseStack poseStack, SubmitNodeCollector collector, int packedLight, int packedOverlay, Identifier texture) {
        poseStack.translate(0.5, 1.5, 0.5);
        poseStack.rotate(Axis.ZN.rotationDegrees(180));
        ItemSlotGeometry.submitGuiSlot(collector, poseStack, RenderTypes.entityTranslucent(texture),
                packedLight, packedOverlay, SLOT_GUN_MODEL, ItemPreviewRenderContext.alpha());
    }

}
