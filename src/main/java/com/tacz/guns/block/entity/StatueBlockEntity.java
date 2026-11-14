package com.tacz.guns.block.entity;

import com.tacz.guns.init.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

import static com.tacz.guns.block.StatueBlock.FACING;

public class StatueBlockEntity extends BlockEntity {
    public static BlockEntityType<StatueBlockEntity> TYPE;

    public static BlockEntityType<StatueBlockEntity> createType() {
        return new BlockEntityType<>(StatueBlockEntity::new, ModBlocks.STATUE.get());
    }
    private static final String ITEM_TAG = "Item";
    private ItemStack gunItem = ItemStack.EMPTY;

    public StatueBlockEntity(BlockPos pPos, BlockState pBlockState) {
        super(TYPE, pPos, pBlockState);
    }

    public static void clientTick(Level level, BlockPos blockPos, BlockState state, StatueBlockEntity statueBlockEntity) {
        if (level.getGameTime() % 100 == 0 && !statueBlockEntity.gunItem.isEmpty()) {
            Direction direction = state.getValue(FACING);

            double x = blockPos.getX() + direction.getStepX() * 0.75 + 0.5;
            double z = blockPos.getZ() + direction.getStepZ() * 0.75 + 0.5;

            double dx = -0.02 + level.getRandom().nextDouble() * 0.04;
            double dz = -0.02 + level.getRandom().nextDouble() * 0.04;
            double dy = -0.02 + level.getRandom().nextDouble() * 0.04;

            level.addParticle(ParticleTypes.END_ROD, x, blockPos.getY() + 2.25, z, dx, dy, dz);
        }
    }

    public ItemStack getGunItem() {
        return gunItem;
    }

    public void setGun(ItemStack stack) {
        this.dropItem();
        this.gunItem = stack.copy();
        if (level != null) {
            BlockState state = level.getBlockState(worldPosition);
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_ALL);
        }
        this.setChanged();
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        // M25: 26.3 removed Block.onRemove. LevelChunk calls this hook before
        // removing the BE; affectNeighborsAfterRemoval is conditional and would
        // silently skip the drops. Vanilla CampfireBlockEntity uses the same
        // pattern (override without calling super).
        this.dropItem();
    }

    public void dropItem() {
        if (!gunItem.isEmpty() && level != null) {
            Direction direction = getBlockState().getValue(FACING);
            Block.popResource(level, worldPosition.relative(direction).above(), gunItem);
            this.gunItem = ItemStack.EMPTY;
            if (level != null) {
                BlockState state = level.getBlockState(worldPosition);
                level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_ALL);
            }
            this.setChanged();
        }
    }

    /**
     * M15: 26.3 ValueIO. ItemStack.parseOptional/saveOptional were removed;
     * ItemStack.OPTIONAL_CODEC is their codec-based equivalent. ifPresent (rather
     * than orElse(EMPTY)) preserves the old behaviour of keeping the previous
     * value when the tag is absent.
     */
    @Override
    public void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        input.read(ITEM_TAG, ItemStack.OPTIONAL_CODEC).ifPresent(stack -> this.gunItem = stack);
    }

    /** M15: ValueOutput replaces the CompoundTag write side. */
    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.store(ITEM_TAG, ItemStack.OPTIONAL_CODEC, gunItem);
    }

    /**
     * 26.3 BlockEntity.getUpdateTag() returns an EMPTY CompoundTag by default
     * (it does NOT call saveAdditional), so the item must be written explicitly.
     * saveWithoutMetadata(provider) builds a TagValueOutput and calls our
     * saveAdditional(ValueOutput), which is equivalent to the old manual put.
     */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider provider) {
        return saveWithoutMetadata(provider);
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
