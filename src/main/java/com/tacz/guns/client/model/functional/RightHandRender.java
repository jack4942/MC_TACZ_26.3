package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.BedrockAnimatedModel;
import com.tacz.guns.client.model.IFunctionalRenderer;
import com.tacz.guns.util.RenderHelper;
import net.minecraft.client.Minecraft;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public class RightHandRender implements IFunctionalRenderer {
    private final BedrockAnimatedModel bedrockGunModel;

    public RightHandRender(BedrockAnimatedModel bedrockGunModel) {
        this.bedrockGunModel = bedrockGunModel;
    }

    @Override
    public void submit(PoseStack poseStack, BedrockRenderContext context) {
        if (!context.transformType().firstPerson() || !bedrockGunModel.getRenderHand()) {
            return;
        }
        poseStack.rotate(Axis.ZP.rotationDegrees(180f));
        Matrix3f normal = new Matrix3f(poseStack.last().normal());
        Matrix4f pose = new Matrix4f(poseStack.last().pose());
        // 手臂与枪体同批绘制：代理到模型委托渲染的时机
        bedrockGunModel.delegateRender((poseStack1, delegateContext) -> {
            PoseStack poseStack2 = new PoseStack();
            poseStack2.last().normal().mul(normal);
            poseStack2.last().pose().mul(pose);
            RenderHelper.renderFirstPersonArm(Minecraft.getInstance().player, HumanoidArm.RIGHT,
                    poseStack2, delegateContext.light(), delegateContext.collector());
        });
    }
}
