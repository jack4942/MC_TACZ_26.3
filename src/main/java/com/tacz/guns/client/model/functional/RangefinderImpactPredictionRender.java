package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.tacz.guns.client.model.IFunctionalRenderer;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.tacz.guns.client.resource.pojo.display.gun.RangefinderManager;
import com.tacz.guns.client.util.FirstPersonRenderMath;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.util.Mth;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public class RangefinderImpactPredictionRender implements IFunctionalRenderer {
    /** M81 dev：进入 submit / 通过门禁 / 真正提交几何的次数。 */
    public static int devSubmits;
    public static int devRendered;
    public static String devStats() {
        return "rf submit=" + devSubmits + ", rendered=" + devRendered
                + ", showImpact=" + RangefinderManager.isShowImpactPredictionForDev()
                + ", projY=" + RangefinderManager.getImpactProjectionY();
    }
    private static final float MODEL_TEXT_SCALE = 2.0f / 300.0f;
    private static final float FALLBACK_MODEL_PROJECTION_HALF_HEIGHT = 80.0f;
    private static final float HALF_SIZE = 3.0f;
    private static final float LINE_WIDTH = 1.0f;
    private static final int FULL_BRIGHT = LightCoordsUtil.FULL_BRIGHT;

    /**
     * 与镭射光束同源（信标光束管线：Position/Color/UV0/UV2 + 不剔除背面），
     * 但保留深度写入（旧代码是 {@code COLOR_DEPTH_WRITE}），所以不能复用镭射那条。
     */
    public static final RenderPipeline BOX_PIPELINE = RenderPipeline.builder(RenderPipelines.BEACON_BEAM_SNIPPET)
            .withLocation("pipeline/tacz_rangefinder_box")
            .withColorTargetState(new ColorTargetState(BlendFunction.LIGHTNING))
            .build();

    private static RenderType boxType;

    private static RenderType box() {
        if (boxType == null) {
            boxType = RenderType.create("tacz:rangefinder_impact_prediction",
                    RenderSetup.builder(BOX_PIPELINE)
                            .withTexture("Sampler0", BeamRenderer.LASER_BEAM_TEXTURE)
                            .useLightmap()
                            .setOutline(RenderSetup.OutlineProperty.NONE)
                            .createRenderSetup());
        }
        return boxType;
    }

    private final BedrockModel bedrockModel;

    public RangefinderImpactPredictionRender(BedrockModel bedrockModel) {
        this.bedrockModel = bedrockModel;
    }

    @Override
    public void submit(PoseStack poseStack, BedrockRenderContext context) {
        devSubmits++;
        if (Boolean.getBoolean("tacz.dev.noRangefinder")) {
            return;
        }
        if (!context.transformType().firstPerson() || !RangefinderManager.shouldRenderImpactPrediction()) {
            return;
        }

        poseStack.rotate(Axis.ZP.rotationDegrees(180.0f));
        Matrix3f normal = new Matrix3f(poseStack.last().normal());
        Matrix4f pose = new Matrix4f(poseStack.last().pose());

        // M79：提交期直接提交本帧节点（绘制回调里 delegate 会晚一帧）。
        PoseStack poseStack2 = new PoseStack();
        poseStack2.last().normal().mul(normal);
        poseStack2.last().pose().mul(pose);
        poseStack2.scale(MODEL_TEXT_SCALE, -MODEL_TEXT_SCALE, -MODEL_TEXT_SCALE);

        float yOffset = getCalibratedYOffset(poseStack2.last().pose());
        int color = RangefinderManager.getImpactPredictionColor();
        float scale = RangefinderManager.getImpactPredictionScale();
        devRendered++;
        context.collector().submitCustomGeometry(poseStack2, box(),
                (pose1, consumer) -> renderBox(consumer, pose1.pose(), yOffset, color, scale));
    }

    private static float getCalibratedYOffset(Matrix4f pose) {
        Minecraft mc = Minecraft.getInstance();
        int height = mc.getWindow().getGuiScaledHeight();
        float targetY = height / 2.0f + RangefinderManager.getImpactProjectionY() * height / 2.0f;
        float originY = projectGuiY(pose, 0.0f);
        float unitY = projectGuiY(pose, 1.0f);
        float pixelsPerLocalY = unitY - originY;
        if (!Float.isFinite(originY) || !Float.isFinite(unitY) || Math.abs(pixelsPerLocalY) < 1.0E-4f) {
            return RangefinderManager.getImpactProjectionY() * FALLBACK_MODEL_PROJECTION_HALF_HEIGHT;
        }
        return Mth.clamp((targetY - originY) / pixelsPerLocalY, -1000.0f, 1000.0f);
    }

    private static float projectGuiY(Matrix4f pose, float localY) {
        int height = Minecraft.getInstance().getWindow().getGuiScaledHeight();
        float ndcY = FirstPersonRenderMath.projectNdcY(
                FirstPersonRenderMath.cameraProjection(Minecraft.getInstance().gameRenderer.mainCamera()),
                RenderSystem.getModelViewMatrixCopy(), pose, localY);
        return (1.0f - ndcY) * height / 2.0f;
    }

    private static void renderBox(VertexConsumer consumer, Matrix4f pose, float yOffset, int color, float scale) {
        int a = color >>> 24 & 0xFF;
        int r = color >>> 16 & 0xFF;
        int g = color >>> 8 & 0xFF;
        int b = color & 0xFF;

        float halfSize = HALF_SIZE * scale;
        float left = -halfSize;
        float right = halfSize;
        float top = yOffset - halfSize;
        float bottom = yOffset + halfSize;

        quad(consumer, pose, left, top, right, top + LINE_WIDTH, r, g, b, a);
        quad(consumer, pose, left, bottom - LINE_WIDTH, right, bottom, r, g, b, a);
        quad(consumer, pose, left, top, left + LINE_WIDTH, bottom, r, g, b, a);
        quad(consumer, pose, right - LINE_WIDTH, top, right, bottom, r, g, b, a);
    }

    private static void quad(VertexConsumer consumer, Matrix4f pose, float minX, float minY, float maxX, float maxY,
                             int r, int g, int b, int a) {
        consumer.addVertex(pose, minX, minY, 0.0f).setColor(r, g, b, a).setUv(0.0f, 0.0f).setLight(FULL_BRIGHT);
        consumer.addVertex(pose, minX, maxY, 0.0f).setColor(r, g, b, a).setUv(0.0f, 1.0f).setLight(FULL_BRIGHT);
        consumer.addVertex(pose, maxX, maxY, 0.0f).setColor(r, g, b, a).setUv(1.0f, 1.0f).setLight(FULL_BRIGHT);
        consumer.addVertex(pose, maxX, minY, 0.0f).setColor(r, g, b, a).setUv(1.0f, 0.0f).setLight(FULL_BRIGHT);
    }
}
