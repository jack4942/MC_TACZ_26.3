package com.tacz.guns.api.util;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NumericTag;
import net.minecraft.nbt.Tag;

/**
 * 26.3 NBT helpers restoring the 1.21.1 type-checked APIs that Mojang removed.
 *
 * <p>M8 had to downgrade {@code CompoundTag.contains(String, byte)} to
 * {@code contains(String)} (58 call sites), dropping the NBT type check.
 * 26.3 kept every {@code Tag.TAG_*} id but removed {@code contains(String, byte)}
 * and {@code Tag.TAG_ANY_NUMERIC}; {@code CompoundTag.get(String)} returns a
 * nullable {@link Tag} whose {@code getId()} restores the exact old semantics.
 *
 * <p>{@code getList(String, byte)} likewise disappeared; the old implementation
 * returned an empty list when the element type did not match.
 */
public final class NbtCompat {
    private NbtCompat() {
    }

    /** Equivalent to 1.21.1 {@code CompoundTag.contains(String, int)}. */
    public static boolean contains(CompoundTag tag, String key, byte typeId) {
        Tag value = tag.get(key);
        return value != null && value.getId() == typeId;
    }

    /** Equivalent to the removed {@code Tag.TAG_ANY_NUMERIC} (99) check. */
    public static boolean containsNumeric(CompoundTag tag, String key) {
        return tag.get(key) instanceof NumericTag;
    }

    /** Equivalent to 1.21.1 {@code CompoundTag.getList(String, int)}. */
    public static ListTag getList(CompoundTag tag, String key, byte elementType) {
        ListTag list = tag.getListOrEmpty(key);
        return list.isEmpty() || list.get(0).getId() == elementType ? list : new ListTag();
    }
}
