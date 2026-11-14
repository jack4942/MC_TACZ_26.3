package com.tacz.guns.init;

import com.tacz.guns.GunMod;
import com.tacz.guns.block.*;
import com.tacz.guns.block.entity.*;
import com.tacz.guns.block.entity.GunSmithTableBlockEntity;
import com.tacz.guns.block.entity.StatueBlockEntity;
import com.tacz.guns.block.entity.TargetBlockEntity;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(GunMod.MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> TILE_ENTITIES = DeferredRegister.create(BuiltInRegistries.BLOCK_ENTITY_TYPE, GunMod.MOD_ID);

    // M60: 26.3 BlockBehaviour.Properties#effectiveDrops() requires an id.
    // DeferredRegister.Blocks#registerBlock sets it before invoking the factory;
    // the old register(name, Supplier) overload cannot, hence "Block id not set".
    public static DeferredBlock<Block> GUN_SMITH_TABLE = BLOCKS.registerBlock("gun_smith_table", GunSmithTableBlockB::new);
    public static DeferredBlock<Block> WORKBENCH_111 = BLOCKS.registerBlock("workbench_a", GunSmithTableBlockA::new);
    public static DeferredBlock<Block> WORKBENCH_211 = BLOCKS.registerBlock("workbench_b", GunSmithTableBlockB::new);
    public static DeferredBlock<Block> WORKBENCH_121 = BLOCKS.registerBlock("workbench_c", GunSmithTableBlockC::new);

    public static DeferredBlock<Block> TARGET = BLOCKS.registerBlock("target", TargetBlock::new);
    public static DeferredBlock<Block> STATUE = BLOCKS.registerBlock("statue", StatueBlock::new);
    public static DeferredBlock<Block> GUN_PEGBOARD = BLOCKS.registerBlock("gun_pegboard", p -> new GunPegboardBlock(false, p));
    public static DeferredBlock<Block> GLOW_GUN_PEGBOARD = BLOCKS.registerBlock("glow_gun_pegboard", p -> new GunPegboardBlock(true, p));
    public static DeferredBlock<Block> AMMO_STORAGE = BLOCKS.registerBlock("ammo_storage", p -> new AmmoStorageBlock(AmmoStorageBlock.IRON_CAPACITY_STACKS, p));
    public static DeferredBlock<Block> AMMO_STORAGE_GOLD = BLOCKS.registerBlock("ammo_storage_gold", p -> new AmmoStorageBlock(AmmoStorageBlock.GOLD_CAPACITY_STACKS, p));
    public static DeferredBlock<Block> AMMO_STORAGE_DIAMOND = BLOCKS.registerBlock("ammo_storage_diamond", p -> new AmmoStorageBlock(AmmoStorageBlock.DIAMOND_CAPACITY_STACKS, p));
    public static DeferredBlock<Block> GUN_DISPLAY_CASE = BLOCKS.registerBlock("gun_display_case", GunDisplayCaseBlock::new);

    // M60: create BlockEntityTypes while their own registry event is running,
    // so all DeferredBlocks are already bound; publish into the static TYPE
    // field used by the BE constructor / renderers / TargetBlock lookups.
    public static net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<GunSmithTableBlockEntity>> GUN_SMITH_TABLE_BE = TILE_ENTITIES.register("gun_smith_table", () -> {
        BlockEntityType<GunSmithTableBlockEntity> type = GunSmithTableBlockEntity.createType();
        GunSmithTableBlockEntity.TYPE = type;
        return type;
    });
    public static net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<TargetBlockEntity>> TARGET_BE = TILE_ENTITIES.register("target", () -> {
        BlockEntityType<TargetBlockEntity> type = TargetBlockEntity.createType();
        TargetBlockEntity.TYPE = type;
        return type;
    });
    public static net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<StatueBlockEntity>> STATUE_BE = TILE_ENTITIES.register("statue", () -> {
        BlockEntityType<StatueBlockEntity> type = StatueBlockEntity.createType();
        StatueBlockEntity.TYPE = type;
        return type;
    });
    public static net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<GunPegboardBlockEntity>> GUN_PEGBOARD_BE = TILE_ENTITIES.register("gun_pegboard", () -> {
        BlockEntityType<GunPegboardBlockEntity> type = GunPegboardBlockEntity.createType();
        GunPegboardBlockEntity.TYPE = type;
        return type;
    });
    public static net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<AmmoStorageBlockEntity>> AMMO_STORAGE_BE = TILE_ENTITIES.register("ammo_storage", () -> {
        BlockEntityType<AmmoStorageBlockEntity> type = AmmoStorageBlockEntity.createType();
        AmmoStorageBlockEntity.TYPE = type;
        return type;
    });
    public static net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<GunDisplayCaseBlockEntity>> GUN_DISPLAY_CASE_BE = TILE_ENTITIES.register("gun_display_case", () -> {
        BlockEntityType<GunDisplayCaseBlockEntity> type = GunDisplayCaseBlockEntity.createType();
        GunDisplayCaseBlockEntity.TYPE = type;
        return type;
    });
    public static final TagKey<Block> BULLET_IGNORE_BLOCKS = BlockTags.create(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "bullet_ignore"));
}
