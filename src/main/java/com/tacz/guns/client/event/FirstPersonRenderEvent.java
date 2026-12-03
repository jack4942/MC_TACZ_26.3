package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine;
import com.tacz.guns.api.client.other.KeepingItemRenderer;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import com.tacz.guns.client.renderer.item.KeptGunRender;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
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
                if (Boolean.getBoolean("tacz.dev.armDiag")) {
                    logArmPose("PRE ", poseStack, player, event);
                }
                applyVanillaItemArmTransform(poseStack, stack, event.getPartialTick());
                applyVanillaSwing(poseStack, arm, event);
                if (Boolean.getBoolean("tacz.dev.armDiag")) {
                    logArmPose("POST", poseStack, player, event);
                }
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
            applyVanillaItemArmTransform(poseStack, stack, event.getPartialTick());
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

    /** M129 dev：第一人称基准坐标系诊断（`-Dtacz.dev.armDiag=true` 才写入）。 */
    private static int devArmDiagFrames;
    private static boolean devArmDiagGate;

    /**
     * M129 dev：打印进入第一人称渲染时 {@code poseStack} 的平移分量。
     *
     * <p>判据：M129 实测 26.3 的投送点 PRE 恒为 {@code (0,0,0)}，即原版手部偏移
     * 一次都没有施加；26.3 之前照抄的 {@code (0.56,-0.52,-0.72)} 是唯一的一遍，
     * 也是「偏右、偏远、开镜对不上」的全部来源。保留本探针用于回归与微调。
     */
    private static void logArmPose(String tag, PoseStack poseStack, LocalPlayer player, RenderHandEvent event) {
        if (tag.startsWith("PRE")) {
            devArmDiagGate = devArmDiagFrames++ % 10 == 0 && devArmDiagFrames < 500;
        }
        if (!devArmDiagGate) {
            return;
        }
        var m = poseStack.last().pose();
        float aim = com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator.fromLocalPlayer(player)
                .getClientAimingProgress(event.getPartialTick());
        GunMod.LOGGER.info("[M129] armDiag {} f={} t=({},{},{}) equip={} aim={}",
                tag, devArmDiagFrames,
                String.format("%.4f", m.m30()), String.format("%.4f", m.m31()),
                String.format("%.4f", m.m32()),
                String.format("%.4f", event.getEquipProgress()), String.format("%.3f", aim));
    }

    /**
     * M129：第一人称基准定位 —— 只沿视线推远，不做横向 / 纵向偏移。
     *
     * <p><b>1.20.1 与 26.3 的差别</b>：1.21.1 的 {@code RenderHandEvent} 在
     * {@code ItemInHandRenderer#renderArmWithItem} 内部、原版已经做完
     * {@code translate(±0.56, -0.52, -0.72)} 之后才投送；26.3 把投送点提前到
     * {@code submitHandsWithItems}，姿势栈里只有视角旋转 + bob，平移分量为零
     * （实测 PRE {@code t=(0,0,0)}）。
     *
     * <p><b>为什么不能直接照抄那三个数</b>：TaCZ 的枪不走原版「一格小物品」的布局，
     * 它用 {@code idle_view} / {@code iron_view} 定位组自己把模型摆到镜头轴上。
     * 基准里再叠 {@code x=±0.56}、{@code y=-0.52}，等于把整条瞄准轴搬离屏幕中心：
     * 腰射看着「偏右、偏远、偏小」，开镜时机瞄永远对不到准星。实测
     * {@code tacz.dev.armX=0.56} 时 ADS 终点仍在屏幕右下角；{@code x=y=0} 时
     * 机瞄与准星严格重合。
     *
     * <p><b>z（M150 改）</b>：M129 时认为「去掉 z，{@code idle_view} 反相后模型前缘落在
     * {@code z≈0}，枪会顶到镜头」，于是加了 {@code -0.72} 的推远。M150 的同机位实测推翻了这个
     * 权衡：那 0.72 格把整把枪推远到等效 1.75 格，枪体在屏幕上只剩 1/1.7 的大小 ——
     * 这正是「枪体不如 1.20.1 精细」的唯一来源（同一套资产被压进更少的像素）。
     * 改成 {@code z = 0} 后，轮廓面积/包围盒/质心与 1.20.1 的腰射帧在 5% 以内吻合，
     * 且实机没有穿模。真瞄具开镜仍回到 {@code -0.72}，见 {@link #SCOPE_ADS_Z}。
     *
     * <p>三个分量留了系统属性覆盖（{@code tacz.dev.armX/Y/Z}），供后续微调取证。
     */
    private static void applyVanillaItemArmTransform(PoseStack poseStack, ItemStack stack,
                                                    float partialTick) {
        float x = DEV_ARM_X;
        float y = DEV_ARM_Y;
        // M130：真瞄具（isScope）在 ADS 时镜筒前端会落进视野中心，M129 的居中基准
        // 让那个黑色多边形直接挡住前方。1.20.1 靠有序模板段把镜片区域从镜身里挖掉，
        // 26.3 的模板序列自 M121 起默认关闭（打开会产生白色粒子残影），因此这里
        // 对真瞄具恢复原版手部偏移，把镜筒推出视野；机瞄 / 红点镜仍走居中基准。
        //
        // M133：这个偏移原先不分状态地常开，于是「装了瞄准镜的枪」腰射又回到 M129
        // 修掉的偏右下、偏小。改为按开镜进度线性引入：腰射严格居中（与机瞄一致），
        // 满进度时用 {@link #SCOPE_ADS_OFFSET_X} / Y，中间是平滑推移。
        //
        // M135：偏移从 0.56/-0.52 收到 0.28/-0.26。原值把镜筒推到 37.9°，
        // 超过 2.5 倍镜 26.4° 的横向半视场，整把枪必然出画（用户反馈「满进度开镜
        // 枪体完全不在画面里」）；收到 22.6° 后镜筒前端仍落在镜孔圆（±14.4°）之外
        // 不会挡视线，同时枪体与瞄具外壳重新出现在画面右下角。
        //
        // M136：偏移在 M136 归零。M130–M135 这条偏移的本质是「用姿态绕开遮挡」，
        // 代价是镜片合成通道那个屏幕居中的解析圆与真正的目镜错开 —— 官方 1.20.1
        // 开镜截图里，目镜口径是<b>正对屏幕中心</b>的、外面还有一圈黑色边环；
        // 偏移版永远做不出这个结构。M136 改为按原版机制把镜孔内的几何剔除
        // （见 {@code ScopeClipRenderTypes}），中心姿态不再需要偏移，遮挡由剔除解决。
        if (hasRealScope(stack) && !DEV_ARM_X_SET && !DEV_ARM_Y_SET) {
            float aim = scopeAimProgress(partialTick);
            x = SCOPE_ADS_OFFSET_X * aim;
            y = SCOPE_ADS_OFFSET_Y * aim;
        }
        // M150：z 不再是常数。腰射保持 0（M129 的 -0.72 把枪整体推远了一臂，
        // 是「枪体比 1.20.1 小一圈、显得不精细」的唯一来源，见 out/gun-pose-M150.md），
        // 开镜时按进度回到 M136 验收镜孔几何用的 -0.72。
        //
        // M151：这条插值原先只对真瞄具（isScope）生效，机瞄 / 红点镜开镜时仍停在 0 ——
        // 实测裸 m4a1 开镜整把枪填满下半屏、机匣占画面宽度近 1/3，比 M129–M149
        // 一直交到手上的样子大了 1.7 倍。原因在 {@code iron_sight_view} 这类姿态本身
        // 就把模型往镜头方向拉，再叠一个不推远的基准就直接糊脸。开镜推远对所有枪生效，
        // 与「腰射贴 1.20.1、开镜保持 M136 验收位」一致。
        float z = DEV_ARM_Z;
        if (!DEV_ARM_Z_SET) {
            z = Mth.lerp(scopeAimProgress(partialTick), DEV_ARM_Z, SCOPE_ADS_Z);
            if (System.getProperty("tacz.dev.adsArmZ") != null && !adsArmZLogged
                    && scopeAimProgress(partialTick) > 0.99F) {
                adsArmZLogged = true;
                GunMod.LOGGER.info("[M160] adsArmZ probe: z={}", SCOPE_ADS_Z);
            }
        }
        poseStack.translate(x, y, z);
    }

    /**
     * M130 / M133 / M135 / M136：真瞄具在<b>满进度</b>开镜时用的基准偏移。
     *
     * <p>M130 引入它把镜筒前端推出视野（模板序列关闭后镜筒会挡住镜片）；M133 让它随
     * 开镜进度线性引入；M135 把数值收到「镜筒出镜孔、枪体仍在画面内」的窗口。
     *
     * <p><b>M136 起归零。</b>开镜时镜孔内的几何已被逐像素剔除
     * （{@link com.tacz.guns.client.renderer.scope.ScopeClipRenderTypes}），
     * 目镜可以正对屏幕中心，不再需要用姿态把镜筒推开 —— 而且只有居中，
     * 目镜边缘才会与镜片合成通道的解析圆重合，形成原版那圈黑边环。
     *
     * <p>常量与补偿逻辑保留：{@code BedrockAttachmentModel} 提交镜内准星时按同一数值
     * 反向抵消，将来若再次需要偏移，改这里一处即可两处同步。
     */
    public static final float SCOPE_ADS_OFFSET_X = 0.0F;
    public static final float SCOPE_ADS_OFFSET_Y = 0.0F;

    /**
     * M136：本帧是否该执行「镜孔挖空」。
     *
     * <p>条件与镜片合成通道的门禁同源（装了真瞄具 + 正在开镜），但用连续的
     * {@link #scopeAimProgress} 判定而不是 {@code isAim()}：几何剔除是逐像素的，
     * 圆一旦出现就是满口径，用二值门禁会让镜筒在开镜动画第一帧整块消失，
     * 观感上像掉帧。用一个极小的进度阈值，让剔除与镜片合成在同一帧开始。
     */
    public static boolean isScopeHoleActive(ItemStack stack) {
        if (Boolean.getBoolean("tacz.dev.noScopeHole")) {
            return false;
        }
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        return hasRealScope(stack) && scopeAimProgress(1.0F) > 0.02F;
    }

    /**
     * M159：镜内准星是否该画。
     *
     * <p>1.20.1 的 division 是目镜里的几何，会跟着瞄具模型走 —— 换弹动画把镜筒压下去时，
     * 准星跟着离开画面。端口从 M133 起把它钉在屏幕中心（几何放在无穷远 + 反向抵消基准偏移），
     * 于是换弹/收瞄时枪已经在画面下方，红色分划却还悬在正中（实测截图）。
     * 只在开镜进度足够高、且没在换弹时画，等效成 1.20.1 里准星随镜筒退场。
     */
    public static boolean isScopeReticleActive(ItemStack stack) {
        if (!isScopeHoleActive(stack)) {
            return false;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }
        if (com.tacz.guns.api.entity.IGunOperator.fromLivingEntity(player)
                .getSynReloadState().getStateType().isReloading()) {
            return false;
        }
        return scopeAimProgress(1.0F) >= 0.75F;
    }

    /**
     * M141：真瞄具开镜时是否应当隐藏第一人称手臂。
     *
     * <p>手臂由 {@code LeftHandRender#submit} / {@code RightHandRender#submit} 经
     * {@code RenderHelper.renderFirstPersonArm} 提交，用的是<b>原版皮肤 RenderType</b>，
     * 无法换成 {@code gun_clip}。M136 把枪体在镜孔里挖空之后，唯独手臂仍能穿进镜片 ——
     * m1866 的 ADS 姿态下右手直接顶到准星上，实机是一块棕色楔形。
     * 1.20.1 的手臂同样不被模板裁剪；这里按「开镜就看不清手」的语义隐藏，腰射完全不受影响。
     */
    public static boolean hideArmsForScope() {
        if (Boolean.getBoolean("tacz.dev.noScopeHole")) {
            return false;
        }
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }
        return hasRealScope(player.getMainHandItem()) && scopeAimProgress(1.0F) > 0.02F;
    }

    /** 当前开镜进度（0=腰射，1=完全开镜）。供姿态与准星共用，避免两处取值不一致。 */
    public static float scopeAimProgress(float partialTick) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return 0.0F;
        }
        return Mth.clamp(com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
                .fromLocalPlayer(player).getClientAimingProgress(partialTick), 0.0F, 1.0F);
    }

    /** 主手是否装了真瞄具（而非机瞄 / 红点镜）。 */
    public static boolean hasRealScope(ItemStack stack) {
        if (!(stack.getItem() instanceof IGun gun)) {
            return false;
        }
        Identifier scopeId = gun.getAttachmentId(stack, AttachmentType.SCOPE);
        if (scopeId == null) {
            return false;
        }
        return TimelessAPI.getClientAttachmentIndex(scopeId)
                .map(ClientAttachmentIndex::isScope)
                .orElse(false);
    }

    /** M150：第一人称基准偏移。M129 起 z 默认 0（去掉那一臂推远，见 applyVanillaItemArmTransform）。 */
    private static final boolean DEV_ARM_X_SET = System.getProperty("tacz.dev.armX") != null;
    private static final boolean DEV_ARM_Y_SET = System.getProperty("tacz.dev.armY") != null;
    private static final boolean DEV_ARM_Z_SET = System.getProperty("tacz.dev.armZ") != null;
    private static final float DEV_ARM_X = Float.parseFloat(System.getProperty("tacz.dev.armX", "0"));
    private static final float DEV_ARM_Y = Float.parseFloat(System.getProperty("tacz.dev.armY", "0"));
    private static final float DEV_ARM_Z = Float.parseFloat(System.getProperty("tacz.dev.armZ", "0"));

    /**
     * M150：开镜<b>满进度</b>时的推远量，即 M136 验收过的那套几何所在的基准。
     *
     * <p>M136–M143 的 22 台瞄具审计、镜孔剔除与「目镜正对屏幕中心」全部是在
     * 基准 z = -0.72 下验收的：那个距离上目镜板的外径刚好把镜孔解析圆包成一圈
     * 均匀黑边。腰射改为 z = 0 后枪体放大约 1.7 倍，目镜板同样放大，若开镜也跟着
     * 放大，镜孔圆相对变小、黑边环变厚，不同倍镜的口径比例就不再是审计过的那套。
     * 因此按开镜进度把这个推远量线性引回来：腰射 0（枪体大小与 1.20.1 一致），
     * 满进度 -0.72（镜片/目镜几何与 M136 验收一致）。
     *
     * <p>M151 起对<b>所有枪</b>生效，不再只限 {@code isScope}：机瞄 / 红点镜的
     * {@code iron_sight_view} 姿态本就把模型拉向镜头，若开镜也不推远，整把枪会糊到脸上。
     */
    private static final float SCOPE_ADS_Z = Float.parseFloat(
            System.getProperty("tacz.dev.adsArmZ", "-0.72"));

    /**
     * M160 dev：眼距扫描的探针 tag。只在 {@code tacz.dev.adsArmZ} 被覆盖时打一次，
     * 用来把截图和具体 z 值对上，避免「同一批图不知道哪张是哪个值」。
     */
    private static boolean adsArmZLogged;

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
