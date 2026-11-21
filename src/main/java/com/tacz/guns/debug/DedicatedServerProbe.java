package com.tacz.guns.debug;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.network.DataType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * M105 dev：专用服务器（独立进程）联机链路探针。
 *
 * <p>单机测试里客户端与服务端共享 JVM，配方索引走的是 integrated server 的
 * {@code RecipeManager}；真正联机时 {@code CommonNetworkCacheEvent#onClientPlayerLoggingIn}
 * 会清空本地资源，客户端只能靠 {@code ServerMessageSyncGunPack} 同步过来的
 * {@code DataType.RECIPES} 建索引 —— 这条分支此前从未被验证。</p>
 *
 * <p>本类只在 {@code -PtaczOnlineProbe=true}（{@code tacz.dev.onlineProbe}）时生效：</p>
 * <ul>
 *   <li>开服时打印枪包规模与「同步缓存里的配方条数」；</li>
 *   <li>玩家进服 {@value #EQUIP_DELAY} tick 后由服务端直接发一把 ak47（30 发），
 *       不依赖客户端改背包（联机下客户端改背包无效）；</li>
 *   <li>逐 tick 读主手弹药，弹药减少即证明客户端开火包被服务端接受并落账；</li>
 *   <li>跑满 {@code tacz.dev.onlineProbeTicks}（默认 1800）后正常关服，便于无人值守。</li>
 * </ul>
 */
@EventBusSubscriber(modid = GunMod.MOD_ID)
public final class DedicatedServerProbe {
    private static final boolean ENABLED = Boolean.getBoolean("tacz.dev.onlineProbe");
    private static final Identifier GUN_ID = Identifier.fromNamespaceAndPath("tacz", "ak47");
    private static final int EQUIP_DELAY = 40;
    private static final int MAX_TICKS = Integer.getInteger("tacz.dev.onlineProbeTicks", 1800);

    private static final Map<UUID, Integer> joinedAt = new HashMap<>();
    private static final Set<UUID> equipped = new HashSet<>();
    private static final Map<UUID, Integer> lastAmmo = new HashMap<>();
    private static int ticks;

    private DedicatedServerProbe() {
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!ENABLED) {
            return;
        }
        MinecraftServer server = event.getServer();
        CommonAssetsManager assets = CommonAssetsManager.getInstance();
        int guns = assets == null ? -1 : assets.getAllGuns().size();
        int ammos = assets == null ? -1 : assets.getAllAmmos().size();
        int attachments = assets == null ? -1 : assets.getAllAttachments().size();
        int tableRecipes = countTableRecipes(server);
        int syncedRecipes = assets == null ? -1
                : assets.getNetworkCache().getOrDefault(DataType.RECIPES, Map.of()).size();
        GunMod.LOGGER.info("[M105] server started: dedicated={} guns={} ammo={} attachments={} "
                        + "tableRecipes={} syncedRecipes={}",
                server.isDedicatedServer(), guns, ammos, attachments, tableRecipes, syncedRecipes);
        logRecipeVisibility(server);
        logAdvancements(server);
    }

    /**
     * M106：26.3 的进度是注册表元素（{@code Registries.ADVANCEMENT}），目录只认单数
     * {@code data/<ns>/advancement/**}；枪包原来放在 {@code advancements/}，一条都读不到。
     * 这里同时核对「进了注册表的条数」和「icon 能不能物化成物品栈」——
     * 后者能抓到 {@code custom_data} 组件写错这类静默失败。
     */
    private static void logAdvancements(MinecraftServer server) {
        var advancements = server.getAdvancements().getAllAdvancements();
        List<String> taczIds = advancements.stream()
                .map(holder -> holder.id().toString())
                .filter(id -> id.startsWith("tacz:"))
                .sorted()
                .toList();
        int iconFailures = 0;
        String firstFailure = "<none>";
        for (var holder : advancements) {
            var display = holder.value().display();
            if (display.isEmpty()) {
                continue;
            }
            try {
                if (display.get().icon().create().isEmpty()) {
                    iconFailures++;
                    if (firstFailure.equals("<none>")) {
                        firstFailure = holder.id().toString();
                    }
                }
            } catch (RuntimeException e) {
                iconFailures++;
                if (firstFailure.equals("<none>")) {
                    firstFailure = holder.id() + " -> " + e;
                }
            }
        }
        GunMod.LOGGER.info("[M106] server advancements: total={} tacz={} iconFailures={} firstFailure={}",
                advancements.size(), taczIds.size(), iconFailures, firstFailure);
        GunMod.LOGGER.info("[M106] tacz advancement ids: {}", taczIds);
    }

    /**
     * 判定「199 个配方只加载 1 个」的分层原因：是数据包没把 {@code data/tacz/recipes/**}
     * 暴露给 ResourceManager，还是暴露了但解码失败。
     */
    private static void logRecipeVisibility(MinecraftServer server) {
        var manager = server.getResourceManager();
        // 26.3 的 ResourceManager#listResources 收的是「命名空间内前缀」（不带 data/），
        // 与 1.20.1 的目录式写法不同 —— 传 "data/tacz/recipe" 只会恒得 0。
        int pluralRecipes = count(manager, "recipes", "tacz");
        int singularRecipes = count(manager, "recipe", "tacz");
        int total = server.getRecipeManager().getRecipes().size();
        List<String> sample = new ArrayList<>();
        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            if (holder.value() instanceof GunSmithTableRecipe && sample.size() < 3) {
                sample.add(holder.id().identifier().toString());
            }
        }
        List<String> packs = manager.listPacks().map(p -> p.packId()).limit(12).toList();
        GunMod.LOGGER.info("[M105] server recipes: taczRecipeDir={} taczRecipesDir={} "
                        + "totalInManager={} tableSample={}",
                singularRecipes, pluralRecipes, total, sample);
        GunMod.LOGGER.info("[M105] server packs: {}", packs);
    }

    private static int count(net.minecraft.server.packs.resources.ResourceManager manager,
                             String prefix, String namespace) {
        return manager.listResources(prefix, id -> id.getNamespace().equals(namespace)).size();
    }

    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!ENABLED) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player) {
            joinedAt.put(player.getUUID(), ticks);
            GunMod.LOGGER.info("[M105] server: player '{}' joined (uuid={})",
                    player.getName().getString(), player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!ENABLED) {
            return;
        }
        ticks++;
        MinecraftServer server = event.getServer();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            Integer join = joinedAt.get(player.getUUID());
            if (join == null) {
                joinedAt.put(player.getUUID(), ticks);
                continue;
            }
            if (!equipped.contains(player.getUUID()) && ticks - join >= EQUIP_DELAY) {
                equip(player);
                continue;
            }
            observeAmmo(player);
        }
        if (ticks >= MAX_TICKS) {
            GunMod.LOGGER.info("[M105] server: probe window finished ({} ticks) -> halting", ticks);
            server.halt(false);
        }
    }

    private static void equip(ServerPlayer player) {
        ItemStack gun = GunItemBuilder.create()
                .setId(GUN_ID)
                .setAmmoCount(30)
                .build(player.registryAccess());
        if (gun.isEmpty()) {
            GunMod.LOGGER.warn("[M105] server: GunItemBuilder returned EMPTY for {}", GUN_ID);
            return;
        }
        player.getInventory().setSelectedItem(gun);
        player.inventoryMenu.broadcastChanges();
        equipped.add(player.getUUID());
        lastAmmo.put(player.getUUID(), 30);
        GunMod.LOGGER.info("[M105] server: equipped '{}' with {} ammo=30 slot={}",
                player.getName().getString(), GUN_ID, player.getInventory().getSelectedSlot());
    }

    private static void observeAmmo(ServerPlayer player) {
        ItemStack main = player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(main);
        if (gun == null) {
            return;
        }
        int ammo = gun.getCurrentAmmoCount(main);
        Integer previous = lastAmmo.put(player.getUUID(), ammo);
        if (previous != null && previous != ammo) {
            GunMod.LOGGER.info("[M105] server: ammo {} -> {} (shot accepted, gun={})",
                    previous, ammo, gun.getGunId(main));
        }
        // M107: 双人同服要跑几分钟，弹匣只有 30 发；低于 20 就补满，
        // 让两个客户端都能持续开火（补弹本身也是一次服务端权威写入）。
        if (ammo <= 20) {
            gun.setCurrentAmmoCount(main, 30);
            lastAmmo.put(player.getUUID(), 30);
            GunMod.LOGGER.info("[M107] server: refilled ammo for '{}' ({} -> 30)",
                    player.getName().getString(), ammo);
        }
    }

    private static int countTableRecipes(MinecraftServer server) {
        int count = 0;
        for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
            if (holder.value() instanceof GunSmithTableRecipe) {
                count++;
            }
        }
        return count;
    }
}
