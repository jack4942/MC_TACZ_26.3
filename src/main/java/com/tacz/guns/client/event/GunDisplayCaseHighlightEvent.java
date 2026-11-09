package com.tacz.guns.client.event;

import com.tacz.guns.block.GunDisplayCaseBlock;
import com.tacz.guns.block.GunDisplayCaseSlotHelper;
import com.tacz.guns.block.entity.GunDisplayCaseBlockEntity;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.util.ARGB;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ExtractBlockOutlineRenderStateEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * M12: 26.2/26.3 two-phase migration of the display-case slot outlines.
 *
 * <p>Old (1.21.1): {@code RenderHighlightEvent.Block#getMultiBufferSource()} +
 * {@code LevelRenderer.renderLineBox(...)} drew immediately, with a custom
 * {@code RenderType} using NO_DEPTH_TEST so the slots stayed visible through blocks.
 *
 * <p>New (26.3): {@code ExtractBlockOutlineRenderStateEvent} only EXTRACTS data;
 * a {@link net.neoforged.neoforge.client.CustomBlockOutlineRenderer} registered via
 * {@code addCustomRenderer(...)} submits shapes through {@code SubmitNodeCollector}.
 * Only extracted data is captured by the renderer - never the level, per the callback contract.
 *
 * <p>Known semantic downgrade: 26.3 {@code RenderSetup} can no longer override the
 * depth state per RenderType, so the old NO_DEPTH_TEST behaviour becomes the default
 * depth test of {@code RenderTypes.secondaryBlockOutline()}. Slot outlines may now be
 * occluded by blocks. Re-evaluate when runClient is available.
 */
@EventBusSubscriber(value = Dist.CLIENT)
public class GunDisplayCaseHighlightEvent {

    private record SlotOutline(AABB aabb, int color) {
    }

    @SubscribeEvent
    public static void onRenderBlockHighlight(ExtractBlockOutlineRenderStateEvent event) {
        BlockHitResult target = event.getHitResult();
        BlockPos pos = event.getBlockPos();
        BlockState state = event.getBlockState();
        if (!(state.getBlock() instanceof GunDisplayCaseBlock) || state.getValue(GunDisplayCaseBlock.LOCKED)) {
            return;
        }
        Entity cameraEntity = event.getCamera().entity();
        if (cameraEntity == null) {
            return;
        }
        Vec3 camera = event.getCamera().position();
        BlockEntity blockEntity = event.getLevel().getBlockEntity(pos);
        GunDisplayCaseBlockEntity displayCase = blockEntity instanceof GunDisplayCaseBlockEntity value ? value : null;

        List<SlotOutline> outlines = new ArrayList<>();
        if (cameraEntity.isShiftKeyDown()) {
            collectOccupiedSlots(state, pos, displayCase, camera, outlines);
        } else {
            collectAimedSlot(state, pos, target, displayCase, camera, outlines);
        }
        if (outlines.isEmpty()) {
            return;
        }

        event.addCustomRenderer((renderState, collector, poseStack, levelRenderState) -> {
            for (SlotOutline outline : outlines) {
                collector.submitShapeOutline(poseStack, Shapes.create(outline.aabb()),
                        RenderTypes.secondaryBlockOutline(), outline.color(), 1.0F, false);
            }
            // false = keep the vanilla block outline (the old handler never canceled it)
            return false;
        });
    }

    private static void collectAimedSlot(BlockState state, BlockPos pos, BlockHitResult target,
                                         GunDisplayCaseBlockEntity displayCase, Vec3 camera,
                                         List<SlotOutline> outlines) {
        int slot = GunDisplayCaseSlotHelper.getSlot(state, pos, target.getLocation());
        if (slot < 0) {
            return;
        }
        boolean occupied = displayCase != null && !displayCase.getItem(slot).isEmpty();
        addSlot(outlines, state, pos, slot, camera,
                occupied ? 1.0F : 1.0F, occupied ? 0.0F : 1.0F, 0.0F);
    }

    private static void collectOccupiedSlots(BlockState state, BlockPos pos,
                                             GunDisplayCaseBlockEntity displayCase, Vec3 camera,
                                             List<SlotOutline> outlines) {
        if (displayCase == null) {
            return;
        }
        for (int slot = 0; slot < GunDisplayCaseBlockEntity.SLOT_COUNT; slot++) {
            if (!displayCase.getItem(slot).isEmpty()) {
                addSlot(outlines, state, pos, slot, camera, 1.0F, 0.0F, 0.0F);
            }
        }
    }

    private static void addSlot(List<SlotOutline> outlines, BlockState state, BlockPos pos, int slot,
                                Vec3 camera, float red, float green, float blue) {
        // CustomBlockOutlineRenderer runs before LevelRenderer translates the pose by
        // (pos - camera), so shapes must already be camera-relative - same as the old
        // LevelRenderer.renderLineBox(...) call site.
        AABB aabb = GunDisplayCaseSlotHelper.getSlotAabb(state, pos, slot)
                .move(-camera.x, -camera.y, -camera.z);
        int color = ARGB.colorFromFloat(1.0F, red, green, blue);
        outlines.add(new SlotOutline(aabb, color));
    }
}
