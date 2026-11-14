package com.tacz.guns.block.entity;

import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.init.ModBlocks;
import com.tacz.guns.inventory.GunSmithTableMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

public class GunSmithTableBlockEntity extends BlockEntity implements MenuProvider {
    // M60: assigned by ModBlocks while the BLOCK_ENTITY_TYPE registry is being filled.
    // A static `new BlockEntityType<>(... ModBlocks.X.get())` runs too early and
    // throws "Trying to access unbound value" at startup.
    public static BlockEntityType<GunSmithTableBlockEntity> TYPE;

    public static BlockEntityType<GunSmithTableBlockEntity> createType() {
        return new BlockEntityType<>(GunSmithTableBlockEntity::new,
                ModBlocks.GUN_SMITH_TABLE.get(),
                ModBlocks.WORKBENCH_111.get(),
                ModBlocks.WORKBENCH_121.get(),
                ModBlocks.WORKBENCH_211.get()
        );
    }

    private static final String ID_TAG = "BlockId";

    @Nullable
    private Identifier id = null;

    public GunSmithTableBlockEntity(BlockPos pos, BlockState blockState) {
        super(TYPE, pos, blockState);
    }

    public void setId(Identifier id) {
        this.id = id;
    }

    @Nullable
    public Identifier getId() {
        return id;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public Component getDisplayName() {
        return Component.literal("Gun Smith Table");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inventory, Player player) {
        return new GunSmithTableMenu(id, inventory, getId());
    }

    /**
     * M14: 26.3 replaced BlockEntity.loadAdditional(CompoundTag, HolderLookup.Provider)
     * with loadAdditional(ValueInput). getString(name) returns Optional<String> and is
     * empty when the tag is missing OR of the wrong type - equivalent to the old
     * NbtCompat.contains(tag, key, Tag.TAG_STRING) type check.
     */
    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        Optional<String> raw = input.getString(ID_TAG);
        this.id = raw.isPresent() ? Identifier.tryParse(raw.get()) : DefaultAssets.DEFAULT_BLOCK_ID;
    }

    /** M14: ValueOutput replaces the CompoundTag write side. */
    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (id != null) {
            output.putString(ID_TAG, id.toString());
        }
    }

    /** Unchanged in 26.3: still HolderLookup.Provider -> CompoundTag. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider provider) {
        return saveWithoutMetadata(provider);
    }
}
