package com.tacz.guns.client.renderer.scope;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.gizmos.DrawableGizmoPrimitives;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import net.minecraft.client.resources.model.sprite.SpriteGetter;
import net.minecraft.client.resources.model.sprite.SpriteId;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Unit;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * M102：热成像几何截留器。
 *
 * <p>26.3 把实体渲染拆成 extract / submit 两阶段。{@link com.tacz.guns.mixin.client.EntityRenderDispatcherMixin}
 * 在 extract 阶段用 {@code ThermalImagingHelper.isHeatSource} 判定热源并把标记写进 renderState；
 * 在 submit 阶段，本类提供一个 {@link #wrap(SubmitNodeCollector)} 委托包装：
 * 所有调用正常转发给原 collector（主场景渲染不受影响），热源实体的几何额外投进独立
 * {@link SubmitNodeStorage}，由后续离线 pass 重绘成温度灰度。
 *
 * <p>这是 1.21.1 {@code MultiBufferSource} 包装（A-reference
 * {@code ScopeThermalRenderer.wrap} / {@code EntityRenderDispatcherMixin}）的 26.3 等价物。
 */
@OnlyIn(Dist.CLIENT)
public final class ThermalCapture {
    private static boolean capturing;
    private static SubmitNodeStorage heatStorage;

    private ThermalCapture() {
    }

    /** 当前是否处于热成像采集帧（仅 ADS + 热成像瞄具时开启）。 */
    public static boolean isCapturing() {
        return capturing;
    }

    /** 帧首调用：开/关采集并准备独立 storage。 */
    public static void beginFrame(boolean enabled) {
        if (enabled != capturing && Boolean.getBoolean("tacz.dev.thermalScope")) {
            com.tacz.guns.GunMod.LOGGER.info("[M102] thermal capture {}", enabled ? "ON" : "off");
        }
        capturing = enabled;
        heatStorage = enabled ? new SubmitNodeStorage() : null;
    }

    /** 取本帧收集到的热源几何 storage；未采集返回 null。 */
    public static @Nullable SubmitNodeStorage heatStorage() {
        return heatStorage;
    }

    /**
     * 若 {@code heat} 为真且当前在采集，返回一个 tee collector：所有方法委托 {@code delegate}，
     * 且把 {@code submitModel} / {@code submitCustomGeometry} 额外投进 {@link #heatStorage}。
     * 否则原样返回 {@code delegate}（零开销）。
     */
    public static SubmitNodeCollector wrap(SubmitNodeCollector delegate, boolean heat) {
        if (!capturing || !heat || heatStorage == null) {
            return delegate;
        }
        return new TeeCollector(delegate, heatStorage);
    }

    /** 委托包装：默认全转发，仅两处几何提交做双写。 */
    private static final class TeeCollector implements SubmitNodeCollector {
        private final SubmitNodeCollector delegate;
        private final SubmitNodeStorage heat;

        TeeCollector(SubmitNodeCollector delegate, SubmitNodeStorage heat) {
            this.delegate = delegate;
            this.heat = heat;
        }

        @Override
        public OrderedSubmitNodeCollector order(int order) {
            // 主链路照常返回 delegate 的 ordered 视图；热成像几何统一进同一 storage，不保留 order。
            this.delegate.order(order);
            return this;
        }

        @Override
        public void submitShadow(PoseStack p, float r, List<EntityRenderState.ShadowPiece> pieces) {
            delegate.submitShadow(p, r, pieces);
        }

        @Override
        public void submitNameTag(PoseStack p, @Nullable Vec3 a, int o, Component n, boolean s, int l, CameraRenderState c) {
            delegate.submitNameTag(p, a, o, n, s, l, c);
        }

        @Override
        public void submitText(PoseStack p, float x, float y, FormattedCharSequence s, boolean d,
                               Font.DisplayMode m, int l, int c, int b, int o) {
            delegate.submitText(p, x, y, s, d, m, l, c, b, o);
        }

        @Override
        public void submitTextBackground(PoseStack p, float x0, float y0, float x1, float y1,
                                         int c, Font.DisplayMode m, int l) {
            delegate.submitTextBackground(p, x0, y0, x1, y1, c, m, l);
        }

        @Override
        public void submitFlame(PoseStack p, EntityRenderState s, Quaternionf r) {
            delegate.submitFlame(p, s, r);
        }

        @Override
        public void submitLeash(PoseStack p, EntityRenderState.LeashState l) {
            delegate.submitLeash(p, l);
        }

        @Override
        public <S> void submitModel(Model<? super S> model, S state, PoseStack p, RenderType rt,
                                    int light, int overlay, int tinted, @Nullable UvMapping uv, int outline) {
            delegate.submitModel(model, state, p, rt, light, overlay, tinted, uv, outline);
            // 双写：热源几何也投进热 storage，但换成温度 RenderType（白剪影）。
            RenderType heatType = ThermalRenderer.renderType();
            if (heatType != null) {
                heat.submitModel(model, state, p, heatType, light, overlay, tinted, uv, outline);
            }
        }

        @Override
        public <S> void submitCrumblingOverlay(Model<? super S> model, S state, PoseStack p, RenderType rt,
                                               int light, int overlay, int tinted,
                                               ModelFeatureRenderer.CrumblingOverlay crumbling) {
            delegate.submitCrumblingOverlay(model, state, p, rt, light, overlay, tinted, crumbling);
        }

        @Override
        public void submitMovingBlock(PoseStack p, MovingBlockRenderState s, int outline) {
            delegate.submitMovingBlock(p, s, outline);
        }

        @Override
        public void submitBlockModel(PoseStack p, RenderType rt, List<BlockStateModelPart> parts,
                                     int[] tints, int light, int overlay, int outline) {
            delegate.submitBlockModel(p, rt, parts, tints, light, overlay, outline);
        }

        @Override
        public void submitBreakingBlockModel(PoseStack p, List<BlockStateModelPart> parts,
                                             int progress, boolean translucent) {
            delegate.submitBreakingBlockModel(p, parts, progress, translucent);
        }

        @Override
        public void submitShapeOutline(PoseStack p, VoxelShape shape, RenderType rt,
                                       int color, float width, boolean afterTerrain) {
            delegate.submitShapeOutline(p, shape, rt, color, width, afterTerrain);
        }

        @Override
        public void submitItem(PoseStack p, ItemDisplayContext ctx, int light, int overlay, int outline,
                               int[] tints, ItemQuads quads, ItemStackRenderState.FoilType foil) {
            delegate.submitItem(p, ctx, light, overlay, outline, tints, quads, foil);
        }

        @Override
        public void submitCustomGeometry(PoseStack p, RenderType rt, CustomGeometryRenderer geometry) {
            delegate.submitCustomGeometry(p, rt, geometry);
            RenderType heatType = ThermalRenderer.renderType();
            if (heatType != null) {
                heat.submitCustomGeometry(p, heatType, geometry);
            }
        }

        @Override
        public void submitQuadParticleGroup(QuadParticleRenderState particles) {
            delegate.submitQuadParticleGroup(particles);
        }

        @Override
        public void submitGizmoPrimitives(DrawableGizmoPrimitives.Group g, CameraRenderState c, boolean onTop) {
            delegate.submitGizmoPrimitives(g, c, onTop);
        }
    }
}
