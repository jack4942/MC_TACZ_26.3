package com.tacz.guns.init;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.gun.GunItemManager;
import com.tacz.guns.item.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.DeferredItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.neoforged.neoforge.registries.RegisterEvent;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Consumer;

@net.neoforged.fml.common.EventBusSubscriber
public class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(GunMod.MOD_ID);

    // M60: 26.3 Item.Properties#effectiveDescriptionId()/effectiveModel() need
    // an id. DeferredRegister.Items#registerItem binds it before construction.
    public static DeferredItem<ModernKineticGunItem> MODERN_KINETIC_GUN = ITEMS.registerItem("modern_kinetic_gun", ModernKineticGunItem::new);

//    public static RegistryObject<ThrowableItem> M67 = ITEMS.register("m67", ThrowableItem::new);

    public static DeferredItem<Item> AMMO = ITEMS.registerItem("ammo", AmmoItem::new);
    public static DeferredItem<AttachmentItem> ATTACHMENT = ITEMS.registerItem("attachment", AttachmentItem::new);

    public static DeferredItem<GunSmithTableItem> GUN_SMITH_TABLE = ITEMS.registerItem("gun_smith_table", p -> new DefaultTableItem(ModBlocks.GUN_SMITH_TABLE.get(), p));
    public static DeferredItem<GunSmithTableItem> WORKBENCH_111 = ITEMS.registerItem("workbench_a", p -> new GunSmithTableItem(ModBlocks.WORKBENCH_111.get(), p));
    public static DeferredItem<GunSmithTableItem> WORKBENCH_211 = ITEMS.registerItem("workbench_b", p -> new GunSmithTableItem(ModBlocks.WORKBENCH_211.get(), p));
    public static DeferredItem<GunSmithTableItem> WORKBENCH_121 = ITEMS.registerItem("workbench_c", p -> new GunSmithTableItem(ModBlocks.WORKBENCH_121.get(), p));


    public static net.neoforged.neoforge.registries.DeferredItem<Item> TARGET = ITEMS.registerItem("target", p -> new BlockItem(ModBlocks.TARGET.get(), p));
    public static net.neoforged.neoforge.registries.DeferredItem<Item> STATUE = ITEMS.registerItem("statue", p -> new BlockItem(ModBlocks.STATUE.get(), p));
    public static net.neoforged.neoforge.registries.DeferredItem<Item> GUN_PEGBOARD = ITEMS.registerItem("gun_pegboard", p -> new GunPegboardItem(ModBlocks.GUN_PEGBOARD.get(), p));
    public static net.neoforged.neoforge.registries.DeferredItem<Item> GLOW_GUN_PEGBOARD = ITEMS.registerItem("glow_gun_pegboard", p -> new GunPegboardItem(ModBlocks.GLOW_GUN_PEGBOARD.get(), p));
    public static net.neoforged.neoforge.registries.DeferredItem<Item> AMMO_STORAGE = ITEMS.registerItem("ammo_storage", p -> new AmmoStorageBlockItem(ModBlocks.AMMO_STORAGE.get(), p));
    public static net.neoforged.neoforge.registries.DeferredItem<Item> AMMO_STORAGE_GOLD = ITEMS.registerItem("ammo_storage_gold", p -> new AmmoStorageBlockItem(ModBlocks.AMMO_STORAGE_GOLD.get(), p));
    public static net.neoforged.neoforge.registries.DeferredItem<Item> AMMO_STORAGE_DIAMOND = ITEMS.registerItem("ammo_storage_diamond", p -> new AmmoStorageBlockItem(ModBlocks.AMMO_STORAGE_DIAMOND.get(), p));
    public static net.neoforged.neoforge.registries.DeferredItem<Item> GUN_DISPLAY_CASE = ITEMS.registerItem("gun_display_case", p -> new BlockItem(ModBlocks.GUN_DISPLAY_CASE.get(), p) {
        @Override
        public void appendHoverText(ItemStack stack, Item.TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
            tooltip.accept(Component.translatable("tooltip.tacz.gun_display_case").withStyle(ChatFormatting.GRAY));
        }
    });
    public static net.neoforged.neoforge.registries.DeferredItem<Item> AMMO_BOX = ITEMS.registerItem("ammo_box", AmmoBoxItem::new);
    public static net.neoforged.neoforge.registries.DeferredItem<Item> TARGET_MINECART = ITEMS.registerItem("target_minecart", TargetMinecartItem::new);

    @SubscribeEvent
    public static void onItemRegister(RegisterEvent event) {
        if (event.getRegistryKey().equals(BuiltInRegistries.ITEM.key())) {
            GunItemManager.registerGunItem(ModernKineticGunItem.TYPE_NAME, MODERN_KINETIC_GUN);
        }
    }
}
