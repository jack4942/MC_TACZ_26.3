package com.tacz.guns.client.renderer.scope;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.tacz.guns.GunMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Vector4f;
import org.joml.Vector4fc;

import java.util.Optional;
import java.util.OptionalDouble;

/**
 * M102：真·实体热成像的离屏渲染器。
 *
 * <p>把 {@link ThermalCapture} 收集到的热源几何（已换温度 RenderType）画进一张独立 RGBA8 target，
 * 得到「热源=白、其余=透明」的二值 silhouette，供镜片合成当第二 sampler 采样。
 * 结构照抄原版 entity outline（自建 target + RenderPass + FeatureRenderDispatcher），
 * 管线基于 {@code ENTITY_CUTOUT} 换自研白色片元着色器（顶点格式 DefaultVertexFormat.ENTITY 不变）。
 */
@OnlyIn(Dist.CLIENT)
public final class ThermalRenderer {
    private static final Vector4fc ZERO_CLEAR_COLOR = new Vector4f(0.0F);
    private static final Identifier THERMAL_FRAGMENT =
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "core/scope_thermal_entity");
    private static final Identifier WHITE =
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/scope/white.png");

    private static final RenderPipeline THERMAL_PIPELINE = RenderPipelines.ENTITY_CUTOUT.toBuilder()
            .withLocation("pipeline/tacz_thermal_entity")
            .withFragmentShader(THERMAL_FRAGMENT)
            // 离屏 target 无 depth 附件：移除整个 depth-stencil 状态（wantsDepthTexture 只看非 null）。
            .withDepthStencilState(java.util.Optional.empty())
            .build();

    private static RenderType thermalRenderType;

    private static TextureTarget thermalTarget;

    private ThermalRenderer() {
    }

    /** 温度 RenderType（白剪影）；在任何实体几何提交前已初始化。 */
    public static RenderType renderType() {
        if (thermalRenderType == null) {
            thermalRenderType = RenderType.create("tacz:thermal_entity",
                    RenderSetup.builder(THERMAL_PIPELINE)
                            .withTexture("Sampler0", WHITE)
                            .useOverlay()
                            .useLightmap()
                            .setOutline(RenderSetup.OutlineProperty.NONE)
                            .createRenderSetup());
        }
        return thermalRenderType;
    }

    /**
     * 把本帧热源几何画进离屏 target。返回是否真的绘制过（无几何/主目标不可用时 false）。
     */
    public static boolean render(SubmitNodeStorage heatStorage) {
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.gameRenderer == null ? null : minecraft.gameRenderer.mainRenderTarget();
        if (main == null || heatStorage == null) {
            return false;
        }
        int width = main.width;
        int height = main.height;
        if (thermalTarget == null) {
            thermalTarget = new TextureTarget("tacz_thermal", width, height, GpuFormat.RGBA8_UNORM, null);
        } else if (thermalTarget.width != width || thermalTarget.height != height) {
            thermalTarget.resize(width, height);
        }

        try (FeatureRenderDispatcher.PreparedFrame frame = ScopePass.prepare(heatStorage);
             RenderPass pass = RenderSystem.getDevice()
                     .createCommandEncoder()
                     .createRenderPass(() -> "tacz:thermal",
                             thermalTarget.getColorTextureView(),
                             Optional.of(ZERO_CLEAR_COLOR), null, OptionalDouble.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            FeatureRenderDispatcher.renderAllFeatures(pass, frame);
        }
        return true;
    }

    /** 热成像纹理 view；未就绪返回 null。 */
    public static GpuTextureView view() {
        return thermalTarget == null ? null : thermalTarget.getColorTextureView();
    }

    /** 采样器（线性，钳边）。 */
    public static GpuSampler sampler() {
        return RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
    }

    public static void close() {
        if (thermalTarget != null) {
            thermalTarget.destroyBuffers();
            thermalTarget = null;
        }
    }
}
