package com.tacz.guns.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockCubePerFace;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.resource.pojo.model.FaceUVsItem;

/**
 * 单个朝向的四边形模型，用于枪口火光、槽位占位等「一张贴图一个面」的场合。
 *
 * <p>26.3 的原版 {@code net.minecraft.client.model.Model<S>} 已经改成围绕
 * {@code RenderState} 的两阶段模型（{@code setupAnim(S)} / {@code submitModel}），
 * 而这里只是往调用方给的顶点消费者里塞 4 个顶点，不参与原版模型管线，
 * 因此不再继承 {@code EntityModel}。
 */
public class SlotModel {
    private final BedrockPart bone;

    public SlotModel(boolean illuminated) {
        bone = new BedrockPart("slot");
        bone.setPos(8.0F, 24.0F, -10.0F);
        bone.cubes.add(new BedrockCubePerFace(-16.0F, -16.0F, 9.5F, 16.0F, 16.0F, 0, 0, 16, 16, FaceUVsItem.singleSouthFace()));
        bone.illuminated = illuminated;
    }

    public SlotModel() {
        this(false);
    }

    public void render(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay) {
        bone.compileTree(poseStack, buffer, packedLight, packedOverlay, 1.0F, 1.0F, 1.0F, 1.0F);
    }

    /**
     * 26.3 的 {@code MultiBufferSource#getBuffer} 与 {@code Model#renderToBuffer} 都已删除，
     * 颜色不再由 {@code RenderSystem.setShaderColor} 或 buffer 状态决定，必须作为顶点颜色
     * 参数传进来（旧 {@code ARGB.color(alpha, 255, 255, 255)} 逐位等价）。
     */
    public void render(PoseStack poseStack, VertexConsumer buffer, int packedLight, int packedOverlay, int color) {
        bone.compileTree(poseStack, buffer, packedLight, packedOverlay,
                net.minecraft.util.ARGB.red(color) / 255.0F,
                net.minecraft.util.ARGB.green(color) / 255.0F,
                net.minecraft.util.ARGB.blue(color) / 255.0F,
                net.minecraft.util.ARGB.alpha(color) / 255.0F);
    }
}
