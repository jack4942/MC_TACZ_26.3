package com.tacz.guns.client.renderer.item;

import com.github.mcmodderanchor.simplebedrockmodel.v1.client.animation.IFPAnimationInstance;
import com.maydaymemory.mae.basic.DummyPose;
import com.maydaymemory.mae.basic.Pose;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.LuaAnimationStateMachine;
import com.tacz.guns.api.client.event.BeforeRenderHandEvent;
import com.tacz.guns.api.item.IAnimationItem;
import com.tacz.guns.client.animation.statemachine.GunAnimationConstant;
import com.tacz.guns.client.animation.statemachine.ItemAnimationStateContext;
import com.tacz.guns.client.event.FirstPersonRenderEvent;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.renderer.scope.ScopeClipRenderTypes;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.util.math.MathUtil;
import com.tacz.guns.util.time.GunTime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.jetbrains.annotations.NotNull;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import javax.annotation.ParametersAreNonnullByDefault;
import java.util.List;

/**
 * 抽象的基岩版动画物品模型BEWLR，包含一些默认实现
 * @param <M> 基岩版模型
 * @param <CTX> 动画状态机上下文
 */
/**
 * 抽象的基岩版动画物品模型渲染器。
 *
 * <p>M56 起不再实现 SBM 1.21.1 的 {@code IFPGeoItemRenderer}：该接口的抽象方法
 * {@code renderFirstPerson(..., MultiBufferSource, ...)} 引用了 26.3 已删除的
 * {@code MultiBufferSource}，任何实现类都会被 javac 判为「未覆盖抽象方法」。
 * 因此第一人称入口改为本类自己声明的 {@code renderFirstPerson(..., SubmitNodeCollector, ...)}，
 * 由 TaCZ 自己的 {@code FirstPersonRenderEvent} 驱动；其余 SBM 钩子方法保留为普通方法，
 * 待 SBM 的 26.3 分支就绪后再挂回接口。
 */
public abstract class AnimateGeoItemRenderer<M extends BedrockAnimatedModel, CTX extends ItemAnimationStateContext> {
    @Nullable
    protected LuaAnimationStateMachine<CTX> stateMachine;
    protected M model;
    public Identifier textureLocation;
    /** D1-3：延迟退出的截止时间（System.nanoTime，0 表示无待退出）。 */
    private long deferredExitAtNanos;

    public void setModel(M model) {
        this.model = model;
    }

    public M getModel(ItemStack stack) {
        return model;
    }

    @Nullable
    public LuaAnimationStateMachine<CTX> getStateMachine(ItemStack stack) {
        return stateMachine;
    }

    public Identifier getTextureLocation(ItemStack stack) {
        return textureLocation;
    }

    public RenderType getRenderType(ItemStack stack) {
        Identifier texture = getTextureLocation(stack);
        // M136：开镜时枪体走「镜孔挖空」类型 —— 落在镜孔圆内的几何整块 discard，
        // 否则枪身与镜筒会把镜片合成通道填上的远景再盖住（那正是 M130 用姿态偏移
        // 绕开的问题）。只有本方法（第一人称路径）会命中这个分支。
        if (FirstPersonRenderEvent.isScopeHoleActive(stack)) {
            return ScopeClipRenderTypes.clipped(texture);
        }
        return RenderTypes.entityCutout(texture);
    }

    public boolean needReInit(ItemStack stack) {
        var stateMachine = getStateMachine(stack);
        if (stateMachine == null) {
            return false;
        }
        return !stateMachine.isInitialized() && stateMachine.getExitingTime() < GunTime.nowMillis();
    }

    public abstract CTX initContext(ItemStack stack, Player player, float partialTick);

    public abstract void updateContext(CTX context, ItemStack stack, Player player, float partialTick);

    /**
     * 计算并返回切出动画的时长，单位ms
     *
     * @return 保持时间
     */
    public long getPutAwayTime(ItemStack stack) {
        return 0;
    }

    /**
     * 尝试初始化状态机并触发切入信号
     */
    public void tryInit(ItemStack stack, Player player, float partialTick) {
        var stateMachine = getStateMachine(stack);
        if (stateMachine == null) {
            return;
        }
        if (stateMachine.isInitialized()) {
            stateMachine.exit();
        }

        stateMachine.setContext(initContext(stack, player, partialTick));
        stateMachine.initialize();

        stateMachine.trigger(GunAnimationConstant.INPUT_DRAW);
    }

