package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.ItemModel;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.special.SpecialModelRenderer;
import net.minecraft.client.resources.model.ResolvableModel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.ItemOwner;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 26.3 数据驱动物品模型地基（M59）。
 *
 * <p>26.3 删除了 {@code BlockEntityWithoutLevelRenderer} 与 {@code Item#initializeClient}，
 * 物品外观改由 {@code assets/<ns>/items/<item>.json} 声明，{@code ItemModelResolver} 通过
 * {@code DataComponents.ITEM_MODEL}（默认就是物品注册 id）找到 {@link ItemModel}。
 * TaCZ 的四个 {@code renderByItem} 在 M56 已经改成 {@link SubmitNodeCollector} 提交式，
 * 但全仓 **没有任何调用者** —— 物品渲染入口自 M40 起一直是断的。
 *
 * <p><b>为什么不用原版 {@code minecraft:special}</b>：
 * {@code SpecialModelRenderer#submit} 与 {@code #extractArgument} 都拿不到
 * {@link ItemDisplayContext}，而 TaCZ 四个渲染器大量按 context 分支（GUI 2D 图标 /
 * FIXED 旋转 / 第一人称让位 / LOD 选择 / 定位组）。用
 * {@code minecraft:select + minecraft:display_context} 也能把 context 烘焙进 JSON，
 * 但需要为每个物品写 10 个 case 且每个 case 重复一份 special model。这里改为注册一个
 * 自定义 {@link ItemModel} type：{@link Baked#update} 在两阶段的「提取状态」阶段就能
 * 拿到精确的 {@code displayContext}，把它连同 {@link ItemStack} 一起作为
 * {@link SpecialModelRenderer} 的 argument 交给 {@code submit}，一个物品一条 JSON 即可。
 *
 * <p><b>为什么 baked renderer 不是每 Item 单例</b>：{@link Unbaked#bake} 由模型烘焙器
 * 对每个 items JSON 调用一次，renderer 实例因此是无状态的绘制器；动画状态机的宿主仍是
 * {@link ItemAnimationRendererRegistry}（按 {@code Item} 懒缓存 {@code GunItemRendererWrapper}），
 * 与 M40 的语义一致，不会因烘焙实例变化而脱节。
 *
 * <p><b>变换约定</b>：本模型不调用 {@code ModelRenderProperties#applyToLayer}，layer 的
 * {@code itemTransform} 保持 {@code ItemTransform.NO_TRANSFORM}。26.3 的
 * {@code LayerRenderState#applyTransform} 对 NO_TRANSFORM 会做 {@code translate(-0.5,-0.5,-0.5)}，
 * 与 1.21.1 里 {@code builtin/entity} parent 交给 BEWLR 的 pose 基准一致，因此四个
 * {@code renderByItem} 内部的定位代码无需补偿。这一点需要首次 runClient 实机复核。
 */
public final class TaczBedrockItemModel {
    public static final String TYPE_NAME = "bedrock";

    /** M88 dev：物品模型两阶段探针（update = 提取，submit = 绘制）。 */
    public static int devUpdateTotal;
    public static int devUpdateThirdPerson;
    public static int devSubmitTotal;
    public static int devSubmitThirdPerson;
    public static int devRegistryNull;
    public static String devLastUpdateCtx = "";

    private TaczBedrockItemModel() {
    }

    /** items JSON 里的 renderer 字段，决定交给哪个 TaCZ 渲染器。 */
    public enum RendererKind implements StringRepresentable {
        GUN("gun"),
        AMMO("ammo"),
        ATTACHMENT("attachment"),
        TABLE("table");

        public static final Codec<RendererKind> CODEC = StringRepresentable.fromEnum(RendererKind::values);

        private final String name;

        RendererKind(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return this.name;
        }
    }

    /**
     * 提交期参数。用 record 是为了让 {@code ItemStackRenderState#appendModelIdentityElement}
     * 拿到稳定的 equals/hashCode（TaCZ 枪械靠 NBT 区分，必须参与缓存键）。
     */
    public record RenderArgument(ItemStack stack, ItemDisplayContext context) {
    }

    /**
     * 保守包围盒：TaCZ 的 bedrock 模型在 renderer 内部还会做 {@code translate(0.5, 1.5, 0.5)}
     * 一类定位，静态阶段拿不到真实几何，这里给一个覆盖 0..1.5 的盒，避免 GUI 裁剪误伤。
     * 首次 runClient 后可按真实模型收紧。
     */
    private static final Vector3fc[] EXTENTS = {
            new Vector3f(-0.5F, -0.5F, -0.5F), new Vector3f(1.5F, -0.5F, -0.5F),
            new Vector3f(-0.5F, 1.5F, -0.5F), new Vector3f(1.5F, 1.5F, -0.5F),
            new Vector3f(-0.5F, -0.5F, 1.5F), new Vector3f(1.5F, -0.5F, 1.5F),
            new Vector3f(-0.5F, 1.5F, 1.5F), new Vector3f(1.5F, 1.5F, 1.5F),
    };
    private static final Supplier<Vector3fc[]> EXTENTS_SUPPLIER = () -> EXTENTS;

    /** 无状态绘制器：只把 argument 分派给 M56 已迁移好的四个 {@code renderByItem}。 */
    public static final class Renderer implements SpecialModelRenderer<RenderArgument> {
        private final RendererKind kind;

        public Renderer(RendererKind kind) {
            this.kind = kind;
        }

        @Override
        public void submit(@Nullable RenderArgument argument, PoseStack poseStack, SubmitNodeCollector collector,
                           int lightCoords, int overlayCoords, boolean hasFoil, int outlineColor) {
            if (argument == null) {
                return;
            }
            ItemStack stack = argument.stack();
            ItemDisplayContext context = argument.context();
            if (Boolean.getBoolean("tacz.dev.inputDiag")) {
                devSubmitTotal++;
                if (context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                        || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
                    devSubmitThirdPerson++;
                }
            }
            switch (this.kind) {
                case GUN -> {
                    // 第一人称与第三人称副手在 renderByItem 内自行让位，交由 FirstPersonRenderEvent。
                    AnimateGeoItemRenderer<?, ?> renderer = ItemAnimationRendererRegistry.get(stack);
                    if (renderer == null && Boolean.getBoolean("tacz.dev.inputDiag")) {
                        devRegistryNull++;
                    }
                    if (renderer != null) {
                        renderer.renderByItem(stack, context, poseStack, collector, lightCoords, overlayCoords);
                    }
                }
                case AMMO -> instance(AmmoItemRenderer.INSTANCE, AmmoItemRenderer::new, r -> AmmoItemRenderer.INSTANCE = r)
                        .renderByItem(stack, context, poseStack, collector, lightCoords, overlayCoords);
                case ATTACHMENT -> instance(AttachmentItemRenderer.INSTANCE, AttachmentItemRenderer::new, r -> AttachmentItemRenderer.INSTANCE = r)
                        .renderByItem(stack, context, poseStack, collector, lightCoords, overlayCoords);
                case TABLE -> instance(GunSmithTableItemRenderer.INSTANCE, GunSmithTableItemRenderer::new, r -> GunSmithTableItemRenderer.INSTANCE = r)
                        .renderByItem(stack, context, poseStack, collector, lightCoords, overlayCoords);
            }
        }

        /** FMLClientSetupEvent 里会初始化 INSTANCE；这里兜底，避免模型烘焙早于 setup 时 NPE。 */
        private static <T> T instance(@Nullable T current, Supplier<T> factory, Consumer<T> setter) {
            if (current != null) {
                return current;
            }
            T created = factory.get();
            setter.accept(created);
            return created;
        }

        @Override
        public void getExtents(Consumer<Vector3fc> output) {
            for (Vector3fc v : EXTENTS) {
                output.accept(v);
            }
        }

        @Override
        public @Nullable RenderArgument extractArgument(ItemStack stack) {
            // 本模型由 Baked#update 直接构造带 context 的 argument，不会走 SpecialModelWrapper，
            // 但接口需要实现；返回 NONE 便于在调试时区分「意外走了 vanilla wrapper」。
            return new RenderArgument(stack, ItemDisplayContext.NONE);
        }
    }

    /** 两阶段里的「提取状态」：只记录要画什么，不做任何 GL 调用。 */
    public static final class Baked implements ItemModel {
        private final Renderer renderer;
        private final Matrix4fc transformation;

        public Baked(RendererKind kind, Matrix4fc transformation) {
            this.renderer = new Renderer(kind);
            this.transformation = transformation;
        }

        @Override
        public void update(ItemStackRenderState output, ItemStack item, ItemModelResolver resolver,
                           ItemDisplayContext displayContext, @Nullable ClientLevel level,
                           @Nullable ItemOwner owner, int seed) {
            if (Boolean.getBoolean("tacz.dev.inputDiag")) {
                devUpdateTotal++;
                devLastUpdateCtx = String.valueOf(displayContext);
                if (displayContext == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                        || displayContext == ItemDisplayContext.THIRD_PERSON_LEFT_HAND) {
                    devUpdateThirdPerson++;
                }
            }
            output.appendModelIdentityElement(this);
            ItemStackRenderState.LayerRenderState layer = output.newLayer();
            if (item.hasFoil()) {
                ItemStackRenderState.FoilType foil = ItemStackRenderState.FoilType.STANDARD;
                layer.setFoilType(foil);
                output.setAnimated();
                output.appendModelIdentityElement(foil);
            }
            layer.setExtents(EXTENTS_SUPPLIER);
            layer.setLocalTransform(this.transformation);
            RenderArgument argument = new RenderArgument(item, displayContext);
            layer.setupSpecialModel(this.renderer, argument);
            output.appendModelIdentityElement(argument);
        }
    }

    /** JSON 形状：{@code {"type":"tacz:bedrock","renderer":"gun"}}。 */
    public record Unbaked(RendererKind kind) implements ItemModel.Unbaked {
        public static final MapCodec<Unbaked> MAP_CODEC = RecordCodecBuilder.mapCodec(
                i -> i.group(RendererKind.CODEC.fieldOf("renderer").forGetter(Unbaked::kind))
                        .apply(i, Unbaked::new));

        @Override
        public MapCodec<? extends ItemModel.Unbaked> type() {
            return MAP_CODEC;
        }

        @Override
        public void resolveDependencies(ResolvableModel.Resolver resolver) {
            // 自定义几何不引用任何 block model，无需声明依赖。
        }

        @Override
        public ItemModel bake(ItemModel.BakingContext context, Matrix4fc transformation) {
            return new Baked(this.kind, transformation);
        }
    }
}
