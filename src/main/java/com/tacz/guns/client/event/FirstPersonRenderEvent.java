package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine;
import com.tacz.guns.api.client.other.KeepingItemRenderer;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import com.tacz.guns.client.renderer.item.KeptGunRender;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwingAnimationType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import com.tacz.guns.client.renderer.item.ItemAnimationRendererRegistry;

/**
 * 第一人称枪械渲染入口。
 *
 * <p>M40 之后这段代码一直被注释掉（`getCustomRenderer` 被 26.3 删除后没有替代入口），
 * M56 把渲染器改成提交式、M57 把它接回 {@link RenderHandEvent}：
 * 26.3 的事件已提供 {@code getSubmitNodeCollector()}，正好是
 * {@code AnimateGeoItemRenderer#renderFirstPerson} 需要的参数。
 *
 * <p>注意：本类只接管**主手物品是枪**的情形；其他物品原样交回原版渲染。
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public class FirstPersonRenderEvent {
    private static AnimationStateMachine<?> lastStateMachine = null;
    /** M70 dev：第一人称入口诊断只打一次。 */
    private static boolean m70EntryLogged;

    @SubscribeEvent
    public static void onRenderHand(RenderHandEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return;
        }
        if (event.getHand() == InteractionHand.OFF_HAND) {
            ItemStack stack = KeepingItemRenderer.getRenderer().getCurrentItem();
            if (stack.getItem() instanceof IGun) {
                event.setCanceled(true);
            }
            return;
        }
        // 事件事件给的是被延长渲染修改过后的物品，不是玩家实际手持的
        ItemStack stack = event.getItemStack();

        // 获取 TransformType
        ItemDisplayContext transformType;
        if (event.getHand() == InteractionHand.MAIN_HAND) {
            transformType = ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        } else {
            transformType = ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        }

        // 26.3: getCustomRenderer 已移除，动画状态机入口由 ItemAnimationRendererRegistry 按 Item 提供
        AnimateGeoItemRenderer<?, ?> renderer = ItemAnimationRendererRegistry.get(stack);
        // M70 dev：一次性记录第一人称渲染入口，确认动画状态机的初始化链路是否接通。
        // 只记录「真的拿到枪械渲染器」的那一次；进世界前的 air 手会先触发事件，
        // 若照它打印会误判成第一人称入口没接通。
        if (Boolean.getBoolean("tacz.dev.scopeSelfTest") && renderer != null && !m70EntryLogged) {
            m70EntryLogged = true;
            AnimationStateMachine<?> machine = renderer.getStateMachine(stack);
            GunMod.LOGGER.info("[M70] RenderHandEvent entry: hand={}, item={}, renderer={}, flag={}, "
                            + "needReInit={}, machine={}, initialized={}",
                    event.getHand(), stack.getItem(), renderer.getClass().getSimpleName(),
                    ItemStack.matches(player.getMainHandItem(), stack),
                    renderer.needReInit(stack),
                    machine == null ? "null" : "present",
                    machine == null ? "n/a" : machine.isInitialized());
        }
        if (renderer != null) {
            boolean flag = ItemStack.matches(player.getMainHandItem(), stack);
            // D1-3：同一把枪又回到主手 —— 结束保持窗口，走一次正常的抬枪初始化。
            if (flag && renderer.isDeferredExiting()) {
                renderer.cancelDeferredExit();
            }
            // D1-3：换成了另一把枪，旧枪的切出窗口立即结束（动画不再可见）。
            if (KeptGunRender.isActive() && KeptGunRender.renderer() != renderer) {
                KeptGunRender.finish();
            }
            // 如果旧的状态机已经不再使用且未正常退出，使其静默退出
            AnimationStateMachine<?> machine = renderer.getStateMachine(stack);
            if (machine != lastStateMachine) {
                if (lastStateMachine != null && lastStateMachine.isInitialized()) {
                    lastStateMachine.exit();
                }
                lastStateMachine = machine;
            }
            // 物品处于后台时，阻止状态机初始化
            if (flag && renderer.needReInit(stack)) {
                renderer.tryInit(stack, player, event.getPartialTick());
            }

            // M66: 26.3 的事件在 submitArmWithItem 之前触发，原版手部定位尚未应用，这里补齐。
            HumanoidArm arm = resolveArm(event);
            PoseStack poseStack = event.getPoseStack();
            poseStack.pushPose();
            try {
                applyVanillaItemArmTransform(poseStack, arm, event.getEquipProgress());
                applyVanillaSwing(poseStack, arm, event);
                // M117：补回「手部相机动画」消费点。
                // 1.20.1 里这段由 NeoForge 的 BeforeRenderHandEvent 投送（ItemInHandRenderer
                // 内部），26.3 已无该投送点 —— 本仓只是把订阅留在 CameraSetupEvent 里，
                // 事件永远不会触发。后果有两个，都会实机可见：
                //   ① 第一人称枪体拿不到相机动画的那一份补偿旋转（世界跟着动画转、
                //      枪不转，两者脱节）；
                //   ② `cleanCameraAnimationTransform()` 从此不再被调用，而
                //      `CameraRotateListener` 的 blend 分支走的是
                //      「exp(log(a)+log(b))」= 四元数**相乘**语义，于是每帧都把上一帧的
                //      残留再叠一次 —— 开火后画面相对水平面越来越斜，且永不回正。
                // 放在与 1.20.1 相同的位置（原版手部定位 / 挥击之后、物品渲染之前）。
                if (!Boolean.getBoolean("tacz.dev.noHandCamAnim")) {
                    renderer.applyItemInHandCameraAnimation(
                            new com.tacz.guns.api.client.event.BeforeRenderHandEvent(poseStack), stack, player);
                }
                renderer.renderFirstPerson(player, stack, transformType, poseStack,
                        event.getSubmitNodeCollector(), event.getPackedLight(), event.getPartialTick());
            } finally {
                poseStack.popPose();
            }
            event.setCanceled(true);
            return;
        }

        // D1-3：主手已经不是枪，但上一把枪的切出动画还在窗口内 —— 继续用它的渲染器画完。
        if (KeptGunRender.tick()) {
            AnimateGeoItemRenderer<?, ?> keptRenderer = KeptGunRender.renderer();
            ItemStack keptStack = KeptGunRender.stack();
            if (keptRenderer != null && !keptStack.isEmpty()) {
                renderKept(player, event, keptRenderer, keptStack);
            }
        }
    }

    /** D1-3：渲染保持窗口里的旧枪；动画由 {@code renderFirstPerson} 内部的 stateMachine.update 推进。 */
    private static void renderKept(LocalPlayer player, RenderHandEvent event,
                                   AnimateGeoItemRenderer<?, ?> renderer, ItemStack stack) {
        HumanoidArm arm = resolveArm(event);
        ItemDisplayContext ctx = arm == HumanoidArm.LEFT
                ? ItemDisplayContext.FIRST_PERSON_LEFT_HAND
                : ItemDisplayContext.FIRST_PERSON_RIGHT_HAND;
        PoseStack poseStack = event.getPoseStack();
        poseStack.pushPose();
        try {
            applyVanillaItemArmTransform(poseStack, arm, event.getEquipProgress());
            // M117：与主路径一致，保持「读一次 → 立刻清零」的每帧语义。
            if (!Boolean.getBoolean("tacz.dev.noHandCamAnim")) {
                renderer.applyItemInHandCameraAnimation(
                        new com.tacz.guns.api.client.event.BeforeRenderHandEvent(poseStack), stack, player);
            }
            renderer.renderFirstPerson(player, stack, ctx, poseStack,
                    event.getSubmitNodeCollector(), event.getPackedLight(), event.getPartialTick());
        } finally {
            poseStack.popPose();
        }
        event.setCanceled(true);
    }

    /**
     * M66：补齐原版的第一人称物品定位变换。
     *
     * <p><b>为什么需要</b>：1.21.1 的 {@code RenderHandEvent} 在
     * {@code ItemInHandRenderer#renderArmWithItem} 内部、<b>原版已经做完
     * {@code translate(±0.56, -0.52, -0.72)} 与挥动旋转之后</b>触发，TaCZ 的
     * {@code AnimateGeoItemRenderer#renderFirstPerson} 正是按那个基准写的
     * （它只额外做 {@code translate(0,1.5,0) + rotate(ZP,180)} 与枪包变换）。
     *
     * <p>26.3 把投送点提前到 {@code FirstPersonHandsAndItemsRenderer#submitHandsWithItems}，
     * 即 {@code submitArmWithItem} <b>之前</b>，姿势栈里只有 view 旋转 + bob + 视角 x/y 旋转。
     * 直接沿用旧逻辑会让整把枪（连同 {@code LeftHandRender} 里代理的左臂）停在视点原点
     * 附近、按模型原始尺寸铺开 —— 实机表现为「枪巨大且贴脸、左右各一根柱状物」。
     *
     * <p>这里照抄 26.3 {@code FirstPersonHandsAndItemsRenderer} 的
     * {@code applyItemArmTransform} / {@code swingArm} / {@code applyItemArmAttackTransform}，
     * 只补「非使用中、普通物品」这一条最常用分支；投掷物/弓/盾等使用中动画不在此列
     * （枪械不会走那些 {@code ItemUseAnimation}）。
     */
    private static void applyVanillaItemArmTransform(PoseStack poseStack, HumanoidArm arm, float inverseArmHeight) {
        int invert = arm == HumanoidArm.RIGHT ? 1 : -1;
        poseStack.translate(invert * 0.56F, -0.52F + inverseArmHeight * -0.6F, -0.72F);
    }

    /** 26.3 {@code swingArm} + {@code applyItemArmAttackTransform}，仅 WHACK 挥击类型。 */
    private static void applyVanillaSwing(PoseStack poseStack, HumanoidArm arm, RenderHandEvent event) {
        ArmedEntityRenderState state = event.getPlayerState().avatarRenderState;
        if (state == null || state.currentSwing == null || state.currentSwing.hand() != event.getHand()) {
            return;
        }
        if (state.currentSwing.animation().type() != SwingAnimationType.WHACK) {
            return;
        }
        float attack = event.getSwingProgress();
        int invert = arm == HumanoidArm.RIGHT ? 1 : -1;
        float xSwingPosition = -0.4F * Mth.sin(Mth.sqrt(attack) * (float) Math.PI);
        float ySwingPosition = 0.2F * Mth.sin(Mth.sqrt(attack) * (float) (Math.PI * 2));
        float zSwingPosition = -0.2F * Mth.sin(attack * (float) Math.PI);
        poseStack.translate(invert * xSwingPosition, ySwingPosition, zSwingPosition);
        float ySwingRotation = Mth.sin(attack * attack * (float) Math.PI);
        poseStack.rotateDegrees(Axis.YP, invert * (45.0F + ySwingRotation * -20.0F));
        float xzSwingRotation = Mth.sin(Mth.sqrt(attack) * (float) Math.PI);
        poseStack.rotateDegrees(Axis.ZP, invert * xzSwingRotation * -20.0F);
        poseStack.rotateDegrees(Axis.XP, xzSwingRotation * -80.0F);
        poseStack.rotateDegrees(Axis.YP, invert * -45.0F);
    }

    private static HumanoidArm resolveArm(RenderHandEvent event) {
        ArmedEntityRenderState state = event.getPlayerState().avatarRenderState;
        boolean mainHand = event.getHand() == InteractionHand.MAIN_HAND;
        if (state != null && state.mainArm != null) {
            return mainHand ? state.mainArm : state.mainArm.getOpposite();
        }
        return mainHand ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
    }
}