    /**
     * 尝试退出状态机并触发切出信号
     */
    public void tryExit(ItemStack stack, long putAwayTime) {
        var stateMachine = getStateMachine(stack);
        if (stateMachine == null) {
            return;
        }
        stateMachine.processContextIfExist(context -> {
            context.setPutAwayTime(putAwayTime / 1000F);
        });
        if (stateMachine.isInitialized()) {
            stateMachine.trigger(GunAnimationConstant.INPUT_PUT_AWAY);
            // D1-3：putAwayTime > 0 时不立刻 exit，交给 KeptGunRender 的窗口继续渲染并推进动画，
            // 截止后由 finishDeferredExit() 真正退出。putAwayTime == 0 保持原语义。
            if (putAwayTime > 0) {
                markDeferredExit(stateMachine, putAwayTime);
                KeptGunRender.keep(this, stack, putAwayTime + 50L);
            } else {
                stateMachine.exit();
                stateMachine.setExitingTime(0L);
            }
        }
    }

    /** D1-3：是否处于「切出动画还在播、状态机尚未 exit」的窗口。 */
    public boolean isDeferredExiting() {
        return this.deferredExitAtNanos != 0L;
    }

    /** D1-3：登记延迟退出截止时间。 */
    protected void markDeferredExit(long putAwayTime) {
        this.deferredExitAtNanos = System.nanoTime() + (putAwayTime + 50L) * 1_000_000L;
    }

    /**
     * D1-3：登记延迟退出截止时间，并**记住要退出的那个状态机**。
     *
     * <p>M128 修正：{@link #finishDeferredExit()} 原先读的是本类的 {@code stateMachine} 字段，
     * 但该字段在枪械子类里从未被赋值 —— {@code GunItemRendererWrapper#getStateMachine(stack)}
     * 是按 {@code GunDisplayInstance} 现查的，字段恒为 {@code null}。于是「延迟退出」整个
     * 变成空操作：
     * <ul>
     *   <li>状态机永远停在 {@code final} 态，主轨上 {@code put_away} 的 runner 处于
     *       {@code PLAY_ONCE_HOLD}，每帧把最后一帧（root 被转了约 140°、下移 7 个单位）
     *       重新写进模型 —— 实机表现就是「切回枪后手上什么都没有」；</li>
     *   <li>{@code needReInit()} 因为状态机仍是 initialized 而恒为 false，抬枪动画
     *       再也不会播放，镜头怎么转枪都不回来。</li>
     * </ul>
     * 因此把状态机在登记窗口时一并存下来，退出时用它。
     */
    protected void markDeferredExit(@Nullable LuaAnimationStateMachine<CTX> machine, long putAwayTime) {
        this.stateMachine = machine;
        markDeferredExit(putAwayTime);
    }

    /** D1-3：窗口到点，真正退出状态机（幂等）。 */
    public void finishDeferredExit() {
        this.deferredExitAtNanos = 0L;
        var stateMachine = this.stateMachine;
        // M128：窗口结束、状态机已退出后不再持有引用，避免换枪后仍拽着旧状态机不放。
        this.stateMachine = null;
        if (stateMachine != null && stateMachine.isInitialized()) {
            stateMachine.exit();
            stateMachine.setExitingTime(0L);
        }
    }

    /** D1-3：同一把枪又回到主手，取消窗口并允许重新播放抬枪。 */
    public void cancelDeferredExit() {
        finishDeferredExit();
        KeptGunRender.clearIf(this);
    }

    /**
     * 尝试触发状态机转移
     *
     * @param input 输入信号
     */
    public void triggerAnimation(ItemStack stack, String input) {
        var stateMachine = getStateMachine(stack);
        if (stateMachine == null) {
            return;
        }
        stateMachine.trigger(input);
    }

    /**
     * 更新状态机但是不进行模型写入，用于播放音效
     */
    public void visualUpdate(ItemStack stack) {
        var stateMachine = getStateMachine(stack);
        if (stateMachine == null) {
            return;
        }
        stateMachine.visualUpdate();
    }

    /**
     * 应用状态机的世界摄像机动画，暂时只用于玩家
     */
    public void applyLevelCameraAnimation(ViewportEvent.ComputeCameraAngles event, ItemStack stack, LocalPlayer player) {
        this.applyLevelCameraAnimation(event, stack, 1);
    }

    public void applyLevelCameraAnimation(ViewportEvent.ComputeCameraAngles event, ItemStack stack, float multiplier) {
        var model = getModel(stack);
        if (model == null) {
            return;
        }
        Quaternionf q = MathUtil.multiplyQuaternion(model.getCameraAnimationObject().rotationQuaternion, multiplier);
        double yaw = Math.asin(2 * (q.w() * q.y() - q.x() * q.z()));
        double pitch = Math.atan2(2 * (q.w() * q.x() + q.y() * q.z()), 1 - 2 * (q.x() * q.x() + q.y() * q.y()));
        double roll = Math.atan2(2 * (q.w() * q.z() + q.x() * q.y()), 1 - 2 * (q.y() * q.y() + q.z() * q.z()));
        yaw = Math.toDegrees(yaw);
        pitch = Math.toDegrees(pitch);
        roll = Math.toDegrees(roll);
        event.setYaw((float) yaw + event.getYaw());
        event.setPitch((float) pitch + event.getPitch());
        event.setRoll((float) roll + event.getRoll());
    }

