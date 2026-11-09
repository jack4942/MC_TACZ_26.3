package com.tacz.guns.client.event;

import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.config.util.HeadShotAABBConfigRead;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;

/**
 * M11 vertical slice: first TaCZ file migrated to the 26.3 two-phase renderer.
 *
 * Old (1.21.1): event.getMultiBufferSource().getBuffer(RenderTypes.lines())
 *               + LevelRenderer.renderLineBox(poseStack, vertexConsumer, aabb, rgba)
 * New (26.3):   event.getSubmitNodeCollector().submitShapeOutline(
 *                   poseStack, Shapes.create(aabb), RenderTypes.lines(), color, width, afterTerrain)
 *
 * Other 26.3 changes applied here:
 *  - RenderLivingEvent gained a 3rd type parameter (render state).
 *  - getEntity() is gone; EntityRenderState exposes entityType /
 *    boundingBoxWidth / eyeHeight instead.
 *  - EntityRenderDispatcher.shouldRenderHitBoxes() is gone; the F3+B flag now
 *    lives in Minecraft.debugEntries / DebugScreenEntries.ENTITY_HITBOXES.
 *  - colors are packed ARGB ints via net.minecraft.util.ARGB (FastColor is gone).
 */
@EventBusSubscriber(value = Dist.CLIENT)
public class RenderHeadShotAABB {
    @SubscribeEvent
    public static void onRenderEntity(RenderLivingEvent.Post<?, ?, ?> event) {
        Minecraft minecraft = Minecraft.getInstance();
        boolean canRender = minecraft.debugEntries.isCurrentlyEnabled(DebugScreenEntries.ENTITY_HITBOXES);
        if (!canRender || minecraft.showOnlyReducedInfo()) {
            return;
        }
        if (!RenderConfig.HEAD_SHOT_DEBUG_HITBOX.get()) {
            return;
        }
        EntityRenderState state = event.getRenderState();
        Identifier entityId = BuiltInRegistries.ENTITY_TYPE.getKey(state.entityType);
        AABB aabb = HeadShotAABBConfigRead.getAABB(entityId);
        if (aabb == null) {
            float width = state.boundingBoxWidth;
            float eyeHeight = state.eyeHeight;
            // 扩张 0.01，避免和原版显示重合
            aabb = new AABB(-width / 2, eyeHeight - 0.25, -width / 2, width / 2, eyeHeight + 0.25, width / 2).inflate(0.01);
        }
        // 旧 renderLineBox(..., 1.0F, 1.0F, 0.0F, 1.0F) = 不透明黄色
        int color = ARGB.color(255, 255, 255, 0);
        event.getSubmitNodeCollector().submitShapeOutline(
                event.getPoseStack(), Shapes.create(aabb), RenderTypes.lines(), color, 1.0F, false);
    }
}
