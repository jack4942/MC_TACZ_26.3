package com.tacz.guns.client.renderer.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.block.TargetBlock;
import com.tacz.guns.block.entity.TargetBlockEntity;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.config.client.RenderConfig;
import net.minecraft.client.renderer.PlayerSkinRenderCache;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

public class TargetRenderer implements BlockEntityRenderer<TargetBlockEntity, TargetRenderer.State> {
    private static final String UPPER_NAME = "target_upper";
    private static final String HEAD_NAME = "head";

    private final PlayerSkinRenderCache skinRenderCache;

    public TargetRenderer(BlockEntityRendererProvider.Context context) {
        this.skinRenderCache = context.playerSkinRenderCache();
    }

    public static Optional<BedrockModel> getModel() {
        return InternalAssetLoader.getBedrockModel(InternalAssetLoader.TARGET_MODEL_LOCATION);
    }

    /** 26.3 的 BER 状态：{@code submit} 阶段拿不到 {@code BlockEntity}，摆动角度与头颅皮肤都要先算好。 */
    public static class State extends BlockEntityRenderState {
        public @Nullable Direction facing;
        public float rotationDegrees;
        public @Nullable Identifier skin;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(TargetBlockEntity blockEntity, State state, float partialTick,
                                   Vec3 cameraPosition, ModelFeatureRenderer.CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(blockEntity, state, partialTick, cameraPosition, breakProgress);
        state.facing = blockEntity.getBlockState().getValue(TargetBlock.FACING);
        state.rotationDegrees = -Mth.lerp(partialTick, blockEntity.oRot, blockEntity.rot);
        // 头颅皮肤：26.3 用 PlayerSkinRenderCache 从 ResolvableProfile 取（旧的 SkinManager#getInsecureSkin 已移除）
        state.skin = blockEntity.getOwner() == null
                ? null
                : this.skinRenderCache.getOrDefault(blockEntity.getOwner()).playerSkin().body().texturePath();
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        Optional<BedrockModel> optional = getModel();
        if (optional.isEmpty() || state.facing == null) {
            return;
        }
        BedrockModel model = optional.get();
        BedrockPart headModel = model.getNode(HEAD_NAME);
        BedrockPart upperModel = model.getNode(UPPER_NAME);
        if (upperModel != null) {
            upperModel.xRot = (float) Math.toRadians(state.rotationDegrees);
        }
        if (headModel != null) {
            headModel.visible = false;
        }

        poseStack.pushPose();
        poseStack.translate(0.5, 0.225, 0.5);
        poseStack.rotate(Axis.YN.rotationDegrees(state.facing.get2DDataValue() * 90));
        poseStack.rotate(Axis.ZN.rotationDegrees(180));
        poseStack.translate(0, -1.275, 0.0125);

        RenderType bodyType = RenderTypes.entityTranslucent(InternalAssetLoader.TARGET_TEXTURE_LOCATION);
        model.submit(poseStack, ItemDisplayContext.NONE, bodyType, state.lightCoords, OverlayTexture.NO_OVERLAY, collector);

        if (headModel != null && state.skin != null) {
            poseStack.translate(0, 1.25, 0);
            poseStack.rotate(Axis.XP.rotationDegrees(state.rotationDegrees));
            headModel.visible = true;
            RenderType skullType = RenderTypes.entityCutout(state.skin);
            collector.submitCustomGeometry(poseStack, skullType, (pose, buffer) -> {
                boolean previous = headModel.visible;
                headModel.visible = true;
                headModel.compileTree(BedrockRenderContext.newStack(pose), buffer, state.lightCoords, OverlayTexture.NO_OVERLAY,
                        1.0F, 1.0F, 1.0F, 1.0F);
                headModel.visible = previous;
            });
        }
        poseStack.popPose();
    }

    @Override
    public int getViewDistance() {
        return RenderConfig.TARGET_RENDER_DISTANCE.get();
    }

    @Override
    public boolean shouldRenderOffScreen() {
        return true;
    }

    @Override
    public @NotNull AABB getRenderBoundingBox(TargetBlockEntity blockEntity) {
        Vec3 pos = Vec3.atBottomCenterOf(blockEntity.getBlockPos());
        return new AABB(pos.add(-2, 0, -2), pos.add(2, 2, 2));
    }
}
