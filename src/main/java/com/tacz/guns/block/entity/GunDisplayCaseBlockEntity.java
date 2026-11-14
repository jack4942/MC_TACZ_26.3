package com.tacz.guns.block.entity;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import com.mojang.serialization.MapCodec;
import com.tacz.guns.api.util.NbtCompat;

import com.tacz.guns.block.GunDisplayCaseBlock;
import com.tacz.guns.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

public class GunDisplayCaseBlockEntity extends BlockEntity implements GunDisplayBlockEntity {
    public static final int GRID_SIZE = 4;
    public static final int SLOT_COUNT = GRID_SIZE * GRID_SIZE;
    public static BlockEntityType<GunDisplayCaseBlockEntity> TYPE;

    public static BlockEntityType<GunDisplayCaseBlockEntity> createType() {
        return new BlockEntityType<>(GunDisplayCaseBlockEntity::new, ModBlocks.GUN_DISPLAY_CASE.get());
    }
    private static final String ITEMS_TAG = "Items";
    private static final String SLOT_TAG = "Slot";
    private static final String ITEM_TAG = "Item";
    private static final String ROTATIONS_TAG = "Rotations";

    private final ItemStack[] items = new ItemStack[SLOT_COUNT];
    private final byte[] rotations = new byte[SLOT_COUNT];
    private final DisplayGunSlot[] displaySlots = new DisplayGunSlot[SLOT_COUNT];

    public GunDisplayCaseBlockEntity(BlockPos pos, BlockState state) {
        super(TYPE, pos, state);
        for (int i = 0; i < items.length; i++) {
            items[i] = ItemStack.EMPTY;
        }
    }

    @Override
    public ItemStack getItem(int slot) {
        return isValidSlot(slot) ? items[slot] : ItemStack.EMPTY;
    }

    @Override
    public int getRotation(int slot) {
        return isValidSlot(slot) ? rotations[slot] & 7 : 0;
    }

    @Override
    public DisplayGunSlot getDisplaySlot(int slot) {
        if (!isValidSlot(slot)) throw new IndexOutOfBoundsException(slot);
        DisplayGunSlot handle = displaySlots[slot];
        if (handle == null) displaySlots[slot] = handle = new DisplayGunSlot(this, slot);
        return handle;
    }

    @Override
    public int getGridSize() {
        return GRID_SIZE;
    }

    @Override
    public Direction getSlotFacing(int slot) {
        return getBlockState().getValue(GunDisplayCaseBlock.FACING);
    }

    @Override
    public boolean isDisplayGlowing() {
        return true;
    }

    @Override
    public BlockEntity getBlockEntity() {
        return this;
    }

    private void displaySlotChanged(int slot) {
        if (displaySlots[slot] != null) displaySlots[slot].changed();
    }

    public boolean setItem(int slot, ItemStack stack) {
        if (!isValidSlot(slot) || !items[slot].isEmpty()) {
            return false;
        }
        ItemStack stored = stack.copy();
        stored.setCount(1);
        items[slot] = stored;
        rotations[slot] = 0;
        displaySlotChanged(slot);
        update();
        return true;
    }

    public boolean rotateItem(int slot) {
        if (!isValidSlot(slot) || items[slot].isEmpty()) {
            return false;
        }
        rotations[slot] = (byte) ((rotations[slot] + 1) & 7);
        if (displaySlots[slot] != null) displaySlots[slot].transformed();
        update();
        return true;
    }

    public boolean dropItem(int slot) {
        if (!isValidSlot(slot) || items[slot].isEmpty() || level == null) {
            return false;
        }
        Direction facing = getBlockState().getValue(GunDisplayCaseBlock.FACING);
        Block.popResource(level, worldPosition.relative(facing), items[slot]);
        items[slot] = ItemStack.EMPTY;
        rotations[slot] = 0;
        displaySlotChanged(slot);
        update();
        return true;
    }

