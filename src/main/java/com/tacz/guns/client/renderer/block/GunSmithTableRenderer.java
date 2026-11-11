package com.tacz.guns.client.renderer.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IBlock;
import com.tacz.guns.block.AbstractGunSmithTableBlock;
import com.tacz.guns.block.entity.GunSmithTableBlockEntity;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.resource.index.ClientBlockIndex;
import com.tacz.guns.config.client.RenderConfig;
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
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

public class GunSmithTableRenderer implements BlockEntityRenderer<GunSmithTableBlockEntity, GunSmithTableRenderer.State> {
    public GunSmithTableRenderer(BlockEntityRendererProvider.Context context) {
    }

    public Optional<ClientBlockIndex> getIndex(GunSmithTableBlockEntity blockEntity) {
        Identifier id = blockEntity.getId();
        if (id == null || id.equals(com.tacz.guns.api.DefaultAssets.EMPTY_BLOCK_ID)) {
            return Optional.empty();
        }
        return TimelessAPI.getClientBlockIndex(id);
    }

    public static Optional<ClientBlockIndex> getIndex(ItemStack stack) {
        if (stack.getItem() instanceof IBlock iBlock) {
            Identifier id = iBlock.getBlockId(stack);
            if (id.equals(com.tacz.guns.api.DefaultAssets.EMPTY_BLOCK_ID)) {
                return Optional.empty();
            }
            return TimelessAPI.getClientBlockIndex(id);
        }
        return Optional.empty();
    }

    public static class State extends BlockEntityRenderState {
        public @NotNull BedrockModel[] model = new BedrockModel[1];
        public @NotNull RenderType[] renderType = new RenderType[1];
        public float rotationDegrees;
        public boolean valid;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(GunSmithTableBlockEntity blockEntity, State state, float partialTick,
                                   Vec3 cameraPosition, ModelFeatureRenderer.CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(blockEntity, state, partialTick, cameraPosition, breakProgress);
        state.valid = false;
        if (!(blockEntity.getBlockState().getBlock() instanceof AbstractGunSmithTableBlock block)
                || !block.isRoot(blockEntity.getBlockState())) {
            return;
        }
        Optional<ClientBlockIndex> index = getIndex(blockEntity);
        if (index.isEmpty() || index.get().getModel() == null) {
            return;
        }
        BedrockModel model = index.get().getModel();
        Identifier texture = index.get().getTexture();
        Direction facing = blockEntity.getBlockState().getValue(AbstractGunSmithTableBlock.FACING);
        state.model[0] = model;
        state.renderType[0] = RenderConfig.BLOCK_ENTITY_TRANSLUCENT.get()
                ? RenderTypes.entityTranslucent(texture)
                : RenderTypes.entityCutout(texture);
        state.rotationDegrees = block.parseRotation(facing);
        state.valid = true;
    }

    @Override
    public void submit(State state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        if (!state.valid || state.model[0] == null) {
            return;
        }
        poseStack.pushPose();
        poseStack.translate(0.5, 1.5, 0.5);
        poseStack.rotate(Axis.ZN.rotationDegrees(180));
        poseStack.rotate(Axis.YN.rotationDegrees(state.rotationDegrees));
        state.model[0].submit(poseStack, ItemDisplayContext.NONE, state.renderType[0],
                state.lightCoords, OverlayTexture.NO_OVERLAY, collector);
        poseStack.popPose();
    }

    @Override
    public boolean shouldRenderOffScreen() {
        return true;
    }

    @Override
    public @NotNull AABB getRenderBoundingBox(GunSmithTableBlockEntity blockEntity) {
        Vec3 pos = Vec3.atLowerCornerOf(blockEntity.getBlockPos());
        return new AABB(pos.add(-2, 0, -2), pos.add(2, 1, 2));
    }
}
