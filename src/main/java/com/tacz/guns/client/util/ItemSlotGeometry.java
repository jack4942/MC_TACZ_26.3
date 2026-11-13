package com.tacz.guns.client.util;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.ARGB;
import net.minecraft.world.item.ItemDisplayContext;

/**
 * 「一张贴图一个面」的槽位占位模型（GUI 图标、缺失材质）在两阶段渲染下的提交助手。
 *
 * <p>26.3 删除了 {@code MultiBufferSource}：旧写法
 * {@code buffer = source.getBuffer(RenderTypes.entityTranslucent(tex)); model.renderToBuffer(pose, buffer, ...)}
 * 必须改成向 {@link SubmitNodeCollector} 提交一个惰性几何节点。
 * 这里把「渲染类型 + 光照 + 叠加 + 色调 + 收集器」打包成 {@link BedrockRenderContext}
 * 并委托给 {@link SlotModel} 的带色重载。
 *
 * <p>颜色沿用旧的 {@code ARGB.color(alpha, 255, 255, 255)} 语义（白色调制 + 独立 alpha），
 * 与 1.21.1 的 {@code VertexConsumer#color(int)} 逐位一致。
 */
public final class ItemSlotGeometry {

    private ItemSlotGeometry() {
    }

    /** 以 {@code GUI} 变换提交一个槽位面，颜色为「白色 + 指定 alpha」。 */
    public static void submitGuiSlot(SubmitNodeCollector collector, PoseStack poseStack, RenderType renderType,
                                     int packedLight, int packedOverlay, SlotModel model, float alpha) {
        submit(ItemDisplayContext.GUI, collector, poseStack, renderType, packedLight, packedOverlay, model,
                ARGB.color((int) (255 * alpha), 255, 255, 255));
    }

    /** 以指定变换类型提交一个槽位面。 */
    public static void submit(ItemDisplayContext transformType, SubmitNodeCollector collector, PoseStack poseStack,
                              RenderType renderType, int packedLight, int packedOverlay, SlotModel model, int color) {
        BedrockRenderContext context = new BedrockRenderContext(transformType, renderType, packedLight, packedOverlay,
                ARGB.red(color) / 255.0F, ARGB.green(color) / 255.0F, ARGB.blue(color) / 255.0F,
                ARGB.alpha(color) / 255.0F, collector);
        context.submitGeometry(poseStack, (pose, buffer) -> model.render(pose, buffer, packedLight, packedOverlay, color));
    }
}
