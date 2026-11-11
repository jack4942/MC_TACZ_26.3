package com.tacz.guns.client.renderer.scope;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.commands.RenderPass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Consumer;

/**
 * 在 26.3 的两阶段渲染下「自己控制绘制顺序」的最小通道。
 *
 * <p>为什么需要它：内置提交通道会把同一个阶段里的几何按 {@code RenderType} 装进
 * {@code HashMap} 再下发（见 {@code SimpleFeatureRenderPhase#sortFeatureInto}），
 * 因此「先写模板值，再读模板值」这种跨渲染类型的顺序**无法用一次提交表达**。
 * 但原版自己是「一个 {@code SubmitNodeStorage} → 一个 {@code PreparedFrame} →
 * 一个 {@code RenderPass}」直连的（{@code GameRenderer} 的 "Item in hand" pass），
 * 于是我们可以反过来用：**一段几何 = 一个 storage = 一个 frame = 一个 pass**，
 * 段序由调用方代码决定，状态由该段 {@code RenderType} 的 pipeline 声明。
 *
 * <p>附件用 {@code Optional.empty()}（load 而非 clear），所以多个 pass 可以依次
 * 叠加在同一个主目标上，这正是旧代码 {@code stencilFunc/stencilOp} 交错的等价物。
 */
@OnlyIn(Dist.CLIENT)
public final class ScopePass {
    private static FeatureRenderDispatcher dispatcher;

    private ScopePass() {
    }

    private static FeatureRenderDispatcher dispatcher() {
        if (dispatcher == null) {
            Minecraft minecraft = Minecraft.getInstance();
            dispatcher = new FeatureRenderDispatcher(
                    minecraft.gameRenderer.renderBuffers(),
                    minecraft.getModelManager(),
                    minecraft.getAtlasManager(),
                    minecraft.font,
                    minecraft.gameRenderer.gameRenderState());
        }
        return dispatcher;
    }

    public static void close() {
        if (dispatcher != null) {
            dispatcher.close();
            dispatcher = null;
        }
    }

    /**
     * 把一段几何提交成独立的一帧独立的一个 pass，绘制到主渲染目标（颜色/深度均保留）。
     *
     * @param submitter 往给定 collector 里提交几何；渲染类型决定这一段的混合/深度/模板状态
     * @return 是否真的执行了（主目标不可用或深度附件缺失时返回 false，调用方应退化处理）
     */
    public static boolean renderSegment(String label, Consumer<SubmitNodeCollector> submitter) {
        Minecraft minecraft = Minecraft.getInstance();
        RenderTarget main = minecraft.gameRenderer.mainRenderTarget();
        if (main.getColorTextureView() == null) {
            return false;
        }

        SubmitNodeStorage storage = new SubmitNodeStorage();
        submitter.accept(storage);

        try (FeatureRenderDispatcher.PreparedFrame frame = dispatcher().prepareFrame(storage);
             RenderPass pass = RenderSystem.getDevice()
                     .createCommandEncoder()
                     .createRenderPass(() -> "tacz:scope/" + label,
                             main.getColorTextureView(), Optional.empty(),
                             main.getDepthTextureView(), OptionalDouble.empty())) {
            RenderSystem.bindDefaultUniforms(pass);
            FeatureRenderDispatcher.renderAllFeatures(pass, frame);
        }
        return true;
    }

    /**
     * 便利重载：单条 {@code submitCustomGeometry} 的段落。
     */
    public static boolean renderGeometry(String label, PoseStack poseStack, RenderType renderType,
                                         SubmitNodeCollector.CustomGeometryRenderer geometry) {
        return renderSegment(label, collector -> collector.submitCustomGeometry(poseStack, renderType, geometry));
    }
}
