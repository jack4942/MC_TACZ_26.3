package com.tacz.guns.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 模型遍历过程中遇到「功能性骨骼」时执行的渲染器（手臂、枪口火焰、弹壳、文字等）。
 *
 * <p>26.3 的绘制是两阶段的：这里只负责<b>提交</b>几何体，不直接画。
 * 需要自己的渲染类型时用 {@code context.collector().submitCustomGeometry(...)}
 * 单独提交；只是接着画模型本体时用 {@link BedrockRenderContext#submitGeometry}。
 */
@OnlyIn(Dist.CLIENT)
@FunctionalInterface
public interface IFunctionalRenderer {
    void submit(PoseStack poseStack, BedrockRenderContext context);
}
