/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port (M76):
 *   MultiBufferSource#getBuffer(RenderType) is gone; geometry is submitted
 *   through SubmitNodeCollector#submitCustomGeometry with a deferred vertex
 *   callback. Custom ParticleRenderType state shards no longer exist in 26.3,
 *   so materials map to the vanilla RenderTypes entries.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.render;

import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.ParticleDescription;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.ParticleAppearanceBillboard;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleEmitterInstance;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleInstance;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 局部空间粒子渲染器（26.3 两阶段版）。 */
public final class ParticleRenderer {

    public static int devQuads;

    private ParticleRenderer() {}

    /**
     * 把一个发射器的局部空间粒子提交到当前收集器。
     * 顶点在世界视图空间构造后由 BillboardHelper 撤销 ModelView，正好符合
     * 26.3 自定义几何节点「pose 为模型空间、着色器再乘 ModelView」的约定。
     */
    public static void render(ParticleEmitterInstance emitter, net.minecraft.world.InteractionHand hand,
                               BedrockRenderContext context,
                               float partialTick, float cameraPitch, float cameraRoll,
                               @Nullable Matrix4f cameraRotation) {
        List<ParticleInstance> particles = emitter.getParticles();
        if (particles.isEmpty()) {
            return;
        }

        var definition = emitter.getDefinition();
        ParticleDescription desc = definition.getDescription();
        Identifier texture = desc.getTexture();
        RenderType renderType = getRenderType(desc.getMaterial(), texture);

        ParticleAppearanceBillboard billboard = definition.findComponent(ParticleAppearanceBillboard.class);
        ParticleAppearanceBillboard.FaceCameraMode mode = billboard != null
                ? billboard.faceCameraMode()
                : ParticleAppearanceBillboard.FaceCameraMode.ROTATE_XYZ;

        Matrix4f emitterTransform = emitter.getEmitterTransform();
        boolean localPos = emitter.isLocalPosition();
        boolean localRot = emitter.isLocalRotation();
        Matrix4f modelView = RenderSystem.getModelViewMatrixCopy();

        boolean hasLighting = definition.findComponent(
                com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.ParticleAppearanceLighting.class) != null;
        int particleLight = hasLighting ? context.light() : LightCoordsUtil.FULL_BRIGHT;

        // 顶点已在 BillboardHelper 里从视图空间反算回模型空间，提交的 pose 取单位矩阵即可。
        PoseStack poseStack = new PoseStack();
        Matrix4f capturedBase = com.tacz.guns.client.particle.MuzzleParticleManager.getBasePose(hand);
        final Matrix4f basePose = capturedBase != null ? capturedBase : new Matrix4f();

        context.collector().submitCustomGeometry(poseStack, renderType, (pose, builder) -> {
            Matrix4f collectedPose = pose.pose();
            for (ParticleInstance particle : particles) {
                devQuads++;
                BillboardHelper.renderBillboard(particle, builder, particleLight, mode,
                        emitterTransform, localPos, localRot, cameraPitch, cameraRoll,
                        cameraRotation, modelView, collectedPose, basePose);
            }
        });
    }

    private static RenderType getRenderType(ParticleDescription.Material material, Identifier texture) {
        return switch (material) {
            case PARTICLES_OPAQUE -> RenderTypes.entityCutout(texture);
            case PARTICLES_ALPHA, PARTICLES_BLEND -> RenderTypes.entityTranslucent(texture);
            case PARTICLES_ADD -> RenderTypes.entityTranslucentEmissive(texture);
            case ENERGY_SWIRL -> RenderTypes.energySwirl(texture, 1, 1);
            case PARTICLES_EMISSIVE -> RenderTypes.entityTranslucentEmissive(texture);
        };
    }
}
