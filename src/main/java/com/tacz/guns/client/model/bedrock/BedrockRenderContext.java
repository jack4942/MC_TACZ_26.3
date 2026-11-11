package com.tacz.guns.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.function.BiConsumer;

/**
 * 26.3 两阶段渲染下的模型绘制上下文。
 *
 * <p>26.2/26.3 移除了 {@code MultiBufferSource}：几何体不再「拿一个常驻的
 * VertexConsumer 立刻画」，而是向 {@link SubmitNodeCollector} 提交一个
 * 惰性节点，由引擎在绘制阶段回调 {@code (PoseStack.Pose, VertexConsumer)}。
 *
 * <p>因此 SBM 模型层把「渲染类型 + 光照 + 叠加 + 色调 + 收集器」打包成这个
 * 不可变上下文向下传递，所有绘制都经 {@link #submitGeometry} 进入同一个
 * 提交节点。
 */
@OnlyIn(Dist.CLIENT)
public record BedrockRenderContext(ItemDisplayContext transformType, RenderType renderType,
                                   int light, int overlay,
                                   float red, float green, float blue, float alpha,
                                   SubmitNodeCollector collector) {

    public BedrockRenderContext withLight(int newLight) {
        return new BedrockRenderContext(transformType, renderType, newLight, overlay, red, green, blue, alpha, collector);
    }

    public BedrockRenderContext withTint(float r, float g, float b, float a) {
        return new BedrockRenderContext(transformType, renderType, light, overlay, r, g, b, a, collector);
    }

    /**
     * 提交一段自定义几何体：回调里给出「与提交时刻等价的 PoseStack」和顶点消费者。
     * 目标 {@link RenderType} 就是本上下文的渲染类型，所以同一模型的各段几何体会
     * 按提交顺序进入同一个批次，z-order 与旧版一致。
     */
    public void submitGeometry(PoseStack poseStack, BiConsumer<PoseStack, VertexConsumer> body) {
        collector.submitCustomGeometry(poseStack, renderType, (pose, builder) -> {
            PoseStack inner = newStack(pose);
            body.accept(inner, builder);
        });
    }

    /**
     * 用提交时刻的矩阵快照重建一个可 push/pop 的 PoseStack。
     * 绘制回调只给 {@code Pose}，而基岩模型遍历依赖栈式变换，故需要这一步。
     */
    public static PoseStack newStack(PoseStack.Pose pose) {
        PoseStack stack = new PoseStack();
        stack.last().set(pose);
        return stack;
    }
}
