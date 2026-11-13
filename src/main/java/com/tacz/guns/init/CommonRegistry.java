package com.tacz.guns.init;

import com.tacz.guns.advancement.TargetHitTrigger;
import com.tacz.guns.advancement.GunRefitTrigger;
import com.tacz.guns.entity.sync.ModSyncedEntityData;
import com.tacz.guns.resource.GunPackLoader;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import net.minecraft.core.cauldron.CauldronInteractions;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.fml.event.lifecycle.FMLLoadCompleteEvent;
import net.neoforged.fml.common.EventBusSubscriber;

@EventBusSubscriber
public final class CommonRegistry {
    private static boolean LOAD_COMPLETE = false;

    // M54 / D2-C：26.3 的物品栏能力换成 ResourceHandler<ItemResource> 的事务模型，
    // TaCZ 内部已改为直接遍历背包，这里不再注册物品栏 capability（漏斗/管道交互暂时禁用）。
    @SubscribeEvent
    public static void registerCapabilities(net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent event) {
    }

    @SubscribeEvent
    public static void registerCriteria(net.neoforged.neoforge.registries.RegisterEvent event) {
        event.register(net.minecraft.core.registries.Registries.TRIGGER_TYPE, helper -> {
            helper.register(net.minecraft.resources.Identifier.fromNamespaceAndPath("tacz", "target_hit"), TargetHitTrigger.INSTANCE);
            helper.register(net.minecraft.resources.Identifier.fromNamespaceAndPath("tacz", "gun_refit"), GunRefitTrigger.INSTANCE);
        });
    }

    @SubscribeEvent
    public static void onSetupEvent(FMLCommonSetupEvent event) {
        event.enqueueWork(ModSyncedEntityData::init);
        event.enqueueWork(() -> CauldronInteractions.WATER.put(ModItems.GUN_PEGBOARD.get(), CauldronInteractions::dyedItemIteration));
        event.enqueueWork(() -> CauldronInteractions.WATER.put(ModItems.GLOW_GUN_PEGBOARD.get(), CauldronInteractions::dyedItemIteration));
    }

    @SubscribeEvent
    public static void onLoadComplete(FMLLoadCompleteEvent event) {
        LOAD_COMPLETE = true;
    }

    public static boolean isLoadComplete() {
        return LOAD_COMPLETE;
    }

    @SubscribeEvent
    public static void registerAttributes(EntityAttributeModificationEvent event) {
        event.getTypes().forEach(type -> {
            event.add(type, ModAttributes.BULLET_RESISTANCE.getDelegate());
        });
    }

    @SubscribeEvent
    public static void onAddPackFinders(AddPackFindersEvent event) {
        event.addRepositorySource(GunPackLoader.INSTANCE);
    }
}
