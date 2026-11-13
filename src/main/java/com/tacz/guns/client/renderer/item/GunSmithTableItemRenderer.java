package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.renderer.block.GunSmithTableRenderer;
import com.tacz.guns.client.util.ItemSlotGeometry;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.cuboid.ItemTransform;
import net.minecraft.client.resources.model.cuboid.ItemTransforms;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import javax.annotation.Nonnull;

public class GunSmithTableItemRenderer {
    public static GunSmithTableItemRenderer INSTANCE;
    private static final SlotModel SLOT_BLOCK_MODEL = new SlotModel();

    /** 26.3 删除了 {@code BlockEntityWithoutLevelRenderer}，构造契约不再存在。 */
    public GunSmithTableItemRenderer() {
    }

    public void renderByItem(@Nonnull ItemStack stack, @Nonnull ItemDisplayContext transformType, @Nonnull PoseStack poseStack, @Nonnull SubmitNodeCollector collector, int pPackedLight, int pPackedOverlay) {
        GunSmithTableRenderer.getIndex(stack).ifPresentOrElse(index -> {
            BedrockModel model = index.getModel();
            Identifier texture = index.getTexture();
            if (model == null) {
                return;
            }
            poseStack.pushPose();

            ItemTransforms transforms = index.getTransforms();
            if (transforms != null) {
                poseStack.translate(0.5F, 0.5F, 0.5F);
                ItemTransform transform = transforms.getTransform(transformType);
                transform.apply(false, poseStack.last());
                poseStack.translate(-0.5F, -0.5F, -0.5F);
            }

            poseStack.translate(0.5, 1.5, 0.5);
            poseStack.rotate(Axis.ZN.rotationDegrees(180));
            RenderType renderType = RenderTypes.entityTranslucent(texture);
            model.submit(poseStack, transformType, renderType, pPackedLight, pPackedOverlay, collector);
            poseStack.popPose();
        }, ()->{
            poseStack.translate(0.5, 1.5, 0.5);
            poseStack.rotate(Axis.ZN.rotationDegrees(180));
            ItemSlotGeometry.submitGuiSlot(collector, poseStack, RenderTypes.entityTranslucent(MissingTextureAtlasSprite.getLocation()),
                    pPackedLight, pPackedOverlay, SLOT_BLOCK_MODEL, 1.0F);
        });
    }
}
