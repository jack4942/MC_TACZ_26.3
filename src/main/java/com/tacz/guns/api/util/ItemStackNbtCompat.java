package com.tacz.guns.api.util;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

/**
 * M26: 26.3 removed ItemStack.saveOptional(Provider),
 * parseOptional(Provider, CompoundTag) and save(Provider, CompoundTag).
 *
 * The vanilla replacement is ItemStack.OPTIONAL_CODEC plus TagValueOutput /
 * TagValueInput. Both use the registry-backed NbtOps from
 * HolderLookup.Provider#createSerializationContext, and MAP_CODEC still encodes
 * {id, count(1..99, default 1), components} with an empty map for an empty
 * stack -- byte-compatible with the 1.21.1 saveOptional/parseOptional format.
 *
 * Compatibility logic lives here so old-save regression can be checked in one
 * spot. NOTE: equivalence is established from patched MC sources, NOT from a
 * runtime round-trip. The first runClient/runServer must verify old gun NBT,
 * display-case/pegboard contents, ammo-box stock and data-sync serializers.
 */
public final class ItemStackNbtCompat {
    private static final String KEY = "stack";

    private ItemStackNbtCompat() {
    }

    /** Equivalent of saveOptional(provider) / save(provider, tag) for non-empty stacks. */
    public static CompoundTag saveOptional(HolderLookup.Provider provider, ItemStack stack) {
        TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, provider);
        output.store(KEY, ItemStack.OPTIONAL_CODEC, stack);
        return output.buildResult().getCompoundOrEmpty(KEY);
    }

    /** Equivalent of parseOptional(provider, tag). */
    public static ItemStack parseOptional(HolderLookup.Provider provider, CompoundTag tag) {
        CompoundTag wrapper = new CompoundTag();
        wrapper.put(KEY, tag);
        return TagValueInput.create(ProblemReporter.DISCARDING, provider, wrapper)
                .read(KEY, ItemStack.OPTIONAL_CODEC)
                .orElse(ItemStack.EMPTY);
    }
}
