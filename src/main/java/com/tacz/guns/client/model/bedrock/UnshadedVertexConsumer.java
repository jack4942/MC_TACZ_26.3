package com.tacz.guns.client.model.bedrock;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Matrix3f;

public final class UnshadedVertexConsumer implements VertexConsumer {
    private static final float FALLBACK_NORMAL_X = 0.0F;
    private static final float FALLBACK_NORMAL_Y = 1.0F;
    private static final float FALLBACK_NORMAL_Z = 0.0F;

    private final VertexConsumer delegate;
    private final float normalX;
    private final float normalY;
    private final float normalZ;

    private UnshadedVertexConsumer(VertexConsumer delegate) {
        // M60 / 真降级：1.21.1 的 RenderSystem.shaderLightDirections 是 CPU 侧
        // Vector3f[2]，可用 mixin @Accessor 取出主光方向并把法线对准它，让
        // minecraft_mix_light 截到满亮度。26.3 已改成 GpuBufferSlice（"Lighting"
        // UBO），只有 RenderSystem#getShaderLights() 返回不透明 GPU 切片，CPU 侧
        // 拿不回方向向量，因此这里固定用 +Y 法线（与 wrapFixedNormal 一致）。
        // 影响：Bedrock 无光模型不再跟随动态光方向；形状/贴图/颜色不受影响。
        this(delegate, FALLBACK_NORMAL_X, FALLBACK_NORMAL_Y, FALLBACK_NORMAL_Z);
    }

    private UnshadedVertexConsumer(VertexConsumer delegate, float normalX, float normalY, float normalZ) {
        this.delegate = delegate;
        this.normalX = normalX;
        this.normalY = normalY;
        this.normalZ = normalZ;
    }

    public static VertexConsumer wrap(VertexConsumer consumer) {
        if (consumer instanceof UnshadedVertexConsumer) {
            return consumer;
        }
        return new UnshadedVertexConsumer(consumer);
    }

    public static VertexConsumer wrapFixedNormal(VertexConsumer consumer) {
        return new UnshadedVertexConsumer(consumer,
                FALLBACK_NORMAL_X, FALLBACK_NORMAL_Y, FALLBACK_NORMAL_Z);
    }

    public VertexConsumer getDelegate() {
        return delegate;
    }

    public Matrix3f createNormalMatrix() {
        // Accelerated meshes store +Y as their canonical unshaded normal. The second matrix column
        // maps that normal to the shader light direction captured for this render call.
        return new Matrix3f()
                .m10(normalX)
                .m11(normalY)
                .m12(normalZ);
    }

    @Override
    public VertexConsumer addVertex(float x, float y, float z) {
        delegate.addVertex(x, y, z);
        return this;
    }

    @Override
    public VertexConsumer setColor(int color) {
        delegate.setColor(color);
        return this;
    }

    @Override
    public VertexConsumer setColor(int red, int green, int blue, int alpha) {
        delegate.setColor(red, green, blue, alpha);
        return this;
    }

    @Override
    public VertexConsumer setUv(float u, float v) {
        delegate.setUv(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv1(int u, int v) {
        delegate.setUv1(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv2(int u, int v) {
        delegate.setUv2(u, v);
        return this;
    }

    @Override
    public VertexConsumer setUv3(float u, float v) {
        delegate.setUv3(u, v);
        return this;
    }

    @Override
    public VertexConsumer setLineWidth(float width) {
        delegate.setLineWidth(width);
        return this;
    }

    @Override
    public VertexConsumer setNormal(float x, float y, float z) {
        delegate.setNormal(normalX, normalY, normalZ);
        return this;
    }

}
