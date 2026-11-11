package com.tacz.guns.client.util;

import net.minecraft.client.Camera;
import org.joml.*;

import java.lang.Math;

/** CPU conversions for the hand pose and ModelView matrices split by Minecraft 1.21.1. */
public final class FirstPersonRenderMath {
    private FirstPersonRenderMath() {
    }

    /** Extracts a node's origin in view space without changing either render matrix. */
    public static Vector3f viewPosition(Matrix4fc modelView, Matrix4fc pose) {
        return viewPose(modelView, pose).getTranslation(new Vector3f());
    }

    /** The complete CPU view transform; normal geometry still uses the original pose in its shader. */
    public static Matrix4f viewPose(Matrix4fc modelView, Matrix4fc pose) {
        return new Matrix4f(modelView).mul(pose);
    }

    /**
     * 26.3 不再暴露 {@code RenderSystem.getProjectionMatrix()}（投影只以 GPU buffer 形式存在）。
     * 相机内部持有投影，可用 {@code P*VR} 与 {@code VR} 反推出 {@code P}：
     * {@code (P*VR) * VR⁻¹ = P}。
     *
     * <p>注意：这里拿到的是<b>相机</b>投影，不含 {@code GameRenderer} 叠加的视角 bob /
     * 卡顿补偿；旧代码取的是含 bob 的 level 投影，因此走路镜头晃动时测距框会有极轻微
     * 纵向偏移（记入语义降级清单）。
     */
    public static Matrix4f cameraProjection(Camera camera) {
        Matrix4f viewRotation = camera.getViewRotationMatrix(new Matrix4f());
        Matrix4f viewRotationProjection = camera.getViewRotationProjectionMatrix(new Matrix4f());
        return viewRotationProjection.mul(viewRotation.invert());
    }

    /** Projects a point on a node's local Y axis with the same matrices used by its shader. */
    public static float projectNdcY(Matrix4fc projection, Matrix4fc modelView, Matrix4fc pose, float localY) {
        Vector4f point = new Vector4f(0.0f, localY, 0.0f, 1.0f);
        point.mul(pose).mul(modelView).mul(projection);
        if (point.w() <= 0.0f) {
            return Float.NaN;
        }
        return point.y() / point.w();
    }

    /** Converts view-space vertices to the space expected before the shader applies ModelView. */
    public static Matrix4f viewToRender(Matrix4fc modelView) {
        return new Matrix4f(modelView).invert();
    }

    /** Matches the muzzle's hand-FOV screen position under the world FOV, preserving its depth. */
    public static Vector3f muzzleOffset(Matrix4fc modelView, Matrix4fc pose, double itemFov, double worldFov) {
        Vector3f position = viewPosition(modelView, pose);
        double itemTan = Math.tan(Math.toRadians(itemFov) / 2);
        double worldTan = Math.tan(Math.toRadians(worldFov) / 2);
        float lateral = itemTan > 1.0e-6 ? (float) (worldTan / itemTan) : 1.0f;
        return position.mul(lateral, lateral, 1.0f);
    }

    /** Camera.rotation() maps view-space offsets to world directions, including camera roll. */
    public static Vector3f worldOffset(Quaternionfc cameraRotation, Vector3fc viewOffset) {
        return cameraRotation.transform(viewOffset, new Vector3f());
    }

    /** Camera-relative world transform for smoke positions and velocity, with FOV applied in view space. */
    public static Matrix4f worldParticlePose(Matrix4fc modelView, Matrix4fc pose,
                                             Quaternionfc cameraRotation, float handToWorldRatio) {
        float lateral = Float.isFinite(handToWorldRatio) && handToWorldRatio > 1.0e-4f
                ? 1.0f / handToWorldRatio : 1.0f;
        return new Matrix4f().rotation(cameraRotation).scale(lateral, lateral, 1.0f).mul(modelView).mul(pose);
    }

}
