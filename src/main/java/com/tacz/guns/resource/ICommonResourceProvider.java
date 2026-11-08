package com.tacz.guns.resource;

import com.tacz.guns.resource.filter.RecipeFilter;
import com.tacz.guns.resource.index.*;
import com.tacz.guns.resource.pojo.data.attachment.AttachmentData;
import com.tacz.guns.resource.pojo.data.attachment.SlotAdapterData;
import com.tacz.guns.resource.pojo.data.attachment.VariantData;
import com.tacz.guns.resource.pojo.data.block.BlockData;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;
import org.luaj.vm2.LuaTable;

import java.util.Map;
import java.util.Set;

public interface ICommonResourceProvider {
    @Nullable GunData getGunData(Identifier id);

    @Nullable AttachmentData getAttachmentData(Identifier attachmentId);

    @Nullable VariantData getAttachmentVariantData(Identifier variantDataId);

    @Nullable SlotAdapterData getSlotAdapterData(Identifier adapterDataId);

    @Nullable BlockData getBlockData(Identifier id);

    @Nullable RecipeFilter getRecipeFilter(Identifier id);

    @Nullable CommonGunIndex getGunIndex(Identifier gunId);

    @Nullable CommonAmmoIndex getAmmoIndex(Identifier ammoId);

    @Nullable CommonAttachmentIndex getAttachmentIndex(Identifier attachmentId);

    @Nullable CommonAttachmentVariantIndex getAttachmentVariantIndex(Identifier variantId);

    @Nullable CommonSlotAdapterIndex getSlotAdapterIndex(Identifier adapterId);

    @Nullable CommonBlockIndex getBlockIndex(Identifier blockId);

    @Nullable public LuaTable getScript(Identifier scriptId);

    Set<Map.Entry<Identifier, CommonGunIndex>> getAllGuns();

    Set<Map.Entry<Identifier, CommonAmmoIndex>> getAllAmmos();

    Set<Map.Entry<Identifier, CommonAttachmentIndex>> getAllAttachments();

    Set<Map.Entry<Identifier, CommonAttachmentVariantIndex>> getAllAttachmentVariants();

    Set<Map.Entry<Identifier, CommonSlotAdapterIndex>> getAllSlotAdapters();

    Set<Map.Entry<Identifier, CommonBlockIndex>> getAllBlocks();

    Set<String> getAttachmentTags(Identifier registryName);

    Set<String> getAllowAttachmentTags(Identifier registryName);
}
