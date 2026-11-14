package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.client.renderer.scope.ScopePass;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * M63 dev-only：进世界后自动把一把「带瞄具的枪」放进玩家快捷栏，
 * 让 {@code BedrockGunModel} 走真实第一人称分支 —— 也就是真正触发
 * {@link ScopePass#record} → {@code replay()} → {@code renderSegment}。
 *
 * <p>为什么需要它：M62 已经能在真实帧里执行自建 {@code RenderPass}，但几何回调是空的
 * （纯 API 链验证）。{@code ScopePass.record} 只在
 * {@code hasScope && scopePosPath != null && transformType.firstPerson()} 时发生，
 * 所以「没有枪 / 没有镜 / 不是第一人称」三者任一不满足，队列就永远是空的。
 *
 * <p><b>默认完全关闭</b>：复用 {@code -Dtacz.dev.scopeSelfTest=true}
 * （由 {@code runClient -PtaczQuickPlayWorld=<id>} 注入）。不带该参数的常规冒烟与生产
 * 行为不变。
 *
 * <p>装备路径刻意走<b>单人世界的内嵌服务端</b>（{@code IntegratedServer#execute} →
 * {@code ServerPlayer#getInventory}）：直接改 {@code LocalPlayer} 的背包会被服务端下一次
 * 同步覆盖，而走服务端是正常的、可同步的路径，也不需要依赖 {@code /give} 的组件 SNBT 语法。
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public final class IngameAutoEquip {

    private static final String PROPERTY = "tacz.dev.scopeSelfTest";
    private static final boolean ENABLED = Boolean.getBoolean(PROPERTY);
    // M63d 实测：glock_17 只允许 #tacz:pistol_sight，ACOG（type=scope）会被 allowAttachment
    // 拒绝，于是 hasScope=false、永远不 record。ak47 允许 #tacz:scope_scope，该 tag 含 ACOG。
    private static final Identifier GUN_ID = Identifier.fromNamespaceAndPath("tacz", "ak47");
    private static final Identifier SCOPE_ID = Identifier.fromNamespaceAndPath("tacz", "scope_acog_ta31");
    /** 进世界后先等若干 tick，避免在区块 / 资源还没稳定时操作背包。 */
    private static final int EQUIP_DELAY_TICKS = 60;

    private static boolean equipped;
    private static boolean scopeReported;
    private static int diagnosticsPrinted;
    private static int ticks;

    private IngameAutoEquip() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (!equipped) {
            if (minecraft.player == null || minecraft.level == null) {
                return;
            }
            if (++ticks < EQUIP_DELAY_TICKS) {
                return;
            }
            equipped = true;
            equip(minecraft);
            return;
        }
        if (!scopeReported && ++ticks % 20 == 0) {
            int segments = ScopePass.lastExecutedSegments();
            if (segments > 0) {
                scopeReported = true;
                GunMod.LOGGER.info("[M63] real first-person scope segment replayed: {} segment(s)", segments);
            } else if (diagnosticsPrinted < 3 && minecraft.player != null && minecraft.level != null) {
                diagnosticsPrinted++;
                ItemStack main = minecraft.player.getMainHandItem();
                IGun iGun = IGun.getIGunOrNull(main);
                Object scope = iGun == null ? "n/a"
                        : iGun.getAttachment(minecraft.level.registryAccess(), main, AttachmentType.SCOPE);
                GunMod.LOGGER.info("[M63] diag: main={}, isGun={}, camera={}, scope={}",
                        BuiltInRegistries.ITEM.getKey(main.getItem()), iGun != null,
                        minecraft.options.getCameraType(), scope);
            }
        }
    }

    private static void equip(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            GunMod.LOGGER.warn("[M63] auto-equip skipped: no integrated server (not a singleplayer world)");
            return;
        }
        server.execute(() -> {
            try {
                HolderLookup.Provider provider = server.registryAccess();
                ItemStack gun = GunItemBuilder.create()
                        .setId(GUN_ID)
                        .putAttachment(AttachmentType.SCOPE, SCOPE_ID)
                        .setAmmoCount(30)
                        .build(provider);
                if (gun.isEmpty()) {
                    GunMod.LOGGER.warn("[M63] auto-equip: GunItemBuilder returned EMPTY for {} "
                            + "(gun index or item type missing?)", GUN_ID);
                    return;
                }
                ServerPlayer player = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                if (player == null) {
                    GunMod.LOGGER.warn("[M63] auto-equip: no server player yet");
                    return;
                }
                // 26.3: Inventory#selected 变成 private，改用 setSelectedItem / getSelectedSlot。
                int slot = player.getInventory().getSelectedSlot();
                player.getInventory().setSelectedItem(gun);
                player.inventoryMenu.broadcastChanges();
                GunMod.LOGGER.info("[M63] auto-equipped {} with scope {} into hotbar slot {}",
                        GUN_ID, SCOPE_ID, slot);
            } catch (Throwable t) {
                GunMod.LOGGER.error("[M63] auto-equip failed", t);
            }
        });
    }
}
