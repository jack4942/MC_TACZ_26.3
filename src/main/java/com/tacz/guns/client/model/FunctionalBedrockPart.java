package com.tacz.guns.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.tacz.guns.client.model.bedrock.UnshadedVertexConsumer;
import net.minecraft.util.LightCoordsUtil;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.function.Function;

/**
 * visible的优先级低于FunctionalBedrockPart，当visible为false的时候，仍然会执行functionalRenderers
 */
public class FunctionalBedrockPart extends BedrockPart {
    public @Nullable Function<BedrockPart, IFunctionalRenderer> functionalRenderer;

    public FunctionalBedrockPart(@Nullable Function<BedrockPart, IFunctionalRenderer> functionalRenderer, @Nonnull String name) {
        super(name);
        this.functionalRenderer = functionalRenderer;
    }

    public FunctionalBedrockPart(@Nullable Function<BedrockPart, IFunctionalRenderer> functionalRenderer, @Nonnull BedrockPart part) {
        super(part.name);
        this.cubes.addAll(part.cubes);
        this.children.addAll(part.children);
        this.x = part.x;
        this.y = part.y;
        this.z = part.z;
        this.xRot = part.xRot;
        this.yRot = part.yRot;
        this.zRot = part.zRot;
        this.offsetX = part.offsetX;
        this.offsetY = part.offsetY;
        this.offsetZ = part.offsetZ;
        this.visible = part.visible;
        this.mirror = part.mirror;
        this.setInitRotationAngle(part.getInitRotX(), part.getInitRotY(), part.getInitRotZ());
        this.xScale = part.xScale;
        this.yScale = part.yScale;
        this.zScale = part.zScale;
        this.functionalRenderer = functionalRenderer;
    }

    @Override
    public void render(PoseStack poseStack, VertexConsumer consumer, BedrockRenderContext context) {
        // drawSuppressed 优先于 visible 与功能渲染器：提交方要的是「这一段完全不出顶点」。
        if (this.drawSuppressed) {
            return;
        }
        int cubePackedLight = context.light();
        VertexConsumer cubeConsumer = consumer;
        if (illuminated) {
            // 最大亮度
            cubePackedLight = LightCoordsUtil.FULL_BRIGHT;
            cubeConsumer = UnshadedVertexConsumer.wrap(consumer);
        }
        BedrockRenderContext partContext = context.withLight(cubePackedLight);

        poseStack.pushPose();
        this.translateAndRotateAndScale(poseStack);

        if (functionalRenderer != null) {
            @Nullable IFunctionalRenderer renderer = functionalRenderer.apply(this);
            if (renderer != null) {
                // 功能性骨骼自己负责提交几何体（可能用别的渲染类型），此处不再画本体
                renderer.submit(poseStack, partContext);
            } else if (this.visible) {
                super.compile(poseStack.last(), cubeConsumer, cubePackedLight, partContext.overlay(),
                        partContext.red(), partContext.green(), partContext.blue(), partContext.alpha());
                for (BedrockPart part : this.children) {
                    part.render(poseStack, cubeConsumer, partContext);
                }
            }
        } else if (this.visible) {
            super.compile(poseStack.last(), cubeConsumer, cubePackedLight, partContext.overlay(),
                    partContext.red(), partContext.green(), partContext.blue(), partContext.alpha());
            for (BedrockPart part : this.children) {
                part.render(poseStack, cubeConsumer, partContext);
            }
        }
        poseStack.popPose();
    }
}
