package com.tacz.guns.client.renderer.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.block.TargetBlock;
import com.tacz.guns.block.entity.StatueBlockEntity;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.util.time.GunTime;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

public class StatueRenderer implements BlockEntityRenderer<StatueBlockEntity, StatueRenderer.State> {
    private final ItemModelResolver itemModelResolver;

    public StatueRenderer(BlockEntityRendererProvider.Context context) {
        this.itemModelResolver = context.itemModelResolver();
    }

    public static Optional<BedrockModel> getModel() {
        return InternalAssetLoader.getBedrockModel(InternalAssetLoader.STATUE_MODEL_LOCATION);
    }

    public static class State extends BlockEntityRenderState {
        public @Nullable Direction facing;
        public @Nullable RenderType renderType;
        public @Nullable ItemStackRenderState gunItem;
        /** 枪械上下浮动量：旧实现每帧按时间算，现在在 extract 阶段定下来。 */
        public float gunBobOffset;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(StatueBlockEntity blockEntity, State state, float partialTick,
                                   Vec3 cameraPosition, ModelFeatureRenderer.CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(blockEntity, state, partialTick, cameraPosition, breakProgress);
        if (blockEntity.getLevel() == null) {
            state.renderType = null;
            state.gunItem = null;
            return;
        }
        state.facing = blockEntity.getBlockState().getValue(TargetBlock.FACING);
        state.renderType = RenderConfig.BLOCK_ENTITY_TRANSLUCENT.get()
                ? RenderTypes.entityTranslucent(getTextureLocation())
                : RenderTypes.entityCutout(getTextureLocation());
        state.gunBobOffset = (float) (Math.sin(GunTime.nowMillis() / 500.0) * 0.1);

        ItemStack stack = blockEntity.getGunItem();
        if (stack.isEmpty()) {
            state.gunItem = null;
        } else {
            ItemStackRenderState itemState = new ItemStackRenderState();
            this.itemModelResolver.updateForTopItem(itemState, stack, ItemDisplayContext.FIXED,
                    blockEntity.getLevel(), null, 0);
            state.gunItem = itemState;
        }
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.facing == null || state.renderType == null) {
            return;
        }
        Optional<BedrockModel> optional = getModel();
        if (optional.isEmpty()) {
            return;
        }
        BedrockModel model = optional.get();

        poseStack.pushPose();
        poseStack.translate(0.5, 1.5, 0.5);
        poseStack.rotate(Axis.YN.rotationDegrees((state.facing.get2DDataValue() + 2) % 4 * 90));
        poseStack.rotate(Axis.ZN.rotationDegrees(180));

        model.submit(poseStack, ItemDisplayContext.NONE, state.renderType, state.lightCoords, OverlayTexture.NO_OVERLAY, collector);

        if (state.gunItem != null) {
            poseStack.scale(0.5f, 0.5f, 0.5f);
            poseStack.translate(0, -0.875, -1.2);
            poseStack.rotate(Axis.ZP.rotationDegrees(180));
            poseStack.translate(0, state.gunBobOffset, 0);
            state.gunItem.submit(poseStack, collector, LightCoordsUtil.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
        }
        poseStack.popPose();
    }

    public static Identifier getTextureLocation() {
        return InternalAssetLoader.STATUE_TEXTURE_LOCATION;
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
    public boolean shouldRender(StatueBlockEntity blockEntity, Vec3 cameraPos) {
        return Vec3.atCenterOf(blockEntity.getBlockPos().above()).closerThan(cameraPos, this.getViewDistance());
    }

    @Override
    public @NotNull AABB getRenderBoundingBox(StatueBlockEntity blockEntity) {
        Vec3 pos = Vec3.atLowerCornerOf(blockEntity.getBlockPos());
        return new AABB(pos.add(-2, 0, -2), pos.add(2, 2, 2));
    }
}