    public boolean removeItem(int slot) {
        if (!isValidSlot(slot) || items[slot].isEmpty()) {
            return false;
        }
        items[slot] = ItemStack.EMPTY;
        rotations[slot] = 0;
        displaySlotChanged(slot);
        update();
        return true;
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        // M25: 26.3 removed Block.onRemove. LevelChunk calls this hook before
        // removing the BE; affectNeighborsAfterRemoval is conditional and would
        // silently skip the drops. Vanilla CampfireBlockEntity uses the same
        // pattern (override without calling super).
        this.dropAllItems();
    }

    public void dropAllItems() {
        if (level == null) {
            return;
        }
        Direction facing = getBlockState().getValue(GunDisplayCaseBlock.FACING);
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (!items[i].isEmpty()) {
                Block.popResource(level, worldPosition.relative(facing), items[i]);
                items[i] = ItemStack.EMPTY;
                rotations[i] = 0;
                displaySlotChanged(i);
            }
        }
        update();
    }

    private void update() {
        setChanged();
        if (level != null) {
            BlockState state = getBlockState();
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_ALL);
        }
    }

    private static boolean isValidSlot(int slot) {
        return slot >= 0 && slot < SLOT_COUNT;
    }

    @Override
    @SuppressWarnings("deprecation")  // ValueInput.read(MapCodec) is the official
                                       // raw-tag path (cf. ValueInputExtension.keySet())
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        // M27: ValueIO has no byte-array accessor. Read the raw CompoundTag via the
        // official map codec (same call ValueInputExtension.keySet() uses) so the
        // ByteArrayTag / scalar layout of old saves is preserved.
        CompoundTag tag = input.read(MapCodec.assumeMapUnsafe(CompoundTag.CODEC)).orElseGet(CompoundTag::new);
        ItemStack[] previousItems = items.clone();
        byte[] previousRotations = rotations.clone();
        for (int i = 0; i < items.length; i++) {
            items[i] = ItemStack.EMPTY;
            rotations[i] = 0;
        }
        for (ValueInput entry : input.childrenListOrEmpty(ITEMS_TAG)) {
            int slot = entry.getByteOr(SLOT_TAG, (byte) 0) & 255;
            if (isValidSlot(slot)) {
                entry.read(ITEM_TAG, ItemStack.OPTIONAL_CODEC).ifPresent(stack -> items[slot] = stack);
            }
        }
        if (NbtCompat.contains(tag, ROTATIONS_TAG, Tag.TAG_BYTE_ARRAY)) {
            byte[] saved = tag.getByteArray(ROTATIONS_TAG).orElse(new byte[0]);
            System.arraycopy(saved, 0, rotations, 0, Math.min(saved.length, rotations.length));
        }
        for (int i = 0; i < displaySlots.length; i++) {
            DisplayGunSlot handle = displaySlots[i];
            if (handle == null) continue;
            if (!ItemStack.matches(previousItems[i], items[i])) handle.changed();
            else if (previousRotations[i] != rotations[i]) handle.transformed();
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        ValueOutput.ValueOutputList list = output.childrenList(ITEMS_TAG);
        for (int i = 0; i < items.length; i++) {
            if (!items[i].isEmpty()) {
                ValueOutput entry = list.addChild();
                entry.putByte(SLOT_TAG, (byte) i);
                entry.store(ITEM_TAG, ItemStack.OPTIONAL_CODEC, items[i]);
            }
        }
        // M27: ValueOutput has no putByteArray; store() of a one-entry CompoundTag
        // keeps the ByteArrayTag byte-for-byte (runtime-probed round trip).
        CompoundTag aux = new CompoundTag();
        aux.putByteArray(ROTATIONS_TAG, rotations);
        output.store(aux);
    }

    @Override
    public CompoundTag getUpdateTag(net.minecraft.core.HolderLookup.Provider registries) {
        // M27: 26.3 getUpdateTag() returns an empty tag by default; saveWithoutMetadata
        // builds a TagValueOutput and calls our saveAdditional(ValueOutput).
        return saveWithoutMetadata(registries);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    public AABB getDisplayRenderBoundingBox() {
        return new AABB(net.minecraft.world.phys.Vec3.atLowerCornerOf(worldPosition.offset(-2, -2, -2)), net.minecraft.world.phys.Vec3.atLowerCornerOf(worldPosition.offset(3, 3, 3)));
    }
}
