package com.tacz.guns.client.event;

import net.minecraft.client.renderer.RenderPipelines;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.util.ARGB;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateContext;
import com.tacz.guns.api.client.animation.statemachine.AnimationStateMachine;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ReloadState;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.gui.GunRefitScreen;
import com.tacz.guns.client.renderer.crosshair.CrosshairType;
import com.tacz.guns.compat.shouldersurfing.ShoulderSurfingCompat;
import com.tacz.guns.config.client.RenderConfig;
import com.tacz.guns.util.time.GunTime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;


@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public class RenderCrosshairEvent {
    private static final Identifier HIT_ICON = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "textures/crosshair/hit/hit_marker.png");
    private static final long KEEP_TIME = 300;
    private static boolean isRefitScreen = false;
    private static long hitTimestamp = -1L;
    private static long killTimestamp = -1L;
    private static long headShotTimestamp = -1L;

    /** M127 dev：准星为什么没画出来 —— 每个提前返回点单独计数，探针读这些值。 */
    public static int devFrames;
    public static int devDrawn;
    public static int devSkipPlayer;
    public static int devSkipNoGun;
    public static int devSkipReload;
    public static int devSkipRefit;
    public static int devSkipAim;
    public static int devSkipAnim;
    public static int devSkipCamera;

    public static void devResetCounters() {
        devFrames = 0;
        devDrawn = 0;
        devSkipPlayer = 0;
        devSkipNoGun = 0;
        devSkipReload = 0;
        devSkipRefit = 0;
        devSkipAim = 0;
        devSkipAnim = 0;
        devSkipCamera = 0;
    }

    /**
     * 当玩家手上拿着枪时，播放特定动画、或瞄准时需要隐藏准心
     */
    @SubscribeEvent(receiveCanceled = true)
    public static void onRenderCrosshair(RenderGuiLayerEvent.Pre event) {
        if (event.getName().equals(VanillaGuiLayers.CROSSHAIR)) {
            devFrames++;
            LocalPlayer player = Minecraft.getInstance().player;
            if (player == null || player.isSpectator()) {
                devSkipPlayer++;
                return;
            }
            if (!IGun.mainHandHoldGun(player)) {
                devSkipNoGun++;
                return;
            }
            // 全面替换成自己的
            event.setCanceled(true);
            // 击中显示
            Window window = Minecraft.getInstance().getWindow();
            renderHitMarker(event.getGuiGraphics(), window);
            // 换弹进行时取消准心渲染
            ReloadState reloadState = IGunOperator.fromLivingEntity(player).getSynReloadState();
            if (reloadState.getStateType().isReloading()) {
                devSkipReload++;
                return;
            }
            // 打开枪械改装界面的时候，取消准心渲染
            if (isRefitScreen) {
                devSkipRefit++;
                return;
            }
            // 播放的动画需要隐藏准心时，取消准心渲染
            ItemStack stack = player.getMainHandItem();
            if (!(stack.getItem() instanceof IGun)) {
                devSkipNoGun++;
                return;
            }

            IClientPlayerGunOperator playerGunOperator = IClientPlayerGunOperator.fromLocalPlayer(player);
            TimelessAPI.getGunDisplay(stack).ifPresent(gunIndex -> {
                // 瞄准快要完成时，取消准心渲染
                if (playerGunOperator.getClientAimingProgress(event.getPartialTick().getGameTimeDeltaPartialTick(false)) > 0.9) {
                    // 枪包可以强制显示准星
                    boolean forceShow = gunIndex.isShowCrosshair();
                    // 越肩视角可以强制显示准星
                    boolean shoulderSurfingForceShow = ShoulderSurfingCompat.showCrosshair();
                    // 两个强制都没有时，那么才允许隐藏
                    if (!forceShow && !shoulderSurfingForceShow) {
                        devSkipAim++;
                        return;
                    }
                }

                AnimationStateMachine<?> animationStateMachine = gunIndex.getAnimationStateMachine();
                if (animationStateMachine == null) {
                    devDrawn += renderCrosshair(event.getGuiGraphics(), Minecraft.getInstance().getWindow()) ? 1 : 0;
                    return;
                }
                AnimationStateContext context = animationStateMachine.getContext();
                if (context == null || !context.shouldHideCrossHair()) {
                    devDrawn += renderCrosshair(event.getGuiGraphics(), window) ? 1 : 0;
                } else {
                    devSkipAnim++;
                }
            });
        }
    }

    @SubscribeEvent
    public static void onRenderTick(RenderFrameEvent.Pre event) {
        // 奇迹的是，RenderGameOverlayEvent.PreLayer 事件中，screen 还未被赋值...
        isRefitScreen = Minecraft.getInstance().gui.screen() instanceof GunRefitScreen;
    }

    private static boolean renderCrosshair(GuiGraphicsExtractor graphics, Window window) {
        Options options = Minecraft.getInstance().options;
        // 越肩视角可以强制显示准星
        boolean shoulderSurfingForceShow = ShoulderSurfingCompat.showCrosshair();
        if (!options.getCameraType().isFirstPerson() && !shoulderSurfingForceShow) {
            devSkipCamera++;
            return false;
        }
        if (Minecraft.getInstance().gui.hud.isHidden()) {
            devSkipCamera++;
            return false;
        }
        MultiPlayerGameMode gameMode = Minecraft.getInstance().gameMode;
        if (gameMode == null) {
            devSkipCamera++;
            return false;
        }
        if (gameMode.getPlayerMode() == GameType.SPECTATOR) {
            devSkipPlayer++;
            return false;
        }
        int width = window.getGuiScaledWidth();
        int height = window.getGuiScaledHeight();

        Identifier location = CrosshairType.getTextureLocation(RenderConfig.CROSSHAIR_TYPE.get());

        float x = width / 2f - 8;
        float y = height / 2f - 8;
        graphics.blit(RenderPipelines.GUI_TEXTURED, location, (int) x, (int) y, 0, 0, 16, 16, 16, 16, ARGB.white(0.9F));
        return true;
    }

    private static void renderHitMarker(GuiGraphicsExtractor graphics, Window window) {
        long remainHitTime = GunTime.nowMillis() - hitTimestamp;
        long remainKillTime = GunTime.nowMillis() - killTimestamp;
        float offset = RenderConfig.HIT_MARKET_START_POSITION.get().floatValue();
        float fadeTime;

        if (!GunTime.isWithin(killTimestamp, KEEP_TIME)) {
            if (!GunTime.isWithin(hitTimestamp, KEEP_TIME)) {
                return;
            } else {
                fadeTime = remainHitTime;
            }
        } else {
            // 最大位移为 4 像素
            offset += (remainKillTime * 4f) / KEEP_TIME;
            fadeTime = remainKillTime;
        }

        int width = window.getGuiScaledWidth();
        int height = window.getGuiScaledHeight();
        float x = width / 2f - 8;
        float y = height / 2f - 8;

        float alpha = 1 - fadeTime / KEEP_TIME;
        int hitColor = GunTime.isWithin(headShotTimestamp, KEEP_TIME)
                ? ARGB.colorFromFloat(alpha, 1F, 0F, 0F)
                : ARGB.white(alpha);

        graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int) (x - offset), (int) (y - offset), 0, 0, 8, 8, 16, 16, hitColor);
        graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int) (x + 8 + offset), (int) (y - offset), 8, 0, 8, 8, 16, 16, hitColor);
        graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int) (x - offset), (int) (y + 8 + offset), 0, 8, 8, 8, 16, 16, hitColor);
        graphics.blit(RenderPipelines.GUI_TEXTURED, HIT_ICON, (int) (x + 8 + offset), (int) (y + 8 + offset), 8, 8, 8, 8, 16, 16, hitColor);
    }

    public static void markHitTimestamp() {
        RenderCrosshairEvent.hitTimestamp = GunTime.nowMillis();
    }

    public static void markKillTimestamp() {
        RenderCrosshairEvent.killTimestamp = GunTime.nowMillis();
    }

    public static void markHeadShotTimestamp() {
        RenderCrosshairEvent.headShotTimestamp = GunTime.nowMillis();
    }

    public static void resetTimestamps() {
        hitTimestamp = -1L;
        killTimestamp = -1L;
        headShotTimestamp = -1L;
    }
}
