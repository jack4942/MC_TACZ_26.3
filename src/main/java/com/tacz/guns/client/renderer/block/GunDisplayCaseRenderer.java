package com.tacz.guns.client.renderer.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.block.GunDisplayCaseBlock;
import com.tacz.guns.block.entity.GunDisplayCaseBlockEntity;
import com.tacz.guns.config.client.RenderConfig;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

public class GunDisplayCaseRenderer implements BlockEntityRenderer<GunDisplayCaseBlockEntity, DisplayGridRenderState> {
    private static final double ITEM_OFFSET = 0.4375D - 3.0D / 16.0D;

    private final ItemModelResolver itemModelResolver;

    public GunDisplayCaseRenderer(BlockEntityRendererProvider.Context context) {
        this.itemModelResolver = context.itemModelResolver();
    }

    @Override
    public DisplayGridRenderState createRenderState() {
        return new DisplayGridRenderState();
    }

    @Override
    public void extractRenderState(GunDisplayCaseBlockEntity blockEntity, DisplayGridRenderState state, float partialTick,
                                   Vec3 cameraPosition, ModelFeatureRenderer.CrumblingOverlay breakProgress) {
        BlockEntityRenderer.super.extractRenderState(blockEntity, state, partialTick, cameraPosition, breakProgress);
        int slots = GunDisplayCaseBlockEntity.SLOT_COUNT;
        state.ensureCapacity(slots);
        Direction facing = blockEntity.getBlockState().getValue(GunDisplayCaseBlock.FACING);
        for (int slot = 0; slot < slots; slot++) {
            state.facings[slot] = facing;
            state.rotations[slot] = blockEntity.getRotation(slot);
            state.lights[slot] = LightCoordsUtil.FULL_BRIGHT;
            state.items[slot] = null;
            ItemStack stack = blockEntity.getItem(slot);
            // 26.3 下 SBM v2 的网格捕获/VBO 路径不可用（详见交接文档），一律走普通物品渲染
            state.meshHandled[slot] = false;
            if (stack.isEmpty()) {
                continue;
            }
            ItemStackRenderState itemState = new ItemStackRenderState();
            this.itemModelResolver.updateForTopItem(itemState, stack, ItemDisplayContext.FIXED,
                    blockEntity.getLevel(), null, slot);
            state.items[slot] = itemState;
        }
    }

    @Override
    public void submit(DisplayGridRenderState state, PoseStack poseStack, SubmitNodeCollector collector, CameraRenderState camera) {
        for (int slot = 0; slot < state.items.length; slot++) {
            ItemStackRenderState itemState = state.items[slot];
            if (itemState == null) {
                continue;
            }
            int row = slot / GunDisplayCaseBlockEntity.GRID_SIZE;
            int col = slot % GunDisplayCaseBlockEntity.GRID_SIZE;
            double x = (col + 0.5D) / GunDisplayCaseBlockEntity.GRID_SIZE - 0.5D;
            double y = (row + 0.5D) / GunDisplayCaseBlockEntity.GRID_SIZE - 0.5D;
            poseStack.pushPose();
            DisplayItemTransforms.apply(poseStack, state.facings[slot], x, y, ITEM_OFFSET, (int) state.rotations[slot]);
            itemState.submit(poseStack, collector, state.lights[slot], OverlayTexture.NO_OVERLAY, 0);
            poseStack.popPose();
        }
        // 放置预览（半透明幽灵物品）暂时停用：26.3 的物品提交管线不接受整体 alpha，
        // 硬画会变成「看起来已经放了一个物品」，比不画更容易误导。恢复方式见交接文档记的 A 类待办。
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
    public boolean shouldRender(GunDisplayCaseBlockEntity blockEntity, Vec3 cameraPos) {
        return Vec3.atCenterOf(blockEntity.getBlockPos()).closerThan(cameraPos, this.getViewDistance());
    }

    @Override
    public net.minecraft.world.phys.AABB getRenderBoundingBox(GunDisplayCaseBlockEntity blockEntity) {
        return blockEntity.getDisplayRenderBoundingBox();
    }
}
