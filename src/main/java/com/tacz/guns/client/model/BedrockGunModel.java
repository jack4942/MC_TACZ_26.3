package com.tacz.guns.client.model;

import net.minecraft.client.input.InputQuirks;
import com.google.common.collect.Maps;
import com.google.common.collect.Sets;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.AnimationListener;
import com.tacz.guns.api.client.animation.ObjectAnimationChannel;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.tacz.guns.client.model.bedrock.ModelRendererWrapper;
import com.tacz.guns.client.model.functional.*;
import com.tacz.guns.client.model.listener.model.ModelAdditionalMagazineListener;
import com.tacz.guns.client.renderer.scope.ScopePass;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.client.resource.pojo.display.gun.TextShow;
import com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO;
import com.tacz.guns.client.resource.pojo.model.BedrockVersion;
import com.tacz.guns.compat.ar.ARCompat;
import com.tacz.guns.util.RenderHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.lwjgl.opengl.GL11;

import javax.annotation.Nullable;
import java.util.*;
import java.util.function.Predicate;

import static com.tacz.guns.client.model.GunModelConstant.*;

public class BedrockGunModel extends BedrockAnimatedModel {
    private static final String RANGEFINDER_IMPACT_PREDICTION_NODE = "rangefinder_impact_prediction_pos";
    /** M63 dev：每种 display context 只打一次 submit 诊断。 */
    private static final Set<ItemDisplayContext> DEV_SUBMIT_LOGGED = EnumSet.noneOf(ItemDisplayContext.class);
    /** M66 dev：手部骨骼可见性诊断，每种 display context 打一次。 */
    private static final Set<ItemDisplayContext> DEV_HAND_NODES_LOGGED = EnumSet.noneOf(ItemDisplayContext.class);
    /**
     * M120 dev：本次第一人称提交走了哪条分支。
     * <ul>
     *   <li>0 = 本帧还没有第一人称提交；</li>
     *   <li>1 = 走了 {@link com.tacz.guns.client.renderer.scope.ScopePass} 模板序列（枪体被延后到回放）；</li>
     *   <li>2 = 走了普通 {@code super.submit}（直接进本帧收集器）。</li>
     * </ul>
     * 枪体「看得见/看不见」的分水岭就在这两个值上，所以单独留一个只读探针。
     */
    public static int devScopeBranch;

    protected final EnumMap<AttachmentType, List<BedrockPart>> refitAttachmentViewPath = Maps.newEnumMap(AttachmentType.class);
    private final EnumMap<AttachmentType, ItemStack> currentAttachmentItem = Maps.newEnumMap(AttachmentType.class);
    private final Set<String> adapterToRender = Sets.newHashSet();
    private final ArrayList<ShellRender> shellRenderList = new ArrayList<>();
    /** M74：每个抛壳窗节点的骨骼路径，供提交期算位姿用。 */
    private final ArrayList<List<BedrockPart>> shellOriginPaths = new ArrayList<>();
    /**
     * M75：枪口火光不再挂成功能性骨骼。功能性骨骼是在**绘制回调内部**被遍历的，
     * 它的 {@code submit} 再调 {@code delegateRender} 只能把工作推到下一帧（位姿与时间都滞后），
     * 所以改成与抛壳同一条硬规则：提交期用骨骼路径算位姿、当场提交。
     */
    private final MuzzleFlashRender muzzleFlashRender = new MuzzleFlashRender(this);

    // 第一人称机瞄摄像机定位组的路径
    protected @Nullable List<BedrockPart> ironSightPath;
    // 第一人称idle状态摄像机定位组的路径
    protected @Nullable List<BedrockPart> idleSightPath;
    // 第三人称手部物品渲染原点定位组的路径
    protected @Nullable List<BedrockPart> thirdPersonHandOriginPath;
    // 展示框渲染原点定位组的路径
    protected @Nullable List<BedrockPart> fixedOriginPath;
    // 地面实体渲染原点定位组的路径
    protected @Nullable List<BedrockPart> groundOriginPath;
    // 瞄具配件定位组的路径。其他配件不需要存路径，只需要替换渲染。但是瞄具定位组需要用来辅助第一人称瞄准的摄像机定位。
    protected @Nullable List<BedrockPart> scopePosPath;
    // 枪口火焰定位组
    protected @Nullable List<BedrockPart> muzzleFlashPosPath;
    // 根组
    protected @Nullable BedrockPart root;
    // 弹匣定位组
    protected @Nullable BedrockPart magazineNode;
    // 换弹时第二个弹匣定位组
    protected @Nullable BedrockPart additionalMagazineNode;
    protected @Nullable List<BedrockPart> laserBeamPaths;

