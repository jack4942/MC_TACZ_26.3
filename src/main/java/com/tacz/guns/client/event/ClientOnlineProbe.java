package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.input.ShootKey;
import com.tacz.guns.crafting.GunSmithTableRecipeIndex;
import com.tacz.guns.resource.network.CommonNetworkCache;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * M105 dev：联机客户端探针。配合 {@code DedicatedServerProbe} 使用。
 *
 * <p>验证三件事：</p>
 * <ol>
 *   <li>进服后 {@code CommonNetworkCacheEvent} 是否真的走了「非内存连接」分支
 *       （清空本地资源后由服务端全量同步）；</li>
 *   <li>客户端 {@code GunSmithTableRecipeIndex#getAll()} 是否能只靠网络配方建出索引
 *       —— 单机走 integrated server 的 {@code RecipeManager}，这条分支测不到；</li>
 *   <li>客户端开火包能否被专用服务端接受（服务端日志里应出现弹药递减）。</li>
 * </ol>
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public final class ClientOnlineProbe {
    private static final boolean ENABLED = Boolean.getBoolean("tacz.dev.onlineProbe");
    private static final int REPORT_TICK = 80;
    private static final int FIRE_START_TICK = 120;
    private static final int FIRE_STOP_TICK = 140;
    private static final int REPORT2_TICK = 180;
    private static final int EXIT_TICK = Integer.getInteger("tacz.dev.clientProbeExitTick", 220);
    /** M107：双客户端同服时，先到的那个要活到后到的那个开完枪，所以允许「周期开火 + 不退出」。 */
    private static final boolean REPEAT_FIRE = Boolean.getBoolean("tacz.dev.clientProbeRepeat");

    private static int ticks;
    private static boolean reported;
    private static boolean reported2;

    private ClientOnlineProbe() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.getConnection() == null) {
            return;
        }
        ticks++;
        if (ticks == 1) {
            ServerData server = minecraft.getCurrentServer();
            // M107: 双客户端同服时日志要能分清是谁。
            GunMod.LOGGER.info("[M105] client '{}': joined level={} memoryConnection={} server={}",
                    minecraft.player.getName().getString(),
                    minecraft.level.dimension().identifier(),
                    minecraft.getConnection().getConnection().isMemoryConnection(),
                    server == null ? "<singleplayer>" : server.ip);
        } else if (ticks == REPORT_TICK && !reported) {
            reported = true;
            report("after-sync");
        } else if (ticks == FIRE_START_TICK) {
            GunMod.LOGGER.info("[M105] client: holding fire for 20 ticks");
            ShootKey.shootControllerTick(true);
            // 直接调一次 operator#shoot，把 ShootResult 打出来：区分「输入没进去」与「服务端拒收」。
            var operator = com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
                    .fromLocalPlayer(minecraft.player);
            GunMod.LOGGER.info("[M105] client: direct shoot() -> {} (aim={})", operator.shoot(), operator.isAim());
        } else if (REPEAT_FIRE && ticks > FIRE_START_TICK && ticks % 60 == 0) {
            var operator = com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
                    .fromLocalPlayer(minecraft.player);
            GunMod.LOGGER.info("[M107] client '{}': periodic shoot() -> {} (tick {})",
                    minecraft.player.getName().getString(), operator.shoot(), ticks);
        } else if (ticks == FIRE_STOP_TICK) {
            ShootKey.shootControllerTick(false);
        } else if (ticks == 150) {
            // 第二轮：给切枪/抬枪状态留足时间后再打一发。
            var operator = com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
                    .fromLocalPlayer(minecraft.player);
            GunMod.LOGGER.info("[M105] client: second shoot() -> {}", operator.shoot());
        } else if (ticks == REPORT2_TICK && !reported2) {
            reported2 = true;
            report("after-fire");
        } else if (ticks == EXIT_TICK) {
            GunMod.LOGGER.info("[M105] client: probe finished -> stopping client");
            minecraft.stop();
        }
    }

    private static void report(String phase) {
        CommonNetworkCache cache = CommonNetworkCache.INSTANCE;
        int indexAll = GunSmithTableRecipeIndex.getAll().size();
        ItemStack main = Minecraft.getInstance().player.getMainHandItem();
        IGun gun = IGun.getIGunOrNull(main);
        int ammo = gun == null ? -1 : gun.getCurrentAmmoCount(main);
        GunMod.LOGGER.info("[M105] client '{}'[{}]: cache guns={} ammo={} attachments={} blocks={} "
                        + "networkRecipes={} indexAll={} | mainHand={} ammoInGun={}",
                Minecraft.getInstance().player.getName().getString(),
                phase, cache.gunIndex.size(), cache.ammoIndex.size(), cache.attachmentIndex.size(),
                cache.blockIndex.size(), cache.gunSmithTableRecipe.size(), indexAll,
                gun == null ? "<not-a-gun>" : gun.getGunId(main), ammo);
    }
}
