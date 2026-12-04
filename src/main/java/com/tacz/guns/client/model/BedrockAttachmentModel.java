package com.tacz.guns.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.event.FirstPersonRenderEvent;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.tacz.guns.client.model.bedrock.ModelRendererWrapper;
import com.tacz.guns.client.model.functional.BeamRenderer;
import com.tacz.guns.client.model.functional.RangefinderImpactPredictionRender;
import com.tacz.guns.client.model.functional.TextShowRender;
import com.tacz.guns.client.renderer.scope.ScopeClipRenderTypes;
import com.tacz.guns.client.renderer.scope.ScopeFrameShape;
import com.tacz.guns.client.renderer.scope.ScopeLensComposite;
import com.tacz.guns.client.renderer.scope.ScopePass;
import com.tacz.guns.client.renderer.scope.ScopeRenderTypes;
import com.tacz.guns.client.resource.pojo.display.attachment.ScopeLensConfig;
import com.tacz.guns.client.resource.pojo.display.gun.TextShow;
import com.tacz.guns.client.resource.pojo.model.BedrockModelPOJO;
import com.tacz.guns.client.resource.pojo.model.BedrockVersion;
import com.tacz.guns.client.resource.pojo.model.BonesItem;
import com.tacz.guns.config.ClientConfig;
import com.tacz.guns.config.client.RenderConfig;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class BedrockAttachmentModel extends BedrockAnimatedModel {
    private static final String SCOPE_VIEW_NODE = "scope_view";
    private static final String SCOPE_BODY_NODE = "scope_body";
    private static final String OCULAR_RING_NODE = "ocular_ring";
    private static final String DIVISION_NODE = "division";
    private static final String OCULAR_NODE = "ocular";
    private static final String OCULAR_SIGHT_NODE = "ocular_sight";
    private static final String OCULAR_SCOPE_NODE = "ocular_scope";
    /** M161（上游 4a038593b）： ocular 膨胀用的同一条骨骼匹配规则。 */
    private static final Pattern OCULAR_PATTERN = Pattern.compile(
            "^(" + OCULAR_NODE + "|" + OCULAR_SIGHT_NODE + "|" + OCULAR_SCOPE_NODE + ")(_(\\d+))?$");
    private static final String RANGEFINDER_IMPACT_PREDICTION_NODE = "rangefinder_impact_prediction_pos";
    private static final Pattern LASER_BEAM_PATTERN = Pattern.compile("^laser_beam(_(\\d+))?$");

    protected List<List<BedrockPart>> scopeViewPaths;
    protected @Nullable List<BedrockPart> scopeBodyPath;
    protected @Nullable List<BedrockPart> ocularRingPath;
    protected List<List<BedrockPart>> ocularNodePaths;
    protected List<Boolean> isScopeOcular;
    protected List<List<BedrockPart>> divisionNodePaths;
    /**
     * M134：照明分划（准星本体）的骨骼路径，可能不止一条。
     *
     * <p>瞄准镜的 {@code division} 除了准星还挂着「镜外遮黑」大板（ACOG 是四块 100×100
     * 的星形板，C79 外壳里也有同类的板），1.20.1 全靠模板把它们裁在目镜之外。模板序列
     * 关闭后整棵提交会糊满屏幕，所以只画照明分划那一节。
     *
     * <p>各枪包的命名并不统一：{@code division_illuminated}、{@code group_illuminated}
     * （C79）、{@code crosshair_illuminated}（Elcan）、{@code dot_illuminated}（8x）、
     * {@code le_illuminated}（QMK152）… M133 只认第一种，结果除 ACOG 一类之外，
     * 其余瞄准镜开镜后<b>没有任何瞄点</b>（C79 实测）。这里按名字里的 {@code illuminated}
     * 通用解析：只要骨骼名含该词，且父链上没有别的 illumination 骨骼，就取它的路径。
     */
    protected List<List<BedrockPart>> illuminatedReticlePaths = new ArrayList<>();
    protected @Nullable List<List<BedrockPart>> laserBeamPaths;

    private @Nullable ItemStack currentGunItem;
    private @Nullable ItemStack attachmentItem;

    private boolean isScope = false;
    private boolean isSight = false;
    private ScopeLensConfig scopeLens = new ScopeLensConfig();
    private float scopeViewRadiusModifier = 1;
    /**
     * M158：镜框形状（超椭圆指数 + 宽高比），由目镜几何在加载期算出。
     *
     * <p>见 {@link ScopeFrameShape}：端口的开镜姿态到不了 1.20.1 的眼点位置，
     * 目镜剪影不能直接当遮罩，只能把「圆筒 / 方盒 / 扁镜」这个形状特征提出来。
     */
    private ScopeFrameShape frameShape = ScopeFrameShape.ROUND;

    public BedrockAttachmentModel(BedrockModelPOJO pojo, BedrockVersion version) {
        super(pojo, version);
        scopeViewPaths = new ArrayList<>();
        ocularNodePaths = new ArrayList<>();
        isScopeOcular = new ArrayList<>();
        divisionNodePaths = new ArrayList<>();
        laserBeamPaths = new ArrayList<>();
        // 初始化 view 的 node path
        List<BedrockPart> path = getPath(modelMap.get(SCOPE_VIEW_NODE));
        int i = 2;
        while (path != null) {
            scopeViewPaths.add(path);
            path = getPath(modelMap.get(SCOPE_VIEW_NODE + '_' + i++));
        }
        // 初始化 ocular 的 node path
        TreeMap<Integer, OcularWrapper> map = new TreeMap<>();
        for (Map.Entry<String, ModelRendererWrapper> entry : modelMap.entrySet()) {
            Matcher matcher = OCULAR_PATTERN.matcher(entry.getKey());
            if (matcher.matches()) {
                int num = 1;
                String numStr = matcher.group(3);
                if (numStr != null) {
                    num = Integer.parseInt(numStr);
                }
                String type = matcher.group(1);
                boolean isScope = OCULAR_SCOPE_NODE.equals(type);
                map.put(num, new OcularWrapper(entry.getValue(), isScope));
            }
            if (LASER_BEAM_PATTERN.matcher(entry.getKey()).find()) {
                laserBeamPaths.add(getPath(entry.getValue()));
            }
        }
        for (OcularWrapper wrapper : map.values()) {
            ocularNodePaths.add(getPath(wrapper.renderer));
            isScopeOcular.add(wrapper.isScope);
        }
        // 初始化 division 的 node path
        ModelRendererWrapper divisionModel = modelMap.get(DIVISION_NODE);
        path = getPath(modelMap.get(DIVISION_NODE));
        i = 2;
        while (path != null) {
            divisionNodePaths.add(path);
            divisionModel.setHidden(true);
            divisionModel = modelMap.get(DIVISION_NODE + '_' + i++);
            path = getPath(divisionModel);
        }

        scopeBodyPath = getPath(modelMap.get(SCOPE_BODY_NODE));
        ocularRingPath = getPath(modelMap.get(OCULAR_RING_NODE));
        // M134：先按名字解析照明分划（摆在「无穷远」的照明层）。
        //
        // M140：这里不再把 division 塞进 illuminatedReticlePaths。以前只有「整块提交」
        // 一条路，所以得靠 DIVISION_PLATE_LIMIT=40 挡住那些 96～250 单位宽的板子 ——
        // 代价是 1866 4x / 1873 6x / Retro 2x 这类镜子连准星一起被挡掉，退化成
        // lens_illuminated 那点辉光。现在有「只保留圆内」的管线，division 可以像
        // 1.20.1 的模板那样被裁进眼框，尺寸不再是问题，改由 submitScopeReticle 兜底。
        illuminatedReticlePaths = resolveIlluminatedReticles();
        // M158：目镜几何已就位，取出镜框形状（圆筒→圆、方盒→圆角方、扁镜→宽框）。
        frameShape = ScopeFrameShape.of(ocularNodePaths);
    }

    /**
     * M161（上游 4a038593b）：给 ocular 骨骼的 cube 加一点额外膨胀，补上多块 cube 拼
     * 目镜板时留下的亚像素缝隙（开镜黑斑闪烁）。检查父链，因为子骨骼也要跟着算。
     */
    @Override
    protected float getExtraCubeInflate(BonesItem bone) {
        if (ClientConfig.CLIENT_CONFIG_SPEC == null || !ClientConfig.CLIENT_CONFIG_SPEC.isLoaded()
                || !RenderConfig.ENABLE_OCULAR_INFLATE.get()) {
            return 0;
        }
        for (int i = 0; bone != null && i < indexBones.size(); i++) {
            if (OCULAR_PATTERN.matcher(bone.getName()).matches()) {
                return RenderConfig.OCULAR_INFLATE.get().floatValue();
            }
            bone = indexBones.get(bone.getParent());
        }
        return 0;
    }

    /**
     * M138：分划面到镜体原点的最小距离（模型单位，1 格 = 16）。
     *
     * <p><b>为什么要这条门槛</b>：名字里带 {@code illuminated} 的骨骼有两类完全不同的东西 ——
     * <ul>
     *   <li><b>分划面</b>：摆在离相机很远的地方（ACOG {@code division_illuminated} z=-120、
     *       C79 {@code group_illuminated} z=-98.9、AMG10 z=-213），这样没有视差；</li>
     *   <li><b>镜体发光件</b>：{@code red_illuminated}（ACOG 顶部的导光管，z=-1.38）、
     *       {@code lens_illuminated}（镜片辉光，z=-0.6～-12.7）、
     *       {@code hud_illuminated}（UH-1 外罩，z=-2.5）—— 它们是壳体的一部分。</li>
     * </ul>
     * 两类都匹配名字，而 {@code submitScopeReticle} 用的是<b>未剔除</b>类型（否则分划会被
     * {@code gun_clip} 剔掉），于是镜体发光件被当成分划画进了镜孔。ACOG 实测：镜内左上角
     * 多出一条弯折的红色短棒，正是那根导光管。
     *
     * <p>16（1 格）把两类分开：全包扫描下镜体发光件最大 {@code |z|} 是 12.7
     * （1873 6x 的 {@code lens_illuminated}），其余分划面最小是 17.5（REAP-IR）。
     * 只靠距离判定，不依赖命名 —— 枪包的命名本来就不统一。
     */
    private static final float RETICLE_MIN_DISTANCE = 16.0F;

    /**
     * 收集所有「照明分划」骨骼的路径。内层嵌套的不重复收集（外层遍历时已经会画到它）。
     */
    private List<List<BedrockPart>> resolveIlluminatedReticles() {
        List<List<BedrockPart>> result = new ArrayList<>();
        for (Map.Entry<String, ModelRendererWrapper> entry : modelMap.entrySet()) {
            if (!entry.getKey().contains("illuminated")) {
                continue;
            }
            BedrockPart part = entry.getValue().getModelRenderer();
            boolean nested = false;
            for (BedrockPart parent = part.getParent(); parent != null; parent = parent.getParent()) {
                if (parent.name != null && parent.name.contains("illuminated")) {
                    nested = true;
                    break;
                }
            }
            if (nested) {
                continue;
            }
            List<BedrockPart> path = getPath(entry.getValue());
            if (path != null) {
                result.add(path);
            }
        }
        return filterByReticleDistance(result);
    }

    /**
     * M138：只留下真正摆在远处的分划面，滤掉镜体自身的发光件（导光管 / 镜片辉光 / 外罩）。
     *
     * <p>判据见 {@link #RETICLE_MIN_DISTANCE}。
     *
     * <p><b>M140 去掉了「一个都不过就原样返回」的兜底</b>：那条兜底会让 1866 4x / 1873 6x /
     * AUG 把 {@code lens_illuminated}（镜片辉光）当准星画 —— 玩家看到一团光，没有瞄点。
     * 现在返回空即表示「这面镜子没有照明分划」，由 {@code submitScopeReticle} 退回
     * {@code division} 板并裁进镜孔，那才是 1.20.1 的做法。
     */
    private static List<List<BedrockPart>> filterByReticleDistance(List<List<BedrockPart>> candidates) {
        List<List<BedrockPart>> far = new ArrayList<>();
        for (List<BedrockPart> path : candidates) {
            // 扁平层级下 path 只有一节；沿路径累加 z，兼容将来出现嵌套的情况。
            float z = 0.0F;
            for (BedrockPart part : path) {
                z += part.z;
            }
            if (Math.abs(z) >= RETICLE_MIN_DISTANCE) {
                far.add(path);
            }
        }
        return far;
    }

    @Nullable
    public List<BedrockPart> getScopeViewPath(int viewSwitchCount) {
        if (scopeViewPaths.isEmpty()) {
            return null;
        }
        if (viewSwitchCount >= scopeViewPaths.size()) {
            return scopeViewPaths.get(0);
        }
        return scopeViewPaths.get(viewSwitchCount);
    }

    public void setIsScope(boolean isScope) {
        this.isScope = isScope;
    }

    public void setIsSight(boolean isSight) {
        this.isSight = isSight;
    }

    public boolean isScope() {
        return isScope;
    }

    public boolean isSight() {
        return isSight;
    }

    public void setScopeLens(ScopeLensConfig scopeLens) {
        this.scopeLens = scopeLens;
    }

    public void setScopeViewRadiusModifier(float scopeViewRadiusModifier) {
        this.scopeViewRadiusModifier = scopeViewRadiusModifier;
    }

    /**
     * 添加枪械自定义的文本显示
     */
    public void setTextShowList(Map<String, TextShow> textShowList) {
        // M79：配件模型上的文字与测距落点同样改为提交期提交。
        // M117：模型里没有该定位骨骼时不注册（否则合成节点会在模型原点飘一行 key，见 BedrockGunModel 同名方法）。
        textShowList.forEach((name, textShow) -> {
            if (!modelMap.containsKey(name)) {
                return;
            }
            this.setSubmitPhaseRenderer(name,
                    bedrockPart -> new TextShowRender(this, textShow, currentGunItem), bedrockPart -> null);
        });
        boolean hasRangefinder = textShowList.values().stream().anyMatch(textShow -> textShow.getRangefinder() != null);
        if (hasRangefinder && modelMap.containsKey(RANGEFINDER_IMPACT_PREDICTION_NODE)) {
            this.setSubmitPhaseRenderer(RANGEFINDER_IMPACT_PREDICTION_NODE,
                    bedrockPart -> new RangefinderImpactPredictionRender(this), bedrockPart -> null);
        }
    }

    /**
     * 26.3 的渲染入口：几何只提交，不直接画。
     *
     * <p>组合镜/机械瞄具的「先写模板值 → 再按模板值分区域绘制」是一组<b>有序</b>的段，
     * 而提交通道会把同一阶段内不同 {@code RenderType} 的几何按 HashMap 重排（见
     * {@code SimpleFeaturePhase}），所以这些段走 {@link ScopePass#record} 记录下来，
     * 由外层钩子在主目标可写时按序回放（一段一个 pass）。
     */
    public void submit(@Nullable ItemStack attachmentItem, ItemStack currentGunItem, PoseStack matrixStack,
                       ItemDisplayContext transformType, RenderType renderType, int light, int overlay,
                       float alpha, SubmitNodeCollector collector) {
        this.currentGunItem = currentGunItem;
        this.attachmentItem = attachmentItem;

        boolean firstPerson = transformType.firstPerson();
        // M155：腰射时隐藏目镜后端面 ocular0（scope_body 子树，12 个 cube，
        // UV 采样到瞄具贴图的不透明像素）。1.20.1 用 renderOcularStencil 的
        // colorMask(false) 让它只写模板、不出颜色，镜片是透的；26.3 关闭模板
        // 序列后它成了普通几何，腰射时就是那个挡住视野的大黑八边形。
        // ADS 时保留：M136 要靠它当镜孔圆外的黑筒壁（圆内由 gun_clip 剔除）。
        // visible 在每次 submit 按视角重设，不会跨视角残留。
        ModelRendererWrapper ocular0 = modelMap.get("ocular0");
        if (ocular0 != null) {
            ocular0.getModelRenderer().visible = !(firstPerson && isScope
                    && !FirstPersonRenderEvent.isScopeHoleActive(currentGunItem));
        }
        // M67：第一人称装了真瞄准镜时登记镜片配置；绘制期还要再判 ADS，
        // 否则腰射也会出现圆孔/暗角。机械瞄具（isSight）不启用镜片特效。
        if (firstPerson && isScope) {
            ScopeLensComposite.activate(scopeLens, frameShape);
        }
        // M121：模板序列默认关闭（26.3 没有 stencil 清除入口，跨帧残留会把枪体裁成
        // 闪烁的轮廓线，详见 BedrockGunModel#submit）。关闭时瞄具按普通路径直接提交。
        boolean stencilPassEnabled = firstPerson && Boolean.getBoolean("tacz.scopeStencilBody");
        if (stencilPassEnabled) {
            if (isScope && isSight) {
                recordBoth(matrixStack, transformType, renderType, light, overlay);
            } else if (isScope) {
                recordScope(matrixStack, transformType, renderType, light, overlay);
            } else if (isSight) {
                recordSight(matrixStack, transformType, renderType, light, overlay);
            }
        } else {
            // 没有模板序列（第三人称，或 M121 关闭模板序列）：直接提交即可
            if (scopeBodyPath != null) {
                submitPath(matrixStack, scopeBodyPath, renderType, light, overlay, alpha, collector);
            }
            if (ocularRingPath != null) {
                submitPath(matrixStack, ocularRingPath, renderType, light, overlay, alpha, collector);
            }
            // M132：目镜遮罩面板在这里不画 —— 它的 UV 落在贴图的纯色不透明像素上
            // （coyote/552 是 (15,18,18,255)），画出来就是一块挡住视野的黑片。
            // 1.20.1 靠 renderOcularStencil 的 colorMask(false) 让它只写模板不出颜色，
            // 26.3 模板序列关闭后改用绘制期抑制达到同样效果（见 collectDrawSuppressions）。
            // 镜框与镜身照常提交。
            //
            // 分划（division）只对红点/全息瞄具补这一遍。瞄准镜的 division 里除了准星，
            // 还挂着四块 100×100 的「镜外遮黑」星形板（ACOG 实测），1.20.1 靠模板把它们
            // 裁在目镜之外；模板关闭后整块提交会让满屏变黑星，见 M133 实测。
            if (firstPerson && isSight) {
                submitDivision(matrixStack, renderType, light, overlay, collector);
            } else if (firstPerson && isScope) {
                // M133/M134：瞄准镜走「只画分划 + 抵消第一人称基准偏移」这条路。
                // 开镜满进度时原版准心会被 RenderCrosshairEvent 隐藏，若这里不画，
                // 玩家在镜里没有任何瞄点。
                // M140：不再要求「必须有照明分划」—— 没有的就退回 division 板（见方法内）。
                submitScopeReticle(matrixStack, renderType, light, overlay, collector);
            }
        }

        if (!isScope && !isSight && laserBeamPaths != null) {
            for (var entry : laserBeamPaths) {
                BeamRenderer.renderLaserBeam(attachmentItem, matrixStack, transformType, entry, collector);
            }
        }

        if (!stencilPassEnabled || (!isScope && !isSight)) {
            super.submit(matrixStack, transformType, renderType, light, overlay, 1.0F, 1.0F, 1.0F, alpha, collector);
        } else if (isScope || isSight) {
            // 镜体其余部分也属于有序序列的最后一段
            PoseStack.Pose base = matrixStack.last().copy();
            ScopePass.record("rest", c -> super.submit(BedrockRenderContext.newStack(base), transformType,
                    renderType, light, overlay, 1.0F, 1.0F, 1.0F, 1.0F, c));
        }

        if ((isScope || isSight) && laserBeamPaths != null) {
            for (var entry : laserBeamPaths) {
                BeamRenderer.renderLaserBeam(attachmentItem, matrixStack, transformType, entry, collector);
            }
        }
    }

    /** 组合镜（多目镜 + 划分）。 */
    private void recordBoth(PoseStack stack, ItemDisplayContext transformType, RenderType renderType,
                            int light, int overlay) {
        if (ocularRingPath != null) {
            recordPath("ring", stack, ocularRingPath, renderType, light, overlay, 1.0F);
        }
        recordOcularStencil(stack, renderType, light, overlay, true);
        if (scopeBodyPath != null) {
            recordPath("body", stack, scopeBodyPath, ScopeRenderTypes.body(), light, overlay, 1.0F);
        }
        recordOcularStencil(stack, renderType, light, overlay, false);
        recordOcularAndDivision(stack, renderType, light, overlay, true);
    }

    /** 纯瞄准镜。 */
    private void recordScope(PoseStack stack, ItemDisplayContext transformType, RenderType renderType,
                             int light, int overlay) {
        if (ocularRingPath != null) {
            recordPath("ring", stack, ocularRingPath, renderType, light, overlay, 1.0F);
        }
        recordOcularStencil(stack, renderType, light, overlay, false);
        if (scopeBodyPath != null) {
            recordPath("body", stack, scopeBodyPath, ScopeRenderTypes.body(), light, overlay, 1.0F);
        }
        recordOcularAndDivision(stack, renderType, light, overlay, false);
    }

    /** 纯机械瞄具。 */
    private void recordSight(PoseStack stack, ItemDisplayContext transformType, RenderType renderType,
                             int light, int overlay) {
        recordOcularStencil(stack, renderType, light, overlay, false);
        recordDivisionOnly(stack, renderType, light, overlay);
        if (scopeBodyPath != null) {
            recordPath("body", stack, scopeBodyPath, renderType, light, overlay, 1.0F);
        }
    }

    /**
     * 写入目镜模板值：第 i 层写入 {@code i+1}（旧代码的 {@code stencilFunc(GREATER, i+1) + REPLACE}）。
     */
    private void recordOcularStencil(PoseStack stack, RenderType renderType, int light, int overlay, boolean isScope) {
        for (int i = ocularNodePaths.size() - 1; i >= 0; i--) {
            if (i >= ScopeRenderTypes.MAX_LAYERS) {
                continue;
            }
            if (isScope == isScopeOcular.get(i)) {
                recordPath("ocular_write_" + i, stack, ocularNodePaths.get(i),
                        ScopeRenderTypes.write(i), light, overlay, 1.0F);
            }
        }
    }

    /**
     * 目镜遮罩与划分线。
     *
     * <p>旧实现在这里还会画一个 {@code INVERT} 的圆形模板层，供实验性镜片着色器做畸变取样；
     * 镜片着色器尚未按 26.3 的 pipeline 重建（A2/A4），因此划分线暂时按「遮罩区域内可见」
     * 处理 —— 与旧代码在镜片关闭时走的退化路径一致。
     */
    private void recordOcularAndDivision(PoseStack stack, RenderType renderType, int light, int overlay,
                                         boolean selective) {
        int count = Math.min(ocularNodePaths.size(), divisionNodePaths.size());
        for (int i = 0; i < count; i++) {
            if (i >= ScopeRenderTypes.MAX_LAYERS) {
                continue;
            }
            if (selective && !isScopeOcular.get(i)) {
                recordPath("division_" + i, stack, divisionNodePaths.get(i),
                        ScopeRenderTypes.mask(i), light, overlay, 1.0F);
            } else {
                recordPath("mask_" + i, stack, ocularNodePaths.get(i),
                        ScopeRenderTypes.mask(i), light, overlay, 1.0F);
                recordPath("division_" + i, stack, divisionNodePaths.get(i),
                        ScopeRenderTypes.mask(i), light, overlay, 1.0F);
            }
        }
    }

    /** 只画划分（机械瞄具）。 */
    private void recordDivisionOnly(PoseStack stack, RenderType renderType, int light, int overlay) {
        for (int i = 0; i < divisionNodePaths.size(); i++) {
            if (i >= ScopeRenderTypes.MAX_LAYERS) {
                continue;
            }
            recordPath("division_" + i, stack, divisionNodePaths.get(i),
                    ScopeRenderTypes.mask(i), light, overlay, 1.0F);
        }
    }

    /**
     * 把一条骨骼路径记录成一段（矩阵在记录时就快照，回放时才真正提交）。
     */
    private void recordPath(String label, PoseStack stack, List<BedrockPart> path, RenderType renderType,
                            int light, int overlay, float alpha) {
        PoseStack.Pose base = stack.last().copy();
        ScopePass.record(label, collector -> {
            PoseStack local = BedrockRenderContext.newStack(base);
            submitPathOn(local, path, renderType, light, overlay, alpha, collector);
        });
    }

    /**
     * M132：模板序列关闭时补画划分线（红点/全息瞄具的分划）。
     *
     * <p>1.20.1 里这些骨骼在构造期就被 {@code setHidden(true)}，只由
     * {@code renderDivisionOnly} 在模板测试下单独一遍画出来；模板关闭后如果不补这一遍，
     * 红点瞄具就只剩镜框、没有分划。这里按普通颜色通道提交，几何本身位于镜筒前方
     * 很远处（coyote/552 在 z≈-51），投影后正好落在窗口中心。
     */
    private void submitDivision(PoseStack stack, RenderType renderType, int light, int overlay,
                                SubmitNodeCollector collector) {
        for (List<BedrockPart> path : divisionNodePaths) {
            submitPathOn(stack, path, renderType, light, overlay, 1.0F, collector);
        }
    }

    /**
     * M133：瞄准镜的准星本体。
     *
     * <p>两个理由不能直接复用 {@link #submitDivision}：
     * <ul>
     *   <li>{@code division} 下还挂着四块 100×100 的「镜外遮黑」星形板，1.20.1 由模板裁剪，
     *       模板关闭后整棵提交会把屏幕糊成黑星（M133 实测）；</li>
     *   <li>真瞄具在第一人称基准里带了 x/y 偏移（M130，把镜筒推出视野），准星若跟着偏移走，
     *       开镜时就不在弹道上。这里按同一数值反向抵消，让它落回屏幕中心。</li>
     * </ul>
     * 姿势栈在模型原点处已被旋转 180°（基岩模型上下颠倒），负负得正，补偿量与视图偏移同号。
     */
    private void submitScopeReticle(PoseStack stack, RenderType renderType, int light, int overlay,
                                    SubmitNodeCollector collector) {
        float aim = FirstPersonRenderEvent.scopeAimProgress(1.0F);
        stack.pushPose();
        stack.translate(FirstPersonRenderEvent.SCOPE_ADS_OFFSET_X * aim,
                FirstPersonRenderEvent.SCOPE_ADS_OFFSET_Y * aim, 0.0F);
        boolean scopeHoleActive = FirstPersonRenderEvent.isScopeHoleActive(currentGunItem);
        // M159：分划也走门禁。1.20.1 里它是目镜内的几何，跟镜筒一起离开；端口的镜内画面
        // 是屏幕空间伪造的，分划钉在屏幕中心 —— 换弹/收瞄时枪在下压，准星却还悬着。
        boolean reticleActive = FirstPersonRenderEvent.isScopeReticleActive(currentGunItem);
        if (!illuminatedReticlePaths.isEmpty() && reticleActive) {
            // M136：照明分划只有几单位宽、摆在「无穷远」，既不糊屏也不需要裁。
            // 必须换回未剔除的类型，否则它会跟着枪体一起被 gun_clip 剔掉。
            // M155：只在真开镜时画。1.20.1 里分划由模板裁进镜孔，腰射不可见；
            // 端口少了模板，无条件画会让那根竖线露在瞄具旁边（用户报的「指针线」）。
            RenderType reticleType = ScopeClipRenderTypes.unclipped(renderType);
            for (List<BedrockPart> path : illuminatedReticlePaths) {
                submitPathOn(stack, path, reticleType, light, overlay, 1.0F, collector);
            }
        } else if (reticleActive) {
            // M140：没有照明分划的描准镜退回 division 板。它动辄 96～250 单位宽，
            // 原版靠模板裁进眼框；这里用「只保留圆内」的管线裁出同一个形状。
            // 少了这一步，1866 4x / 1873 6x / Retro 2x 只能拿镜片辉光当准星。
            //
            // 只在镜孔激活（真开镜）时画：division 板比屏幕还大，腰射时整块提交会糊住视野。
            RenderType divisionType = ScopeClipRenderTypes.insideOf(renderType);
            for (List<BedrockPart> path : divisionNodePaths) {
                submitPathOn(stack, path, divisionType, light, overlay, 1.0F, collector);
            }
        }
        stack.popPose();
    }

    /** 直接提交到调用方 collector（第三人称路径）。 */
    private void submitPath(PoseStack stack, List<BedrockPart> path, RenderType renderType,
                            int light, int overlay, float alpha, SubmitNodeCollector collector) {
        submitPathOn(stack, path, renderType, light, overlay, alpha, collector);
    }

    private void submitPathOn(PoseStack poseStack, List<BedrockPart> path, RenderType renderType,
                              int light, int overlay, float alpha, SubmitNodeCollector collector) {
        poseStack.pushPose();
        for (int i = 0; i < path.size() - 1; ++i) {
            path.get(i).translateAndRotateAndScale(poseStack);
        }
        BedrockPart part = path.get(path.size() - 1);
        collector.submitCustomGeometry(poseStack, renderType, (pose, buffer) -> {
            // visible 只在绘制这一刻临时打开，避免影响其它段的遍历
            boolean previous = part.visible;
            part.visible = true;
            part.compileTree(BedrockRenderContext.newStack(pose), buffer, light, overlay, 1.0F, 1.0F, 1.0F, alpha);
            part.visible = previous;
        });
        poseStack.popPose();
    }

    /**
     * M132：第一人称且模板序列关闭时，目镜遮罩面板只该「占位」不该出颜色。
     *
     * <p>1.20.1 的 {@code renderOcularStencil} 用 {@code colorMask(false)} 把 ocular
     * 画成纯模板写入，之后 {@code renderTempPart} 把 {@code visible} 留成 false，
     * 所以 {@code super.render} 不会再画它一遍。26.3 的模板序列自 M121 关闭后，
     * ocular 变成普通不透明几何，而各大瞄准镜/红点镜的 ocular 面 UV 指向贴图的
     * 纯色像素（coyote/552 是 (15,18,18,255)），整块镜片就成了一块黑片，
     * 开镜看不到前方目标。这里在绘制回调内抑制 ocular 子树，只留镜框与镜身。
     */
    @Override
    protected void collectDrawSuppressions(BedrockRenderContext context, List<BedrockPart> sink) {
        if (!context.transformType().firstPerson()) {
            return;
        }
        // M133 dev：按骨骼名试抑制（逗号分隔），用于定位「目镜后面那块黑板」到底是哪一节。
        // 只在 dev 属性存在时生效，产品路径不受影响。
        String devBones = System.getProperty("tacz.dev.suppressBones");
        if (devBones != null && !devBones.isBlank()) {
            for (String raw : devBones.split(",")) {
                String name = raw.trim();
                if (name.isEmpty()) {
                    continue;
                }
                ModelRendererWrapper wrapper = modelMap.get(name);
                if (wrapper != null) {
                    sink.add(wrapper.getModelRenderer());
                }
            }
        }
        if (Boolean.getBoolean("tacz.scopeStencilBody")) {
            // 模板序列打开时 ocular 由 write/mask 段自己处理，不能再抑制
            return;
        }
        if (!isScope && !isSight) {
            return;
        }
        // M136：开镜时目镜板必须留下 —— 镜孔圆内的部分被 gun_clip 剔掉后，
        // 剩下的正是 1.20.1 那圈黑色镜筒边环。腰射 / 机瞄仍按 M132 的结论抑制，
        // 保持「不开镜时镜片透光」的观感。
        if (isScope && FirstPersonRenderEvent.isScopeHoleActive(currentGunItem)) {
            return;
        }
        for (List<BedrockPart> path : ocularNodePaths) {
            sink.add(path.get(path.size() - 1));
        }
    }

    private static class OcularWrapper {
        public ModelRendererWrapper renderer;
        public boolean isScope;

        public OcularWrapper(ModelRendererWrapper renderer, boolean isScope) {
            this.renderer = renderer;
            this.isScope = isScope;
        }
    }
}
