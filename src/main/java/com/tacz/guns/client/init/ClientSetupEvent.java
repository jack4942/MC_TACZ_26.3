package com.tacz.guns.client.init;

import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.resource.ParticleDefinitionLoader;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.client.other.ThirdPersonManager;
import com.tacz.guns.client.gui.overlay.*;
import com.tacz.guns.client.input.GunInputHandler;
import com.tacz.guns.client.gui.overlay.GunHudOverlay;
import com.tacz.guns.client.gui.overlay.HeatBarOverlay;
import com.tacz.guns.client.gui.overlay.InteractKeyTextOverlay;
import com.tacz.guns.client.gui.overlay.KillAmountOverlay;
import com.tacz.guns.client.input.*;
import com.tacz.guns.client.renderer.item.AmmoItemRenderer;
import com.tacz.guns.client.renderer.item.AttachmentItemRenderer;
import com.tacz.guns.client.renderer.item.GunSmithTableItemRenderer;
import com.tacz.guns.client.renderer.item.TaczBedrockItemModel;
import com.tacz.guns.client.renderer.other.GunPreviewRenderer;
import com.tacz.guns.client.renderer.other.GunPreviewRenderState;
import com.tacz.guns.client.renderer.scope.ScopeLensRenderer;
import com.tacz.guns.client.resource.ClientAssetsManager;
import com.tacz.guns.client.sound.SoundPlayManager;
import com.tacz.guns.client.tooltip.*;
import com.tacz.guns.compat.ar.ARCompat;
import com.tacz.guns.compat.controllable.ControllableCompat;
import com.tacz.guns.compat.playeranimator.PlayerAnimatorCompat;
import com.tacz.guns.compat.shouldersurfing.ShoulderSurfingCompat;
import com.tacz.guns.inventory.tooltip.*;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.AddClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterClientTooltipComponentFactoriesEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterItemModelsEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RegisterPictureInPictureRenderersEvent;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static net.neoforged.neoforge.client.gui.VanillaGuiLayers.CROSSHAIR;

@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public class ClientSetupEvent {
    /**
     * M59：注册 26.3 数据驱动物品模型 type。{@code ItemModelResolver} 靠
     * {@code DataComponents.ITEM_MODEL}（默认＝物品注册 id）查
     * {@code assets/tacz/items/<id>.json}，所以每个 TaCZ 物品都必须有对应的 items JSON，
     * 否则 {@code ModelManager#getItemModel} 会退化成紫黑 missing model。
     * 该事件是 mod bus 事件，与 {@link FMLClientSetupEvent} 同属本类已有的订阅总线。
     */
    @SubscribeEvent
    public static void onRegisterItemModels(RegisterItemModelsEvent event) {
        event.register(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, TaczBedrockItemModel.TYPE_NAME),
                TaczBedrockItemModel.Unbaked.MAP_CODEC);
    }

    @SubscribeEvent
    public static void onClientSetup(RegisterKeyMappingsEvent event) {
        // 注册键位
        GunInputHandler.registerKeyMappings(event);
    }

    @SubscribeEvent
    public static void onClientSetup(RegisterClientTooltipComponentFactoriesEvent event) {
        // 注册文本提示
        event.register(GunTooltip.class, ClientGunTooltip::new);
        event.register(AmmoBoxTooltip.class, ClientAmmoBoxTooltip::new);
        event.register(AmmoStorageTooltip.class, ClientAmmoStorageTooltip::new);
        event.register(AttachmentItemTooltip.class, ClientAttachmentItemTooltip::new);
        event.register(BlockItemTooltip.class, ClientBlockItemTooltip::new);
    }

    /**
     * M104：注册工作台 3D 预览的 PiP 渲染器。
     *
     * <p>26.3 的 {@code GuiRenderer} 构造器接收一组 {@code PictureInPictureRenderer}，
     * 原版只塞了实体/皮肤/书/旗帜/图表五个。NeoForge 把这个列表改成可扩展的
     * mod 总线事件，注册后 {@code GuiRenderState#addPicturesInPictureState} 提交的
     * 自定义状态才有渲染器接管。
     */
    @SubscribeEvent
    public static void onRegisterPictureInPictureRenderers(RegisterPictureInPictureRenderersEvent event) {
        event.register(GunPreviewRenderState.class, GunPreviewRenderer::new);
        GunMod.LOGGER.info("[M104] RegisterPictureInPictureRenderersEvent: gun preview renderer registered");
    }

    @SubscribeEvent
    public static void onRegisterGuiOverlays(RegisterGuiLayersEvent event) {
        // 注册 HUD
        event.registerAboveAll(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "tac_gun_hud_overlay"), new GunHudOverlay());
        event.registerAboveAll(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "tac_heat_bar"), new HeatBarOverlay());
        event.registerAboveAll(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "tac_kill_amount_overlay"), new KillAmountOverlay());
        event.registerAbove(CROSSHAIR, Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "tac_interact_key_overlay"), new InteractKeyTextOverlay());
        event.registerAbove(CROSSHAIR, Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "tac_display_case_lock_hint"), new DisplayCaseLockHintOverlay());

    }

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        // 26.3: RenderHelper#initializeItemEntityStencil 已随即时 GL 状态移除；模板测试
        //       改由 ScopePass 自建 RenderPass 的 DepthStencilState 声明，无需全局初始化。

        // 注册自己的的硬编码第三人称动画
        event.enqueueWork(ThirdPersonManager::registerDefault);

        // 26.3: ItemColors / ItemProperties / ItemBlockRenderTypes 整类移除，三个注册
        //       不再是运行时 API，而是数据驱动声明：
        //         - 弹药箱染色      AmmoBoxItem#getColor      -> ItemTintSource codec
        //         - 弹药箱开合/等级 AmmoBoxItem#getStatue     -> RangeSelectItemModelProperty
        //         - 展示柜 cutout 层 ModBlocks.GUN_DISPLAY_CASE -> 方块模型 JSON render_type
        //       方法本体保留，待 M42 数据驱动地基（items/*.json）接入，届时与 R8 的
        //       SpecialModelRenderer 共用同一套物品模型声明。详见 out/client-init-map-26.3.md。

        // 初始化自己的枪包下载器
