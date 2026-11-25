/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port (M76):
 *   - RenderSystem#getModelViewMatrix -> getModelViewMatrixCopy
 *   - VertexConsumer#addVertex(Matrix4f, ...) overload is gone in 26.3;
 *     positions are transformed on the CPU and submitted through the
 *     11-argument addVertex(x,y,z,argb,u,v,overlay,light,nx,ny,nz).
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.render;

import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.ParticleAppearanceBillboard;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleInstance;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.util.ARGB;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import org.jetbrains.annotations.Nullable;

/** Billboard quad 构建工具（26.3 两阶段版）。 */
public final class BillboardHelper {

    private static final Matrix4f TEMP_POSE = new Matrix4f();
    private static final Vector4f TEMP_VIEW_POS = new Vector4f();
    private static final Vector3f TEMP_AXIS_X = new Vector3f();
    private static final Vector3f TEMP_AXIS_Y = new Vector3f();
    private static final Vector3f TEMP_DIR = new Vector3f();
    private static final Vector4f TEMP_VERTEX = new Vector4f();
    /** M131 dev：billboard 坐标诊断计数（`-Dtacz.dev.billboardDiag=true` 才写入）。 */
    private static int devLogged;

    private static String fmt(float value) {
        return String.format("%.4f", value);
    }

    private BillboardHelper() {}

    /**
     * 渲染一个局部空间粒子的 billboard quad。
     * 顶点在视图空间构造，再乘 {@code inverse(modelView)} 交回着色器。
     */
    public static void renderBillboard(ParticleInstance particle, VertexConsumer consumer, int light,
                                        ParticleAppearanceBillboard.FaceCameraMode mode,
                                        Matrix4f emitterTransform,
                                        boolean localPos, boolean localRot,
                                        float cameraPitch, float cameraRoll,
                                        @Nullable Matrix4f cameraRotation,
                                        Matrix4f modelView, Matrix4f pose, Matrix4f basePose) {
        // M131：发射器变换是**枪体模型局部空间**的（MuzzleParticleManager 里
        // basePoseInv × muzzleView）。视图空间必须先把 basePose 乘回去，否则
        // 枪口坐标会被当成视图坐标 —— 实测火光落在 y=0.98（屏幕上方之外）。
        // submissionPose 仍然只撤销 modelView：提交 pose 是单位矩阵，
        // shader 最终得到 modelView × basePose × emitterTransform × particle。
        Matrix4f viewPose = BillboardTransforms.viewPose(modelView, basePose).mul(pose);

        Matrix4f effectivePose;
        if (localPos && !particle.fpDetached) {
            effectivePose = TEMP_POSE.set(viewPose).mul(emitterTransform);
        } else {
            effectivePose = viewPose;
        }

        TEMP_VIEW_POS.set(particle.x, particle.y, particle.z, 1);
        effectivePose.transform(TEMP_VIEW_POS);

        float scale = particle.spawnScale;
        float hw = particle.width * scale;
        float hh = particle.height * scale;

        float velX = particle.vx, velY = particle.vy, velZ = particle.vz;
        Matrix4f velPose = (localRot && !particle.fpDetached) ? effectivePose : viewPose;

        Vector3f axisX = TEMP_AXIS_X.set(1, 0, 0);
        Vector3f axisY = TEMP_AXIS_Y.set(0, 1, 0);
        applyBillboardAxes(axisX, axisY, mode, velX, velY, velZ, velPose, viewPose, cameraPitch, cameraRoll);

        if (particle.rotation != 0) {
            float rad = (float) Math.toRadians(particle.rotation);
            float cos = (float) Math.cos(rad);
            float sin = (float) Math.sin(rad);
            float ax = axisX.x, ay = axisX.y, az = axisX.z;
            float bx = axisY.x, by = axisY.y, bz = axisY.z;
            axisX.set(ax * cos + bx * sin, ay * cos + by * sin, az * cos + bz * sin);
            axisY.set(-ax * sin + bx * cos, -ay * sin + by * cos, -az * sin + bz * cos);
        }

        float cx = TEMP_VIEW_POS.x, cy = TEMP_VIEW_POS.y, cz = TEMP_VIEW_POS.z;
        Matrix4f submissionPose = BillboardTransforms.viewToRender(modelView);
        if (Boolean.getBoolean("tacz.dev.billboardDiag") && devLogged++ < 12) {
            com.tacz.guns.GunMod.LOGGER.info(
                    "[M131] billboard viewPos=({},{},{}) size=({},{}) spawnScale={} "
                            + "modelViewT=({},{},{}) poseT=({},{},{}) emitterT=({},{},{})",
                    fmt(cx), fmt(cy), fmt(cz), fmt(hw), fmt(hh), fmt(particle.spawnScale),
                    fmt(modelView.m30()), fmt(modelView.m31()), fmt(modelView.m32()),
                    fmt(pose.m30()), fmt(pose.m31()), fmt(pose.m32()),
                    fmt(emitterTransform.m30()), fmt(emitterTransform.m31()), fmt(emitterTransform.m32()));
        }

        vertex(consumer, submissionPose, light, particle,
                cx - axisX.x * hw - axisY.x * hh, cy - axisX.y * hw - axisY.y * hh, cz - axisX.z * hw - axisY.z * hh,
                particle.u0, particle.v1);
        vertex(consumer, submissionPose, light, particle,
                cx - axisX.x * hw + axisY.x * hh, cy - axisX.y * hw + axisY.y * hh, cz - axisX.z * hw + axisY.z * hh,
                particle.u0, particle.v0);
        vertex(consumer, submissionPose, light, particle,
                cx + axisX.x * hw + axisY.x * hh, cy + axisX.y * hw + axisY.y * hh, cz + axisX.z * hw + axisY.z * hh,
                particle.u1, particle.v0);
        vertex(consumer, submissionPose, light, particle,
                cx + axisX.x * hw - axisY.x * hh, cy + axisX.y * hw - axisY.y * hh, cz + axisX.z * hw - axisY.z * hh,
                particle.u1, particle.v1);
    }

