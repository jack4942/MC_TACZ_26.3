package com.tacz.guns.block.entity;

import com.tacz.guns.block.TargetBlock;
import com.tacz.guns.config.common.OtherConfig;
import com.tacz.guns.init.ModBlocks;
import com.tacz.guns.init.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Nameable;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

import static com.tacz.guns.block.TargetBlock.OUTPUT_POWER;
import static com.tacz.guns.block.TargetBlock.STAND;

public class TargetBlockEntity extends BlockEntity implements Nameable {
    public static BlockEntityType<TargetBlockEntity> TYPE;

    public static BlockEntityType<TargetBlockEntity> createType() {
        return new BlockEntityType<>(TargetBlockEntity::new, ModBlocks.TARGET.get());
    }
    /**
     * 标靶复位时间，暂定为 5 秒
     */
    private static final int RESET_TIME = 5 * 20;
    private static final String OWNER_TAG = "Owner";
    private static final String CUSTOM_NAME_TAG = "CustomName";
    public float rot = 0;
    public float oRot = 0;
    private @Nullable ResolvableProfile owner;
    private @Nullable Component name;

    public TargetBlockEntity(BlockPos pos, BlockState blockState) {
        super(TYPE, pos, blockState);
    }

    public static void clientTick(Level level, BlockPos pos, BlockState state, TargetBlockEntity pBlockEntity) {
        pBlockEntity.oRot = pBlockEntity.rot;
        if (state.getValue(STAND)) {
            pBlockEntity.rot = Math.max(pBlockEntity.rot - 18, 0);
        } else {
            pBlockEntity.rot = Math.min(pBlockEntity.rot + 45, 90);
        }
    }

    @Nullable
    public ResolvableProfile getOwner() {
        return owner;
    }

    /**
     * M15 semantic downgrade: 26.3 removed {@code ResolvableProfile.resolve()} and
     * {@code SkullBlockEntity.CHECKED_MAIN_THREAD_EXECUTOR}. Vanilla now resolves
     * player skins at render time (PlayerSkin), so the BlockEntity no longer needs
     * to eagerly upgrade a Partial profile on the client thread. The owner is still
     * persisted via ResolvableProfile.CODEC; re-evaluate the head-skin display with
     * runClient (and keep this in the common package, free of client-thread deps).
     */
    public void setOwner(@Nullable ResolvableProfile owner) {
        this.owner = owner;
        this.refresh();
    }

    /**
     * M15: 26.3 ValueIO. DataComponents.PROFILE.codec() -> ResolvableProfile.CODEC
     * (used directly by ValueInput/ValueOutput with registry context).
     * Component.Serializer was removed. The old format stored the custom name as
     * a JSON STRING tag, so we keep that wire format via ComponentSerialization.CODEC
     * applied to a StringTag rather than storing the structured component NBT.
     */
    @Override
    public void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        input.read(OWNER_TAG, ResolvableProfile.CODEC).ifPresent(profile -> this.owner = profile);
        input.getString(CUSTOM_NAME_TAG).ifPresent(json -> this.name = ComponentSerialization.CODEC
                .parse(NbtOps.INSTANCE, StringTag.valueOf(json))
                .result().orElse(null));
    }

    /**
     * M15: ValueOutput. Limitation: for simple text components the codec emits a
     * StringTag, so the old JSON-string format is preserved. Compound components
     * encode to a structured tag and are skipped here (old code would have written
     * their full JSON). Re-evaluate with runClient if complex names matter.
     */
    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (owner != null) {
            output.store(OWNER_TAG, ResolvableProfile.CODEC, owner);
        }
        if (this.name != null) {
            ComponentSerialization.CODEC.encodeStart(NbtOps.INSTANCE, this.name)
                    .result()
                    .flatMap(Tag::asString)
                    .ifPresent(json -> output.putString(CUSTOM_NAME_TAG, json));
        }
    }

    @Override
    public Component getName() {
        return this.name != null ? this.name : Component.empty();
    }

    @Nullable
    @Override
    public Component getCustomName() {
        return this.name;
    }

    public void setCustomName(Component name) {
        this.name = name;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider provider) {
        return saveWithoutMetadata(provider);
    }

    public void refresh() {
        this.setChanged();
        if (level != null) {
            BlockState state = level.getBlockState(worldPosition);
            level.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_ALL);
        }
    }

    public void hit(Level level, BlockState state, BlockHitResult hit, boolean isUpperBlock) {
        if (this.level != null && state.getValue(STAND)) {
            BlockPos blockPos = hit.getBlockPos();
            // 如果是击中上方，把状态移动到下方处理
            if (isUpperBlock) {
                blockPos = blockPos.below();
                state = level.getBlockState(blockPos);
            }
            int redstoneStrength = TargetBlock.getRedstoneStrength(hit, isUpperBlock);
            level.setBlock(blockPos, state.setValue(STAND, false).setValue(OUTPUT_POWER, redstoneStrength), Block.UPDATE_ALL);
            level.scheduleTick(blockPos, state.getBlock(), RESET_TIME);
            // 原版的声音传播距离由 volume 决定
            // 当声音大于 1 时，距离为 = 16 * volume
            float volume = OtherConfig.TARGET_SOUND_DISTANCE.get() / 16.0f;
            volume = Math.max(volume, 0);
            level.playSound(null, blockPos, ModSounds.TARGET_HIT.get(), SoundSource.BLOCKS, volume, this.level.getRandom().nextFloat() * 0.1F + 0.9F);
        }
    }
}