//        event.enqueueWork(ClientGunPackDownloadManager::init);

//        // 与 player animator 的兼容
//        event.enqueueWork(PlayerAnimatorCompat::init);

        // 与 Shoulder Surfing Reloaded 的兼容
        event.enqueueWork(ShoulderSurfingCompat::init);

        // 与 Controllable 的兼容
        event.enqueueWork(ControllableCompat::init);

        // 与 Accelerated Rendering 的兼容
		event.enqueueWork(ARCompat::init);

        Minecraft minecraft = Minecraft.getInstance();
        AmmoItemRenderer.INSTANCE = new AmmoItemRenderer();
        AttachmentItemRenderer.INSTANCE = new AttachmentItemRenderer();
        GunSmithTableItemRenderer.INSTANCE = new GunSmithTableItemRenderer();
    }

    @SubscribeEvent
    public static void onClientResourceReload(AddClientReloadListenersEvent event) {
        PlayerAnimatorCompat.init();
        // 26.3: registerReloadListener -> addListener(Identifier, listener)；
        //       每个 listener 需要唯一 key 用于依赖排序，按注册顺序生成。
        AtomicInteger listenerIndex = new AtomicInteger();
        Consumer<PreparableReloadListener> register = listener -> event.addListener(
                Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "client_assets_" + listenerIndex.getAndIncrement()), listener);
        event.addListener(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "sound_cache_clear"),
                (sharedState, backgroundExecutor, barrier, gameExecutor) ->
                        barrier.wait(Void.TYPE).thenRunAsync(SoundPlayManager::clearSoundResourceCache, gameExecutor));
        ClientAssetsManager.INSTANCE.reloadAndRegister(register);
        // M76：SBM 的粒子定义加载器在 M10 内联时漏注册 —— 资源一直在枪包里，
        // 但 `ParticleDefinitionLoader.getInstance().getDefinition()` 永远返回 null，
        // 于是第一人称枪焰/枪烟请求全部静默跳过（日志里只有 "not found, skipped"）。
        register.accept(ParticleDefinitionLoader.getInstance());
        if (PlayerAnimatorCompat.isInstalled()) {
            PlayerAnimatorCompat.registerReloadListener(register);
        }
    }
}