    private static void vertex(VertexConsumer consumer, Matrix4f pose, int light, ParticleInstance particle,
                                float x, float y, float z, float u, float v) {
        TEMP_VERTEX.set(x, y, z, 1.0F).mul(pose);
        consumer.addVertex(TEMP_VERTEX.x(), TEMP_VERTEX.y(), TEMP_VERTEX.z(),
                ARGB.colorFromFloat(particle.a, particle.r, particle.g, particle.b),
                u, v, OverlayTexture.NO_OVERLAY, light, 0.0F, 1.0F, 0.0F);
    }

    private static void applyBillboardAxes(Vector3f axisX, Vector3f axisY,
                                            ParticleAppearanceBillboard.FaceCameraMode mode,
                                            float velX, float velY, float velZ,
                                            Matrix4f velPose, Matrix4f viewPose,
                                            float cameraPitch, float cameraRoll) {
        switch (mode) {
            case ROTATE_XYZ, LOOKAT_XYZ -> {
                axisX.set(1, 0, 0);
                axisY.set(0, 1, 0);
            }
            case ROTATE_Y, LOOKAT_Y -> {
                float cosPitch = (float) Math.cos(cameraPitch);
                float sinPitch = (float) Math.sin(cameraPitch);
                float ax = 1, ay = 0;
                float bx = 0, by = cosPitch, bz = -sinPitch;

                if (cameraRoll != 0) {
                    float cosRoll = (float) Math.cos(cameraRoll);
                    float sinRoll = (float) Math.sin(cameraRoll);
                    axisX.set(ax * cosRoll + bx * sinRoll, ay * cosRoll + by * sinRoll, bz * sinRoll);
                    axisY.set(-ax * sinRoll + bx * cosRoll, -ay * sinRoll + by * cosRoll, bz * cosRoll);
                } else {
                    axisX.set(ax, ay, 0);
                    axisY.set(bx, by, bz);
                }
            }
            case LOOKAT_DIRECTION -> {
                transformDirection(TEMP_DIR, velPose, velX, velY, velZ);
                float velLen = TEMP_DIR.length();
                if (velLen > 0.0001f) {
                    TEMP_DIR.normalize();
                    float upX = -TEMP_DIR.y, upY = TEMP_DIR.x, upZ = 0;
                    float upLen = (float) Math.sqrt(upX * upX + upY * upY);
                    if (upLen > 0.0001f) {
                        axisX.set(TEMP_DIR);
                        axisY.set(upX / upLen, upY / upLen, upZ / upLen);
                    }
                }
            }
            case DIRECTION_X -> {
                transformDirection(axisX, viewPose, 0, 0, 1);
                axisX.normalize();
                transformDirection(axisY, viewPose, 0, 1, 0);
                axisY.normalize();
            }
            case DIRECTION_Y -> {
                transformDirection(axisX, viewPose, 1, 0, 0);
                axisX.normalize();
                transformDirection(axisY, viewPose, 0, 0, 1);
                axisY.normalize();
            }
            case DIRECTION_Z -> {
                transformDirection(axisX, viewPose, 1, 0, 0);
                axisX.normalize();
                transformDirection(axisY, viewPose, 0, 1, 0);
                axisY.normalize();
            }
            default -> {
            }
        }
    }

    private static void transformDirection(Vector3f dest, Matrix4f pose, float x, float y, float z) {
        dest.set(
                pose.m00() * x + pose.m10() * y + pose.m20() * z,
                pose.m01() * x + pose.m11() * y + pose.m21() * z,
                pose.m02() * x + pose.m12() * y + pose.m22() * z
        );
    }
}
