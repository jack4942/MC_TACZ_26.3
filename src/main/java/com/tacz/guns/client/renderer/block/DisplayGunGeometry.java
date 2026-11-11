package com.tacz.guns.client.renderer.block;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IAttachment;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.client.model.DisplayGunModelInstance;
import com.tacz.guns.client.model.ExternalGunModel;
import com.tacz.guns.client.renderer.external.ExternalGunAppearance;
import com.tacz.guns.client.renderer.item.SbmGunTransforms;
import com.tacz.guns.client.resource.index.ClientAttachmentIndex;
import com.tacz.guns.client.resource.index.ClientAttachmentVariantIndex;
import com.tacz.guns.client.resource.index.ClientSlotAdapterIndex;
import com.tacz.guns.util.SlotAdapterHelper;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;

import java.util.EnumMap;

public class DisplayGunGeometry {
    private DisplayGunGeometry() {}

    @FunctionalInterface
    public interface AttachmentModelVisitor {
        void accept(ExternalGunModel model, Identifier texture, ItemStack stack, PoseStack pose);
    }

    public static EnumMap<AttachmentType, ClientAttachmentIndex> resolveAttachments(IGun gun, ItemStack stack) {
        EnumMap<AttachmentType, ClientAttachmentIndex> indexes = new EnumMap<>(AttachmentType.class);
        for (AttachmentType type : AttachmentType.values()) {
            if (type == AttachmentType.NONE) continue;
            ItemStack attachment = effectiveAttachment(gun, stack, type);
            if (attachment.isEmpty()) continue;
            IAttachment item = IAttachment.getIAttachmentOrNull(attachment);
            if (item == null) continue;
            Identifier id = item.getAttachmentId(attachment);
            ClientAttachmentIndex index = TimelessAPI.getClientAttachmentIndex(id).orElse(null);
            if (index == null) return null;
            indexes.put(type, index);
        }
        return indexes;
    }

    public static ItemStack effectiveAttachment(IGun gun, ItemStack stack, AttachmentType type) {
        ItemStack attached = gun.getAttachment(com.tacz.guns.client.util.ClientRegistryAccess.registries(), stack, type);
        return attached.isEmpty() ? gun.getBuiltinAttachment(stack, type) : attached;
    }

    /** 静态几何与动态特效必须使用同一份外观、显示原点和缩放。 */
    public static boolean applyTransform(ExternalGunAppearance.Snapshot snapshot, ItemDisplayContext context,
                                         boolean compensateItemRenderer, PoseStack pose) {
        ExternalGunModel external = snapshot.model();
        var scales = snapshot.display().getTransform().getScale();
        switch (context) {
            case FIXED -> {
                // 展示槽位绕过 ItemRenderer；即时 FIXED 的 BEWLR 则收到其 -0.5 居中变换。
                if (compensateItemRenderer) pose.translate(0.5, 0.5, 0.5);
                SbmGunTransforms.applyFixed(pose, external, scales == null ? null : scales.getFixed());
            }
            case GROUND -> {
                pose.translate(0.5, 0.5, 0.5);
                SbmGunTransforms.applyGround(pose, external, scales == null ? null : scales.getGround());
            }
            case THIRD_PERSON_RIGHT_HAND -> {
                pose.translate(0.5, 0.5, 0.5);
                SbmGunTransforms.applyThirdPerson(pose, external,
                        scales == null ? null : scales.getThirdPerson());
            }
            default -> { return false; }
        }
        return true;
    }

    /** 共用本体与特效的挂点判定、转接口偏移以及变体/LOD 选择。 */
    public static void forEachAttachmentModel(DisplayGunModelInstance instance, PoseStack pose, boolean useLod,
                                              IGun gun, ItemStack gunStack,
                                              EnumMap<AttachmentType, ClientAttachmentIndex> attachments,
                                              AttachmentModelVisitor visitor) {
        for (var entry : attachments.entrySet()) {
            AttachmentType type = entry.getKey();
            ClientAttachmentIndex index = entry.getValue();
            ItemStack attached = effectiveAttachment(gun, gunStack, type);
            IAttachment attachmentItem = IAttachment.getIAttachmentOrNull(attached);
            if (attachmentItem == null) continue;
            Identifier attachmentId = attachmentItem.getAttachmentId(attached);
            int position = instance.attachmentPosition(type);
            // LOD 模型可能省略挂点；旧渲染路径此时也不会绘制该配件。
            if (position < 0) continue;
            PoseStack attachmentPose = new PoseStack();
            attachmentPose.last().pose().mul(pose.last().pose());
            attachmentPose.last().normal().mul(pose.last().normal());
            SbmGunTransforms.applyBonePivot(attachmentPose, instance, position);

            Identifier adapterId = SlotAdapterHelper.getEffectiveSlotAdapter(gunStack, type, attachmentId);
            ClientSlotAdapterIndex adapter = adapterId == null ? null
                    : TimelessAPI.getClientSlotAdapterIndex(adapterId).orElse(null);
            if (adapter != null) {
                visitOptionalModel(adapter.getExternalModel(), adapter.getModelTexture(), ItemStack.EMPTY, attachmentPose, visitor);
                applyMountOffset(attachmentPose, adapter.getMountOffset());
            }

            ClientAttachmentVariantIndex variant = TimelessAPI.getClientAttachmentVariantIndex(attached).orElse(null);
            if (variant != null && variant.isOverlayMode()) {
                visitOptionalModel(variant.getExternalModel(), variant.getModelTexture(), attached, attachmentPose, visitor);
                applyMountOffset(attachmentPose, variant.getMountOffset());
            }

            ExternalGunModel attachment = index.getExternalModel();
            Identifier attachmentTexture = index.getModelTexture();
            if (variant != null && variant.isReplaceMode()
                    && variant.getAttachmentModel() != null && variant.getModelTexture() != null) {
                attachment = variant.getExternalModel();
                attachmentTexture = variant.getModelTexture();
            }
            // 与 AttachmentRender 一致：普通配件的远距模型在 replace 变体之后选择。
            var lod = index.getExternalLodModel();
            if (useLod && lod != null) {
                attachment = lod.getLeft();
                attachmentTexture = lod.getRight();
            }
            visitOptionalModel(attachment, attachmentTexture, attached, attachmentPose, visitor);
        }
    }

    private static void visitOptionalModel(ExternalGunModel model, Identifier texture, ItemStack stack,
                                           PoseStack pose, AttachmentModelVisitor visitor) {
        if (model == null || texture == null) return;
        visitor.accept(model, texture, stack, pose);
    }

    private static void applyMountOffset(PoseStack pose, Vector3f offset) {
        if (offset != null) {
            // AttachmentRender 的偏移处在旧模型坐标；SBM 副本的 X/Y 轴与之反向。
            pose.translate(-offset.x() / 16.0F, offset.y() / 16.0F, offset.z() / 16.0F);
        }
    }
}
