package com.tacz.guns.client.renderer.item;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.client.model.BedrockAttachmentModel;
import com.tacz.guns.client.model.SlotModel;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.client.resource.index.ClientAttachmentVariantIndex;
import com.tacz.guns.client.util.ItemSlotGeometry;
import com.tacz.guns.util.RenderDistance;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.NotNull;

import javax.annotation.Nonnull;

public class AttachmentItemRenderer {
    public static AttachmentItemRenderer INSTANCE;
    public static final SlotModel SLOT_ATTACHMENT_MODEL = new SlotModel();

    /** 26.3 删除了 {@code BlockEntityWithoutLevelRenderer}，构造契约不再存在。 */
    public AttachmentItemRenderer() {
    }

    public void renderByItem(@Nonnull ItemStack stack, @Nonnull ItemDisplayContext transformType, @Nonnull PoseStack poseStack, @Nonnull SubmitNodeCollector collector, int pPackedLight, int pPackedOverlay) {
        if (stack.getItem() instanceof IAttachment iAttachment) {
            Identifier attachmentId = iAttachment.getAttachmentId(stack);
            poseStack.pushPose();
            TimelessAPI.getClientAttachmentIndex(attachmentId).ifPresentOrElse(attachmentIndex -> {
                // GUI 特殊渲染
                if (transformType == ItemDisplayContext.GUI) {
                    poseStack.translate(0.5, 1.5, 0.5);
                    poseStack.rotate(Axis.ZN.rotationDegrees(180));
                    ItemSlotGeometry.submitGuiSlot(collector, poseStack, RenderTypes.entityTranslucent(attachmentIndex.getSlotTexture()),
                            pPackedLight, pPackedOverlay, SLOT_ATTACHMENT_MODEL, ItemPreviewRenderContext.alpha());
                    return;
                }
                poseStack.translate(0.5, 2, 0.5);
                // 反转模型
                poseStack.scale(-1, -1, 1);
                if (transformType == ItemDisplayContext.FIXED) {
                    poseStack.rotate(Axis.YN.rotationDegrees(90f));
                }
                ClientAttachmentVariantIndex variant = TimelessAPI.getClientAttachmentVariantIndex(stack).orElse(null);
                this.renderDefaultAttachment(transformType, poseStack, collector, pPackedLight, pPackedOverlay, attachmentIndex, variant);
            }, () -> {
                // 没有这个 attachmentId，渲染黑紫材质以提醒
                poseStack.translate(0.5, 1.5, 0.5);
                poseStack.rotate(Axis.ZN.rotationDegrees(180));
                ItemSlotGeometry.submitGuiSlot(collector, poseStack, RenderTypes.entityTranslucent(MissingTextureAtlasSprite.getLocation()),
                        pPackedLight, pPackedOverlay, SLOT_ATTACHMENT_MODEL, ItemPreviewRenderContext.alpha());
            });
            poseStack.popPose();
        }
    }

    private void renderDefaultAttachment(@NotNull ItemDisplayContext transformType, @NotNull PoseStack poseStack, @NotNull SubmitNodeCollector collector, int pPackedLight, int pPackedOverlay, ClientAttachmentIndex attachmentIndex, ClientAttachmentVariantIndex variant) {
        BedrockAttachmentModel model = attachmentIndex.getAttachmentModel();
        Identifier texture = attachmentIndex.getModelTexture();
        if (variant != null && variant.isReplaceMode() && variant.getAttachmentModel() != null && variant.getModelTexture() != null) {
            model = variant.getAttachmentModel();
            texture = variant.getModelTexture();
        }
        // 有模型？正常渲染
        if (model != null && texture != null) {
            // 调用低模
            Pair<BedrockAttachmentModel, Identifier> lodModel = attachmentIndex.getLodModel();
            // 有低模、在高模渲染范围外、不是第一人称
            if (lodModel != null && !RenderDistance.inRenderHighPolyModelDistance(poseStack) && !transformType.firstPerson()) {
                model = lodModel.getLeft();
                texture = lodModel.getRight();
            }
            float alpha = ItemPreviewRenderContext.alpha();
            RenderType renderType = ItemPreviewRenderContext.isPreview() ? RenderTypes.entityTranslucent(texture) : RenderTypes.entityCutout(texture);
            model.submit(null, null, poseStack, transformType, renderType, pPackedLight, pPackedOverlay, alpha, collector);
        }
        // 否则，以 GUI 形式渲染
        else {
            poseStack.translate(0, 0.5, 0);
            // 展示框里显示正常
            if (transformType == ItemDisplayContext.FIXED) {
                poseStack.rotate(Axis.YP.rotationDegrees(90));
            }
            ItemSlotGeometry.submitGuiSlot(collector, poseStack, RenderTypes.entityTranslucent(attachmentIndex.getSlotTexture()),
                    pPackedLight, pPackedOverlay, SLOT_ATTACHMENT_MODEL, ItemPreviewRenderContext.alpha());
        }
        if (variant != null && variant.isOverlayMode()) {
            renderVariantOverlay(transformType, poseStack, pPackedLight, pPackedOverlay, variant, collector);
        }
    }

    private static void renderVariantOverlay(@NotNull ItemDisplayContext transformType, @NotNull PoseStack poseStack, int pPackedLight, int pPackedOverlay, ClientAttachmentVariantIndex variant, SubmitNodeCollector collector) {
        BedrockAttachmentModel model = variant.getAttachmentModel();
        Identifier texture = variant.getModelTexture();
        if (model == null || texture == null) {
            return;
        }
        float alpha = ItemPreviewRenderContext.alpha();
        RenderType renderType = ItemPreviewRenderContext.isPreview() ? RenderTypes.entityTranslucent(texture) : RenderTypes.entityCutout(texture);
        model.submit(null, null, poseStack, transformType, renderType, pPackedLight, pPackedOverlay, alpha, collector);
    }
}