    private boolean renderHand = true;
    private boolean renderMount;
    private ItemStack currentGunItem;
    private int currentExtendMagLevel = 0;

    public BedrockGunModel(BedrockModelPOJO pojo, BedrockVersion version) {
        super(pojo, version);

        this.magazineNode = Optional.ofNullable(modelMap.get(MAG_NORMAL_NODE)).map(ModelRendererWrapper::getModelRenderer).orElse(null);
        this.additionalMagazineNode = Optional.ofNullable(modelMap.get(MAG_ADDITIONAL_NODE)).map(ModelRendererWrapper::getModelRenderer).orElse(null);

        // M79：手臂改为提交期提交（绘制回调内 delegate 会晚一帧）
        this.setSubmitPhaseRenderer(LEFTHAND_POS_NODE, bedrockPart -> new LeftHandRender(this), bedrockPart -> null);
        this.setSubmitPhaseRenderer(RIGHTHAND_POS_NODE, bedrockPart -> new RightHandRender(this), bedrockPart -> null);
        // 枪口火焰
        // M75：不再注册为功能性骨骼 —— 见 muzzleFlashRender 字段注释（改成提交期提交）。
        // 枪管内的子弹，用于闭膛待机枪械
        this.setFunctionalRenderer(BULLET_IN_BARREL, bedrockPart -> ammoHiddenRender(bedrockPart, iGun -> iGun.hasBulletInBarrel(currentGunItem)));
        // 弹匣内子弹
        this.setFunctionalRenderer(BULLET_IN_MAG, bedrockPart -> ammoHiddenRender(bedrockPart, iGun -> iGun.getCurrentAmmoCount(currentGunItem) > 0));
        // 机枪弹链
        this.setFunctionalRenderer(BULLET_CHAIN, bedrockPart -> ammoHiddenRender(bedrockPart, iGun -> iGun.getCurrentAmmoCount(currentGunItem) > 0));
        // 有通用瞄具时显示，用于放瞄具的导轨（如 AKM 的导轨）
        this.setFunctionalRenderer(MOUNT, bedrockPart -> scopeHiddenRender(bedrockPart, scopeItem -> scopeItem != null && !scopeItem.isEmpty() && renderMount));
        // 无瞄具时可见，通常用于 M4 上
        this.setFunctionalRenderer(CARRY, bedrockPart -> scopeHiddenRender(bedrockPart, scopeItem -> scopeItem == null || scopeItem.isEmpty()));
        // 有瞄具时显示，折叠的机械瞄具
        this.setFunctionalRenderer(SIGHT_FOLDED, bedrockPart -> scopeHiddenRender(bedrockPart, scopeItem -> scopeItem != null && !scopeItem.isEmpty()));
        // 无瞄具时可见，机械瞄具
        this.setFunctionalRenderer(SIGHT, bedrockPart -> scopeHiddenRender(bedrockPart, scopeItem -> scopeItem == null || scopeItem.isEmpty()));
        // 安装一级扩容弹匣时显示
        this.setFunctionalRenderer(MAG_EXTENDED_1, bedrockPart -> extendedMagHiddenRender(bedrockPart, 1));
        // 安装二级扩容弹匣时显示
        this.setFunctionalRenderer(MAG_EXTENDED_2, bedrockPart -> extendedMagHiddenRender(bedrockPart, 2));
        // 安装三级扩容弹匣时显示
        this.setFunctionalRenderer(MAG_EXTENDED_3, bedrockPart -> extendedMagHiddenRender(bedrockPart, 3));
        // 没有安装扩容弹匣时显示
        this.setFunctionalRenderer(MAG_STANDARD, bedrockPart -> extendedMagHiddenRender(bedrockPart, 0));
        // 部分枪械换弹动画播放时，会同时出现两个弹匣，这个就是程序自动渲染另一个弹匣的代码
        this.setFunctionalRenderer(MAG_ADDITIONAL_NODE, this::renderAdditionalMagazine);
        // 默认护木渲染
        this.setFunctionalRenderer(HANDGUARD_DEFAULT_NODE, this::handguardDefaultRender);
        // 战术护木渲染
        this.setFunctionalRenderer(HANDGUARD_TACTICAL_NODE, this::handguardTacticalRender);
        // 缓存其他定位组
        this.cacheOtherPath();
        // 缓存改装 UI 下各个配件的特写视角定位组
        this.cacheRefitAttachmentViewPath();
        // 缓存抛壳窗
        this.cacheShellOriginNodes();
        // 准备各个配件的渲染
        this.allAttachmentRender();
        // 配件转接口渲染
        this.setFunctionalRenderer(ATTACHMENT_ADAPTER_NODE, this::attachmentAdapterNodeRender);
    }

