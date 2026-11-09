package com.tacz.guns.client.event;

import com.tacz.guns.block.GunPegboardBlock;
import com.tacz.guns.block.GunPegboardSlotHelper;
import com.tacz.guns.block.entity.GunPegboardBlockEntity;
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
 * M12: 26.2/26.3 two-phase migration of the pegboard slot outlines.
 *
 * <p>See {@link GunDisplayCaseHighlightEvent} for the full migration rationale.
 * Old code used {@code RenderHighlightEvent.Block} + {@code getMultiBufferSource()}
 * + {@code LevelRenderer.renderLineBox(...)} with a NO_DEPTH_TEST custom RenderType.
 * New code extracts the slot AABBs/colors in the event and submits them through
 * {@code SubmitNodeCollector.submitShapeOutline(...)} from a CustomBlockOutlineRenderer.
 *
 * <p>Known semantic downgrade: 26.3 RenderSetup cannot override depth state per
 * RenderType, so NO_DEPTH_TEST becomes the default depth test of
 * {@code RenderTypes.secondaryBlockOutline()}. Re-evaluate when runClient is available.
 */
@EventBusSubscriber(value = Dist.CLIENT)
public class GunPegboardHighlightEvent {

    private record SlotOutline(AABB aabb, int color) {
    }

    @SubscribeEvent
    public static void onRenderBlockHighlight(ExtractBlockOutlineRenderStateEvent event) {
        BlockHitResult target = event.getHitResult();
        BlockPos pos = event.getBlockPos();
        BlockState state = event.getBlockState();
        if (!(state.getBlock() instanceof GunPegboardBlock)) {
            return;
        }
        Entity cameraEntity = event.getCamera().entity();
        if (cameraEntity == null) {
            return;
        }
        Vec3 camera = event.getCamera().position();
        BlockEntity blockEntity = event.getLevel().getBlockEntity(pos);
        GunPegboardBlockEntity pegboard = blockEntity instanceof GunPegboardBlockEntity value ? value : null;

        List<SlotOutline> outlines = new ArrayList<>();
        if (cameraEntity.isShiftKeyDown()) {
            collectOccupiedSlots(state, pos, pegboard, camera, outlines);
        } else {
            collectAimedSlot(state, pos, target, pegboard, camera, outlines);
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
                                         GunPegboardBlockEntity pegboard, Vec3 camera,
                                         List<SlotOutline> outlines) {
        int slot = GunPegboardSlotHelper.getSlot(state, pos, target.getLocation());
        if (slot < 0) {
            return;
        }
        boolean occupied = pegboard != null && !pegboard.getItem(slot).isEmpty();
        addSlot(outlines, state, pos, slot, camera,
                occupied ? 1.0F : 1.0F, occupied ? 0.0F : 1.0F, 0.0F);
    }

    private static void collectOccupiedSlots(BlockState state, BlockPos pos,
                                             GunPegboardBlockEntity pegboard, Vec3 camera,
                                             List<SlotOutline> outlines) {
        if (pegboard == null) {
            return;
        }
        for (int slot = 0; slot < GunPegboardBlockEntity.SLOT_COUNT; slot++) {
            if (!pegboard.getItem(slot).isEmpty()) {
                addSlot(outlines, state, pos, slot, camera, 1.0F, 0.0F, 0.0F);
            }
        }
    }

    private static void addSlot(List<SlotOutline> outlines, BlockState state, BlockPos pos, int slot,
                                Vec3 camera, float red, float green, float blue) {
        // CustomBlockOutlineRenderer runs before LevelRenderer translates the pose by
        // (pos - camera), so shapes must already be camera-relative - same as the old
        // LevelRenderer.renderLineBox(...) call site.
        AABB aabb = GunPegboardSlotHelper.getSlotAabb(state, pos, slot)
                .move(-camera.x, -camera.y, -camera.z);
        int color = ARGB.colorFromFloat(1.0F, red, green, blue);
        outlines.add(new SlotOutline(aabb, color));
    }
}