    /**
     * 应用状态机的手持物品摄像机动画，暂时只用于玩家
     */
    public void applyItemInHandCameraAnimation(BeforeRenderHandEvent event, ItemStack stack, LocalPlayer player) {
        applyItemInHandCameraAnimation(event, stack, 1);
    }

    public void applyItemInHandCameraAnimation(BeforeRenderHandEvent event, ItemStack stack, float multiplier) {
        var model = getModel(stack);
        if (model == null) {
            return;
        }
        Quaternionf quaternion = MathUtil.multiplyQuaternion(model.getCameraAnimationObject().rotationQuaternion, multiplier);
        PoseStack poseStack = event.getPoseStack();
        poseStack.rotate(quaternion);
    }

    /**
     * 执行额外的变换
     */
    public void doExtraTransforms(PoseStack poseStack, M model, ItemStack stack) {
        applyFirstPersonPositioningTransform(poseStack, model, stack);
    }

    /**
     * 渲染第一人称，暂时只用于玩家，入口参见 {@link com.tacz.guns.client.event.FirstPersonRenderEvent}
     */
    /**
     * 第一人称渲染入口。26.3 起 {@code MultiBufferSource} 已删除，改收
     * {@link SubmitNodeCollector}；SBM 1.21.1 的 {@code IFPGeoItemRenderer} 因此无法被真正实现
     * （其抽象方法签名引用已删除的类），故本方法不再是 {@code @Override}。
     * 调用方为 TaCZ 自己的第一人称钩子，见 {@code FirstPersonRenderEvent}。
     */
    public void renderFirstPerson(LocalPlayer player, ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack, SubmitNodeCollector collector,
                                  int light, float partialTick) {
        M model = getModel(stack);
        if (model != null) {
            poseStack.pushPose();
            float xRotOffset = Mth.lerp(partialTick, player.xBobO, player.xBob);
            float yRotOffset = Mth.lerp(partialTick, player.yBobO, player.yBob);
            float xRot = player.getViewXRot(partialTick) - xRotOffset;
            float yRot = player.getViewYRot(partialTick) - yRotOffset;
            poseStack.rotate(Axis.XP.rotationDegrees(xRot * -0.1F));
            poseStack.rotate(Axis.YP.rotationDegrees(yRot * -0.1F));
            BedrockPart rootNode = model.getRootNode();
            if (rootNode != null) {
                xRot = (float) Math.tanh(xRot / 25) * 25;
                yRot = (float) Math.tanh(yRot / 25) * 25;
                rootNode.offsetX += yRot * 0.1F / 16F / 3F;
                rootNode.offsetY += -xRot * 0.1F / 16F / 3F;
                rootNode.additionalQuaternion.mul(Axis.XP.rotationDegrees(xRot * 0.05F));
                rootNode.additionalQuaternion.mul(Axis.YP.rotationDegrees(yRot * 0.05F));
            }

            // 从渲染原点 (0, 24, 0) 移动到模型原点 (0, 0, 0)
            poseStack.translate(0, 1.5f, 0);
            // 基岩版模型是上下颠倒的，需要翻转过来。
            poseStack.rotate(Axis.ZP.rotationDegrees(180f));
            doExtraTransforms(poseStack, model, stack);

            var stateMachine = getStateMachine(stack);
            if (stateMachine != null) {
                stateMachine.processContextIfExist(context -> {
                    updateContext(context, stack, player, partialTick);
                });
                stateMachine.update();
            }

            model.submit(poseStack, ctx, getRenderType(stack), light, OverlayTexture.NO_OVERLAY, collector);

            // 渲染结束后清除动画变换
            model.cleanAnimationTransform();
            poseStack.popPose();
        }
    }

    @ParametersAreNonnullByDefault
    /** M87 dev：第三人称物品渲染探针。 */
    public static int devRenderByItemCalls;
    public static int devRenderByItemNullModel;
    public static String devLastCtx = "";