    private void cacheOtherPath() {
        ironSightPath = getPath(modelMap.get(IRON_VIEW_NODE));
        idleSightPath = getPath(modelMap.get(IDLE_VIEW_NODE));
        thirdPersonHandOriginPath = getPath(modelMap.get(THIRD_PERSON_HAND_ORIGIN_NODE));
        fixedOriginPath = getPath(modelMap.get(FIXED_ORIGIN_NODE));
        groundOriginPath = getPath(modelMap.get(GROUND_ORIGIN_NODE));
        muzzleFlashPosPath = getPath(modelMap.get(MUZZLE_FLASH_ORIGIN_NODE));
        scopePosPath = getPath(modelMap.get(AttachmentType.SCOPE.name().toLowerCase() + ATTACHMENT_POS_SUFFIX));
        laserBeamPaths = getPath(modelMap.get("laser_beam"));
        root = Optional.ofNullable(modelMap.get(ROOT_NODE)).map(ModelRendererWrapper::getModelRenderer).orElse(null);
    }

    private void cacheRefitAttachmentViewPath() {
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                refitAttachmentViewPath.put(type, getPath(modelMap.get(REFIT_VIEW_NODE)));
                continue;
            }
            String nodeName = REFIT_VIEW_PREFIX + type.name().toLowerCase() + REFIT_VIEW_SUFFIX;
            refitAttachmentViewPath.put(type, getPath(modelMap.get(nodeName)));
        }
    }

    /**
     * M74：抛壳窗节点不再注册成「功能性骨骼」——功能骨骼是在**绘制回调里**被遍历到的，
     * 那时再提交新节点已经落到别的收集器上了（M74a 实测：提交期 storage 与绘制期 storage
     * 不是同一个实例，弹壳因此画到画外）。改为记录节点的骨骼路径，由
     * {@link #submitShells} 在**提交期**沿路径算出位姿、直接排进当前收集器。
     */
    private void cacheShellOriginNodes() {
        ModelRendererWrapper rendererWrapper = modelMap.get(SHELL_ORIGIN_NODE);
        int i = 1;
        while (rendererWrapper != null) {
            ShellRender shellRender = new ShellRender(this);
            shellRenderList.add(shellRender);
            shellOriginPaths.add(getPath(rendererWrapper));
            rendererWrapper = modelMap.get(SHELL_ORIGIN_NODE_PREFIX + i);
            i++;
        }
    }

    /** 提交期把每个抛壳窗位置的弹壳排进同一个收集器（顺序与骨骼路径一致）。 */
    private void submitShells(PoseStack matrixStack, BedrockRenderContext context) {
        for (int i = 0; i < shellRenderList.size(); i++) {
            List<BedrockPart> path = i < shellOriginPaths.size() ? shellOriginPaths.get(i) : null;
            if (path == null) {
                continue;
            }
            matrixStack.pushPose();
            for (BedrockPart part : path) {
                part.translateAndRotateAndScale(matrixStack);
            }
            shellRenderList.get(i).submit(matrixStack, context);
            matrixStack.popPose();
        }
    }

    @Nullable
    private IFunctionalRenderer attachmentAdapterNodeRender(BedrockPart bedrockPart) {
        for (BedrockPart child : bedrockPart.children) {
            if (child.name == null) {
                child.visible = false;
                continue;
            }
            child.visible = adapterToRender.contains(child.name);
        }
        return null;
    }

    private void allAttachmentRender() {
        for (AttachmentType type : AttachmentType.values()) {
            // 瞄具的渲染需要提前
            if (type == AttachmentType.NONE || type == AttachmentType.SCOPE) {
                continue;
            }
            String positionNodeName = type.name().toLowerCase() + ATTACHMENT_POS_SUFFIX;
            String defaultNodeName = type.name().toLowerCase() + DEFAULT_ATTACHMENT_SUFFIX;
            // M79：配件位骨骼保留「隐藏原节点」的副作用，渲染改到提交期。
            this.setSubmitPhaseRenderer(positionNodeName, bedrockPart -> new AttachmentRender(this, type),
                    bedrockPart -> {
                        bedrockPart.visible = false;
                        return null;
                    });
            this.setFunctionalRenderer(defaultNodeName, bedrockPart -> {
                ItemStack attachmentItem = currentAttachmentItem.get(type);
                if (type == AttachmentType.MUZZLE && checkShowMuzzle(bedrockPart, attachmentItem)) {
                    return null;
                }
                bedrockPart.visible = attachmentItem == null || attachmentItem.isEmpty();
                return null;
            });
        }
    }

    private static boolean checkShowMuzzle(BedrockPart bedrockPart, ItemStack attachmentItem) {
        IAttachment iAttachment = IAttachment.getIAttachmentOrNull(attachmentItem);
        if (iAttachment != null) {
            Identifier attachmentId = iAttachment.getAttachmentId(attachmentItem);
            var attachmentIndex = TimelessAPI.getClientAttachmentIndex(attachmentId);
            if (attachmentIndex.isPresent()) {
                bedrockPart.visible = attachmentIndex.get().isShowMuzzle();
                return true;
            }
        }
        return false;
    }

    @Nullable
    private IFunctionalRenderer handguardTacticalRender(BedrockPart bedrockPart) {
        ItemStack laserItem = currentAttachmentItem.get(AttachmentType.LASER);
        ItemStack gripItem = currentAttachmentItem.get(AttachmentType.GRIP);
        bedrockPart.visible = !laserItem.isEmpty() || !gripItem.isEmpty();
        return null;
    }

    @Nullable
    private IFunctionalRenderer handguardDefaultRender(BedrockPart bedrockPart) {
        ItemStack laserItem = currentAttachmentItem.get(AttachmentType.LASER);
        ItemStack gripItem = currentAttachmentItem.get(AttachmentType.GRIP);
        bedrockPart.visible = laserItem.isEmpty() && gripItem.isEmpty();
        return null;
    }

    @NotNull
    private IFunctionalRenderer renderAdditionalMagazine(BedrockPart bedrockPart) {
        return (poseStack, context) -> {
            if (bedrockPart.visible) {
                context.collector().submitCustomGeometry(poseStack, context.renderType(), (pose, buffer) -> {
                    PoseStack local = BedrockRenderContext.newStack(pose);
                    bedrockPart.compile(local.last(), buffer, context.light(), context.overlay(), 1.0F, 1.0F, 1.0F, 1.0F);
                    for (BedrockPart part : bedrockPart.children) {
                        part.compileTree(local, buffer, context.light(), context.overlay(), 1.0F, 1.0F, 1.0F, 1.0F);
                    }
                    if (magazineNode != null && magazineNode.visible) {
                        magazineNode.compile(local.last(), buffer, context.light(), context.overlay(), 1.0F, 1.0F, 1.0F, 1.0F);
                        for (BedrockPart part : magazineNode.children) {
                            part.compileTree(local, buffer, context.light(), context.overlay(), 1.0F, 1.0F, 1.0F, 1.0F);
                        }
                    }
                });
            }
        };
    }

    /**
     * 添加枪械自定义的文本显示
     *
     * <p>M117：与 1.20.1 对齐 —— 模型里没有这个定位骨骼时<b>不注册</b>。
     * 1.20.1 的 {@code setFunctionalRenderer} 会给缺失的骨骼造一个合成
     * {@code FunctionalBedrockPart} 塞进 {@code modelMap}，但它不是 root 的子节点，
     * 渲染树遍历永远走不到，等于「静默跳过」；26.3 的 {@code submitPhaseRendererList}
     * 是直接遍历注册表的，合成节点会以<b>模型原点</b>（第一人称即视点）为位姿被绘制，
     * 实机表现是屏幕中央飘一行未本地化的 key。
     */
    public void setTextShowList(Map<String, TextShow> textShowList) {
        textShowList.forEach((name, textShow) -> {
            if (!modelMap.containsKey(name)) {
                return;
            }
            this.setSubmitPhaseRenderer(name,
                    bedrockPart -> new TextShowRender(this, textShow, currentGunItem), bedrockPart -> null);
        });
        boolean hasRangefinder = textShowList.values().stream().anyMatch(textShow -> textShow.getRangefinder() != null);
        // M81 dev-only：夹具模式下即使枪模型没有定位骨骼也注册（会创建合成节点）。
        if ((hasRangefinder && modelMap.containsKey(RANGEFINDER_IMPACT_PREDICTION_NODE))
                || Boolean.getBoolean("tacz.dev.rangefinderFixture")) {
            this.setSubmitPhaseRenderer(RANGEFINDER_IMPACT_PREDICTION_NODE,
                    bedrockPart -> new RangefinderImpactPredictionRender(this), bedrockPart -> null);
        }
    }

    public void submit(PoseStack matrixStack, ItemStack gunItem, ItemDisplayContext transformType, RenderType renderType,
                       int light, int overlay, SubmitNodeCollector collector) {
        submit(matrixStack, gunItem, transformType, renderType, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F, collector);
    }

    /**
     * 26.3 的渲染入口。第一人称装镜时，「瞄具写模板值 → 枪体只画在镜筒外」是有序序列，
     * 因此枪体也走 {@link ScopePass#record}；其余情况直接提交。
     */
    public void submit(PoseStack matrixStack, ItemStack gunItem, ItemDisplayContext transformType, RenderType renderType,
                       int light, int overlay, float red, float green, float blue, float alpha,
                       SubmitNodeCollector collector) {
        IGun iGun = IGun.getIGunOrNull(gunItem);
        if (iGun == null) {
            return;
        }
        currentGunItem = gunItem;
        currentExtendMagLevel = 0;
        adapterToRender.clear();
        // 更新配件物品的缓存，以供渲染使用
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) {
                continue;
            }
            ItemStack attachmentItem = iGun.getAttachment(Minecraft.getInstance().level.registryAccess(), gunItem, type);
            if (attachmentItem.isEmpty()) {
                attachmentItem = iGun.getBuiltinAttachment(gunItem, type);
            }
            currentAttachmentItem.put(type, attachmentItem);
            IAttachment attachment = IAttachment.getIAttachmentOrNull(attachmentItem);
            if (attachment != null) {
                TimelessAPI.getClientAttachmentIndex(attachment.getAttachmentId(attachmentItem)).ifPresent(index -> {
                    // 读取扩容等级，为扩容弹匣渲染做准备
                    if (type == AttachmentType.EXTENDED_MAG) {
                        currentExtendMagLevel = index.getData().getExtendedMagLevel();
                    }
                    // 读取瞄具 Mount 的渲染需求
                    if (type == AttachmentType.SCOPE) {
                        renderMount = index.isShowMount();
                    }
                    // 添加需要渲染的转接口
                    if (index.getAdapterNodeName() != null) {
                        adapterToRender.add(index.getAdapterNodeName());
                    }
                });
            }
        }
        if (laserBeamPaths != null) {
            BeamRenderer.renderLaserBeam(gunItem, matrixStack, transformType, laserBeamPaths, collector);
        }

        // 镜子要先渲染，写入模板值；随后枪体只画在镜筒之外
        ItemStack scopeItem = currentAttachmentItem.get(AttachmentType.SCOPE);
        boolean hasScope = scopeItem != null && !scopeItem.isEmpty();
        // M66：模型自带一对「手臂组」（lefthand_pos / righthand_pos，各是一个 3×12×4
        // 的手形立方体，采样枪纹理左上角的皮肤区；mk14 等枪包那块是纯黑，于是表现为
        // 两条黑柱）。1.20.1 把这两个节点注册成 setFunctionalRenderer，几何被
        // LeftHandRender / RightHandRender 整体替换，所以本体永远不画；手臂完全由
        // 那两个 functional renderer 用玩家皮肤渲染。
        // 端口 26.3 因两阶段渲染改成 setSubmitPhaseRenderer，绘制期占位返回 null，
        // FunctionalBedrockPart 在 visible=true 时会回退画本体几何 —— 于是第三人称、
        // 改装界面这些「不画真手」的视角把黑色手形立方体露了出来（用户报的「两只黑手」）。
        // M154：所有视角强制不可见，精确等价于 1.20.1 的几何被替换；真手臂仍由
        // submit-phase 的 LeftHandRender / RightHandRender 画，可见性不影响它们。
        setNodeVisible(LEFTHAND_POS_NODE, false);
        setNodeVisible(RIGHTHAND_POS_NODE, false);
        if (Boolean.getBoolean("tacz.dev.scopeSelfTest") && DEV_HAND_NODES_LOGGED.add(transformType)) {
            java.util.List<String> handNodes = new java.util.ArrayList<>();
            for (String key : modelMap.keySet()) {
                if (key.toLowerCase(java.util.Locale.ROOT).contains("hand")) {
                    ModelRendererWrapper wrapper = modelMap.get(key);
                    handNodes.add(key + "(visible=" + (wrapper == null ? "?" : wrapper.getModelRenderer().visible)
                            + ",cubes=" + (wrapper == null ? "?" : wrapper.getModelRenderer().cubes.size()) + ")");
                }
            }
            com.tacz.guns.GunMod.LOGGER.info("[M66] hand nodes @{}: bakedHandsHidden=true, {}", transformType,
                    handNodes);
        }
        // M63 dev：定位 ScopePass.record 的三个前置条件（每种 display context 各打一次）。
        if (Boolean.getBoolean("tacz.dev.scopeSelfTest") && DEV_SUBMIT_LOGGED.add(transformType)) {
            com.tacz.guns.GunMod.LOGGER.info("[M63] gun submit: transform={}, scopeItem={}, hasScope={}, scopePosPath={}",
                    transformType, scopeItem, hasScope, scopePosPath != null);
        }
        // M121：模板序列只有在「瞄具自己会写模板值」时才有意义。
        // {@code BedrockAttachmentModel#submit} 只在 {@code isScope} / {@code isSight} 时
        // 记录 ocular_write / mask / division 段；否则本帧根本没有人往模板缓冲里写值。
        // 旧条件只看「有瞄具 + 有 scope_pos 骨骼」，于是普通瞄具也会把枪体塞进
        // `stencil EQUAL 0` 的 body 段 —— 模板缓冲里残留的是**上一帧**（甚至上一次开镜）的
        // 镜片区域，镜头一动，枪体就只在零星像素上被画出来：实机表现为「只剩轮廓线条、
        // 而且闪烁」。1.20.1 有 `RenderSystem.clearStencil(0)` 每帧清空，26.3 的移植没有。
        boolean scopeRecordsStencil = false;
        if (hasScope) {
            IAttachment scopeAttachment = IAttachment.getIAttachmentOrNull(scopeItem);
            if (scopeAttachment != null) {
                scopeRecordsStencil = TimelessAPI
                        .getClientAttachmentIndex(scopeAttachment.getAttachmentId(scopeItem))
                        .map(index -> index.isScope() || index.isSight())
                        .orElse(false);
            }
        }
        // M121：**默认不走**模板裁剪的枪体段。
        //
        // 1.20.1 的写法是「开模板测试 → 画枪体 → `clearStencil(0)` + `glClear(GL_STENCIL_BUFFER_BIT)`」，
        // 每帧把模板缓冲清干净。26.3 的 renderpearl API 没有提供 stencil 清除入口
        // （`CommandEncoder` 只有 `clearColorTexture` / `clearDepthTexture`，
        // `RenderPassDescriptor` 的 depth attachment 只能给 `OptionalDouble` 深度值），
        // 而 `ScopeStencilTarget` 是跨帧复用的持久附件 —— 于是模板里残留的是**上一帧**的
        // 镜片区域。镜头一动，`body` 段（`stencil EQUAL 0`）就只在零星像素上通过，
        // 实机表现正是「枪只剩闪烁的轮廓线条」。已用 dev 探针取证：静止时枪体完整，
        // 连按 12 帧转头后枪体碎成轮廓线。
        //
        // 所以：只有在显式开启 `-Dtacz.scopeStencilBody=true` 时才走模板序列，
        // 其余情况枪体按普通路径提交（镜片内的枪体不再被裁掉，属于可接受的视觉退化）。
        // 等 26.3 侧拿到可用的 stencil 清除手段后，再把这里的开关默认值翻回来。
        boolean scopeStencilBody = Boolean.getBoolean("tacz.scopeStencilBody");
        if (scopeStencilBody && hasScope && scopeRecordsStencil && scopePosPath != null
                && transformType.firstPerson()) {
            devScopeBranch = 1;
            matrixStack.pushPose();
            for (BedrockPart bedrockPart : scopePosPath) {
                bedrockPart.translateAndRotateAndScale(matrixStack);
            }
            AttachmentRender.renderAttachment(scopeItem, currentGunItem, AttachmentType.SCOPE, matrixStack,
                    transformType, light, overlay, collector, this::delegateRender);
            matrixStack.popPose();

            // 枪体作为有序序列的一段：模板值 0 的区域（镜筒外）
            PoseStack.Pose base = matrixStack.last().copy();
            ScopePass.record("gun_body", c -> super.submit(BedrockRenderContext.newStack(base), transformType,
                    renderType, light, overlay, red, green, blue, alpha, c));
            // M74：抛壳不属于模板序列，直接进本帧的收集器（自己的 RenderType，不能塞进 gun_body 的段）
            submitShells(matrixStack, new BedrockRenderContext(transformType, renderType, light, overlay,
                    red, green, blue, alpha, collector));
            submitMuzzleFlash(matrixStack, new BedrockRenderContext(transformType, renderType, light, overlay,
                    red, green, blue, alpha, collector));
        } else {
            if (transformType.firstPerson()) {
                devScopeBranch = 2;
            }
            // M124：1.20.1 在 `super.render` 之前**无条件**先用 `scope_pos` 骨骼画一次瞄具
            // （条件只有 `scopePosPath != null && !attachmentItem.isEmpty()`，不区分人称）。
            // 26.3 移植把这个调用只写进了上面的模板分支，而模板分支又被
            // `-Dtacz.scopeStencilBody` 默认关掉 —— 于是瞄具模型完全没有人提交，
            // 实机表现就是「装了瞄具但枪上光秃秃」。这里按 1.20.1 的原始条件补回来。
            if (hasScope && scopePosPath != null) {
                matrixStack.pushPose();
                for (BedrockPart bedrockPart : scopePosPath) {
                    bedrockPart.translateAndRotateAndScale(matrixStack);
                }
                AttachmentRender.renderAttachment(scopeItem, currentGunItem, AttachmentType.SCOPE, matrixStack,
                        transformType, light, overlay, collector, this::delegateRender);
                matrixStack.popPose();
            }
            submitShells(matrixStack, new BedrockRenderContext(transformType, renderType, light, overlay,
                    red, green, blue, alpha, collector));
            submitMuzzleFlash(matrixStack, new BedrockRenderContext(transformType, renderType, light, overlay,
                    red, green, blue, alpha, collector));
            super.submit(matrixStack, transformType, renderType, light, overlay, red, green, blue, alpha, collector);
        }
    }

    /** M75：提交期把枪口火光排进本帧的收集器（位姿取 {@code muzzle_flash} 骨骼路径）。 */
    private void submitMuzzleFlash(PoseStack matrixStack, BedrockRenderContext context) {
        matrixStack.pushPose();
        if (muzzleFlashPosPath != null) {
            for (BedrockPart part : muzzleFlashPosPath) {
                part.translateAndRotateAndScale(matrixStack);
            }
        }
        muzzleFlashRender.submit(matrixStack, context);
        matrixStack.popPose();
    }

    /** M66：按骨骼名设置可见性；模型里没有该骨骼时静默跳过（不同枪包骨骼不同）。 */
    private void setNodeVisible(String nodeName, boolean visible) {
        ModelRendererWrapper wrapper = modelMap.get(nodeName);
        if (wrapper != null) {
            wrapper.getModelRenderer().visible = visible;
        }
    }

    @Nullable
    private IFunctionalRenderer ammoHiddenRender(BedrockPart bedrockPart, Predicate<IGun> predicate) {
        IGun iGun = IGun.getIGunOrNull(currentGunItem);
        if (iGun != null) {
            bedrockPart.visible = predicate.test(iGun);
        }
        return null;
    }

    @Nullable
    private IFunctionalRenderer scopeHiddenRender(BedrockPart bedrockPart, Predicate<ItemStack> predicate) {
        // 安装瞄具时可见
        ItemStack scopeItem = currentAttachmentItem.get(AttachmentType.SCOPE);
        bedrockPart.visible = predicate.test(scopeItem);
        return null;
    }

    @Nullable
    private IFunctionalRenderer extendedMagHiddenRender(BedrockPart bedrockPart, int level) {
        bedrockPart.visible = currentExtendMagLevel == level;
        return null;
    }

    @Override
    public AnimationListener supplyListeners(String nodeName, ObjectAnimationChannel.ChannelType type) {
        AnimationListener listener = super.supplyListeners(nodeName, type);
        if (listener == null) {
            return null;
        }
        if (nodeName.equals(MAG_ADDITIONAL_NODE)) {
            // 额外弹匣只有当动画中有它的关键帧的时候才渲染
            return new ModelAdditionalMagazineListener(listener, this);
        }
        return listener;
    }

    @Override
    public void cleanAnimationTransform() {
        super.cleanAnimationTransform();
        if (additionalMagazineNode != null) {
            additionalMagazineNode.visible = false;
        }
    }

    public EnumMap<AttachmentType, ItemStack> getCurrentAttachmentItem() {
        return currentAttachmentItem;
    }

    public ItemStack getCurrentGunItem() {
        return currentGunItem;
    }

    @Nullable
    public BedrockPart getAdditionalMagazineNode() {
        return additionalMagazineNode;
    }

    @Nullable
    public List<BedrockPart> getIronSightPath() {
        return ironSightPath;
    }

    @Nullable
    public List<BedrockPart> getIdleSightPath() {
        return idleSightPath;
    }

    @Nullable
    public List<BedrockPart> getThirdPersonHandOriginPath() {
        return thirdPersonHandOriginPath;
    }

    @Nullable
    public List<BedrockPart> getFixedOriginPath() {
        return fixedOriginPath;
    }

    @Nullable
    public List<BedrockPart> getGroundOriginPath() {
        return groundOriginPath;
    }

    @Nullable
    public List<BedrockPart> getMuzzleFlashPosPath() {
        return muzzleFlashPosPath;
    }

    @Nullable
    public List<BedrockPart> getScopePosPath() {
        return scopePosPath;
    }

    @Nullable
    public List<BedrockPart> getRefitAttachmentViewPath(AttachmentType type) {
        return refitAttachmentViewPath.get(type);
    }

    @Nullable
    public ShellRender getShellRender(int index) {
        if (index < 0 || index >= shellRenderList.size()) {
            return null;
        }
        return shellRenderList.get(index);
    }

    @Nullable
    public BedrockPart getRootNode() {
        return root;
    }

    public boolean getRenderHand() {
        return renderHand;
    }

    public void setRenderHand(boolean renderHand) {
        this.renderHand = renderHand;
    }
}