    public void renderByItem(ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack, SubmitNodeCollector collector,
                             int light, int overlay) {
        if (Boolean.getBoolean("tacz.dev.inputDiag")) {
            devRenderByItemCalls++;
            devLastCtx = String.valueOf(ctx);
        }
        if (ctx.firstPerson()) return;
        M model = getModel(stack);
        if (model == null && Boolean.getBoolean("tacz.dev.inputDiag")) {
            devRenderByItemNullModel++;
        }
        if (model != null) {
            poseStack.pushPose();
            // 从渲染原点 (0, 24, 0) 移动到模型原点 (0, 0, 0)
            poseStack.translate(0.5, 1.5f, 0.5);
            // 基岩版模型是上下颠倒的，需要翻转过来。
            poseStack.rotate(Axis.ZP.rotationDegrees(180f));
            model.submit(poseStack, ctx, RenderTypes.entityCutout(
                    getTextureLocation(stack)
            ), light, overlay, collector);
            poseStack.popPose();
        }
    }

    /**
     * 获取摄像机定位组的反相矩阵
     */
    @Nonnull
    public static Matrix4f getPositioningNodeInverse(List<BedrockPart> nodePath) {
        Matrix4f matrix4f = new Matrix4f();
        matrix4f.identity();
        if (nodePath != null) {
            for (int i = nodePath.size() - 1; i >= 0; i--) {
                BedrockPart part = nodePath.get(i);
                // 计算反向的旋转
                matrix4f.rotate(Axis.XN.rotation(part.xRot));
                matrix4f.rotate(Axis.YN.rotation(part.yRot));
                matrix4f.rotate(Axis.ZN.rotation(part.zRot));
                // 计算反向的位移
                if (part.getParent() != null) {
                    matrix4f.translate(-part.x / 16.0F, -part.y / 16.0F, -part.z / 16.0F);
                } else {
                    matrix4f.translate(-part.x / 16.0F, (1.5F - part.y / 16.0F), -part.z / 16.0F);
                }
            }
        }
        return matrix4f;
    }

    public static void applyFirstPersonPositioningTransform(PoseStack poseStack, BedrockAnimatedModel model, ItemStack stack) {
        Matrix4f transformMatrix = new Matrix4f();
        transformMatrix.identity();
        // 应用瞄准定位
        List<BedrockPart> idleNodePath = model.getIdleSightPath();

        Matrix4f idleViewMatrix = getPositioningNodeInverse(idleNodePath);

        // 应用瞄准变换
        MathUtil.applyMatrixLerp(transformMatrix, idleViewMatrix, transformMatrix, 1);

        // 应用变换到 PoseStack
        poseStack.translate(0, 1.5f, 0);
        // 保持 1.20.1 mulPoseMatrix 只更新位置矩阵的语义。
        poseStack.last().pose().mul(transformMatrix);
        poseStack.translate(0, -1.5f, 0);
    }

    public long getPutAwayDuration(ItemStack stack) {
        return this.getPutAwayTime(stack);
    }

    @Nullable
    public IFPAnimationInstance createAnimationInstance(ItemStack stack, Entity entity) {
        return new IFPAnimationInstance() {
            private boolean drawn = false;
            private ItemStack lastItem = stack;

            @Override
            public ItemStack currentItem() {
                return lastItem;
            }

            @Override
            public Pose getPose() {
                return DummyPose.INSTANCE;
            }

            @Override
            public void tick(float v) {

            }

            @Override
            public @NotNull Quaternionf getCameraRotation() {
                return new Quaternionf();
            }

            @Override
            public void setCameraRotation(@NotNull Quaternionf quaternionf) {

            }

            @Override
            public Pose getCachedPose() {
                return DummyPose.INSTANCE;
            }

            @Override
            public void updateItem(ItemStack itemStack) {
                lastItem = itemStack;
            }

            @Override
            public void triggerDraw() {
                if (drawn) return;
                drawn = true;
                tryInit(lastItem, Minecraft.getInstance().player, 0);
                if (Minecraft.getInstance().player == null) return;
                TimelessAPI.getGunDisplay(lastItem).ifPresent(display -> {
                    SoundPlayManager.stopPlayGunSound();
                    SoundPlayManager.playDrawSound(Minecraft.getInstance().player, display);
                });
            }

            @Override
            public void triggerPutAway() {
                tryExit(lastItem, getPutAwayTime(lastItem));
                if (Minecraft.getInstance().player == null) return;
                TimelessAPI.getGunDisplay(lastItem).ifPresent(display -> {
                    SoundPlayManager.stopPlayGunSound();
                    SoundPlayManager.playPutAwaySound(Minecraft.getInstance().player, display);
                });
            }
        };
    }

    public boolean isSameItem(ItemStack oldStack, ItemStack newStack) {
        if (oldStack.getItem() instanceof IAnimationItem item) {
            return item.isSame(oldStack, newStack);
        }
        return ItemStack.matches(oldStack, newStack);
    }

    public boolean blockOffhandRender() {
        return true;
    }
}
