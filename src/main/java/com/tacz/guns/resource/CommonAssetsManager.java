package com.tacz.guns.resource;

import com.google.common.collect.ImmutableMap;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.JsonElement;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.tacz.guns.api.vmlib.LuaGunLogicConstant;
import com.tacz.guns.api.vmlib.LuaLibrary;
import com.tacz.guns.crafting.GunSmithTableIngredient;
import com.tacz.guns.crafting.GunSmithTableRecipe;
import com.tacz.guns.crafting.result.GunSmithTableResult;
import com.tacz.guns.init.ModRecipe;
import com.tacz.guns.network.NetworkHandler;
import com.tacz.guns.network.message.ServerMessageSyncGunPack;
import com.tacz.guns.resource.filter.RecipeFilter;
import com.tacz.guns.resource.index.*;
import com.tacz.guns.resource.manager.*;
import com.tacz.guns.resource.network.CommonNetworkCache;
import com.tacz.guns.resource.network.DataType;
import com.tacz.guns.resource.pojo.AttachmentVariantIndexPOJO;
import com.tacz.guns.resource.pojo.SlotAdapterIndexPOJO;
import com.tacz.guns.resource.pojo.data.attachment.AttachmentData;
import com.tacz.guns.resource.pojo.data.attachment.SlotAdapterData;
import com.tacz.guns.resource.pojo.data.attachment.VariantData;
import com.tacz.guns.resource.pojo.data.block.BlockData;
import com.tacz.guns.resource.pojo.data.block.TabConfig;
import com.tacz.guns.resource.pojo.data.gun.BuiltInAttachment;
import com.tacz.guns.resource.pojo.data.gun.ExtraDamage;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.resource.pojo.data.gun.Ignite;
import com.tacz.guns.resource.pojo.data.loot.LootTableInjection;
import com.tacz.guns.resource.pojo.data.recipe.TableRecipe;
import com.tacz.guns.resource.serialize.*;
import com.tacz.guns.util.AllowAttachmentTagMatcher;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.TagsUpdatedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.apache.commons.lang3.tuple.Pair;
import org.jetbrains.annotations.Nullable;
import org.luaj.vm2.LuaTable;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

@EventBusSubscriber
public class CommonAssetsManager implements ICommonResourceProvider {
    private static CommonAssetsManager INSTANCE;

    /** 26.3: Identifier.Serializer was removed; a plain string adapter is equivalent. */
    private static final TypeAdapter<Identifier> IDENTIFIER_ADAPTER = new TypeAdapter<>() {
        @Override
        public void write(JsonWriter out, Identifier value) throws IOException {
            out.value(value.toString());
        }

        @Override
        public Identifier read(JsonReader in) throws IOException {
            return Identifier.parse(in.nextString());
        }
    };

    public static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(Identifier.class, IDENTIFIER_ADAPTER)
            .registerTypeAdapter(Pair.class, new PairSerializer())
            .registerTypeAdapter(GunSmithTableIngredient.class, new GunSmithTableIngredientSerializer())
            .registerTypeAdapter(GunSmithTableResult.class, new GunSmithTableResultSerializer())
            .registerTypeAdapter(BuiltInAttachment.class, new BuiltInAttachmentSerializer())
            .registerTypeAdapter(ExtraDamage.DistanceDamagePair.class, new DistanceDamagePairSerializer())
            .registerTypeAdapter(Vec3.class, new Vec3Serializer())
            .registerTypeAdapter(Ignite.class, new IgniteSerializer())
            .registerTypeAdapter(RecipeFilter.class, new RecipeFilter.Deserializer())
            .registerTypeAdapter(CommonGunIndex.class, new CommonGunIndexSerializer())
            .registerTypeAdapter(CommonAmmoIndex.class, new CommonAmmoIndexSerializer())
            .registerTypeAdapter(CommonAttachmentIndex.class, new CommonAttachmentIndexSerializer())
            .registerTypeAdapter(CommonBlockIndex.class, new CommonBlockIndexSerializer())
            .registerTypeAdapter(TabConfig.class, new TabConfig.Deserializer())
            .create();

    private final List<INetworkCacheReloadListener> listeners = new ArrayList<>();
    private List<ServerMessageSyncGunPack> networkSyncMessages = List.of();
    private CommonDataManager<GunData> gunData;
    private CommonDataManager<AttachmentData> attachmentData;
    private CommonDataManager<VariantData> attachmentVariantData;
    private CommonDataManager<SlotAdapterData> slotAdapterData;
    private CommonDataManager<BlockData> blockData;
    private CommonDataManager<CommonAmmoIndex> ammoIndex;
    private CommonDataManager<CommonGunIndex> gunIndex;
    private CommonDataManager<CommonAttachmentIndex> attachmentIndex;
    private CommonDataManager<CommonAttachmentVariantIndex> attachmentVariantIndex;
    private CommonDataManager<CommonSlotAdapterIndex> slotAdapterIndex;
    private CommonDataManager<CommonBlockIndex> blockIndex;
    private RecipeFilterManager recipeFilterManager;
    private LootInjectionManager lootInjectionManager;

    private AttachmentsTagManager attachmentsTagManager;
    List<LuaLibrary> libList = List.of(new LuaGunLogicConstant());
    private final ScriptManager scriptManager = new ScriptManager(new FileToIdConverter("scripts", ".lua"), libList);

    public void reloadAndRegister(Consumer<PreparableReloadListener> register) {
        // 这里会顺序重载，所以需要把index这种依赖data的放在后面
        gunData = register(new GunDataManager());
        attachmentData = register(new AttachmentDataManager());
        attachmentVariantData = register(new CommonDataManager<>(DataType.ATTACHMENT_VARIANT_DATA, VariantData.class, GSON, "data/attachment_variants", "AttachmentVariantDataLoader"));
        slotAdapterData = register(new CommonDataManager<>(DataType.SLOT_ADAPTER_DATA, SlotAdapterData.class, GSON, "data/slot_adapters", "SlotAdapterDataLoader"));
        attachmentsTagManager = register(new AttachmentsTagManager());
        recipeFilterManager = register(new RecipeFilterManager());
        lootInjectionManager = new LootInjectionManager();
        register.accept(lootInjectionManager);
        blockData = register(new CommonDataManager<>(DataType.BLOCK_DATA, BlockData.class, GSON, "data/blocks", "BlockDataLoader"));
        register.accept(scriptManager);

        ammoIndex = register(new CommonDataManager<>(DataType.AMMO_INDEX, CommonAmmoIndex.class, GSON, "index/ammo", "AmmoIndexLoader"));
        gunIndex = register(new GunIndexManager());
        attachmentIndex = register(new CommonDataManager<>(DataType.ATTACHMENT_INDEX, CommonAttachmentIndex.class, GSON, "index/attachments", "AttachmentIndexLoader"));
        attachmentVariantIndex = register(new CommonDataManager<>(DataType.ATTACHMENT_VARIANT_INDEX, CommonAttachmentVariantIndex.class, GSON, "index/attachment_variants", "AttachmentVariantIndexLoader") {
            @Override
            protected CommonAttachmentVariantIndex parseJson(com.google.gson.JsonElement element) {
                return CommonAttachmentVariantIndex.getInstance(getGson().fromJson(element, AttachmentVariantIndexPOJO.class));
            }
        });
        slotAdapterIndex = register(new CommonDataManager<>(DataType.SLOT_ADAPTER_INDEX, CommonSlotAdapterIndex.class, GSON, "index/slot_adapters", "SlotAdapterIndexLoader") {
            @Override
            protected CommonSlotAdapterIndex parseJson(com.google.gson.JsonElement element) {
                return CommonSlotAdapterIndex.getInstance(getGson().fromJson(element, SlotAdapterIndexPOJO.class));
            }
        });
        blockIndex = register(new CommonDataManager<>(DataType.BLOCK_INDEX, CommonBlockIndex.class, GSON, "index/blocks", "BlockIndexLoader"));

        listeners.forEach(register);
        // 26.3: reload(SharedState, taskExecutor, PreparationBarrier, reloadExecutor)
        register.accept((currentReload, taskExecutor, barrier, reloadExecutor) -> {
            return barrier
                    .wait(Void.TYPE)
                    .thenRunAsync(() -> {
                        AllowAttachmentTagMatcher.resetCache();
                        networkSyncMessages = ServerMessageSyncGunPack.createMessages(getNetworkCache());
                    }, reloadExecutor);
        });
    }

    private <T extends INetworkCacheReloadListener> T register(T listener) {
        listeners.add(listener);
        return listener;
    }

    public Map<DataType, Map<Identifier, String>> getNetworkCache() {
        ImmutableMap.Builder<DataType, Map<Identifier, String>> builder = ImmutableMap.builder();
        for (INetworkCacheReloadListener listener : listeners) {
            builder.put(listener.getType(), listener.getNetworkCache());
        }
        // M53: 26.3 客户端不再同步原版配方，工作台配方改由本模组通道下发。
        builder.put(DataType.RECIPES, collectGunSmithTableRecipeJson());
        return builder.build();
    }

    /**
     * M53 / D4：把服务端已加载的工作台配方序列化成 {@code TableRecipe} JSON，
     * 交给既有的 {@code ServerMessageSyncGunPack} 通道同步到客户端。
     */
    private Map<Identifier, String> collectGunSmithTableRecipeJson() {
        if (this.recipeManager == null) {
            return Map.of();
        }
        ImmutableMap.Builder<Identifier, String> builder = ImmutableMap.builder();
        DynamicOps<JsonElement> ops = this.registryLookup == null
                ? JsonOps.INSTANCE
                : RegistryOps.create(JsonOps.INSTANCE, this.registryLookup);
        for (RecipeHolder<?> holder : this.recipeManager.getRecipes()) {
            if (holder.value() instanceof GunSmithTableRecipe recipe) {
                TableRecipe table = new TableRecipe(recipe.getInputs(), recipe.getResult());
                TableRecipe.CODEC.codec()
                        .encodeStart(ops, table)
                        .result()
                        .ifPresent(json -> builder.put(holder.id().identifier(), GSON.toJson(json)));
            }
        }
        return builder.build();
    }

    @Nullable
    @Override
    public GunData getGunData(Identifier id) {
        return gunData.getData(id);
    }

    @Nullable
    @Override
    public AttachmentData getAttachmentData(Identifier id) {
        return attachmentData.getData(id);
    }

    @Nullable
    @Override
    public VariantData getAttachmentVariantData(Identifier id) {
        return attachmentVariantData.getData(id);
    }

    @Nullable
    @Override
    public SlotAdapterData getSlotAdapterData(Identifier id) {
        return slotAdapterData.getData(id);
    }

    @Nullable
    @Override
    public BlockData getBlockData(Identifier id) {
        return blockData.getData(id);
    }

    @Override
    @Nullable
    public RecipeFilter getRecipeFilter(Identifier id) {
        return recipeFilterManager.getFilter(id);
    }

    public List<LootTableInjection> getLootTableInjections(Identifier lootTable) {
        if (lootInjectionManager == null) {
            return List.of();
        }
        return lootInjectionManager.getInjections(lootTable);
    }

    @Nullable
    @Override
    public CommonGunIndex getGunIndex(Identifier gunId) {
        return gunIndex.getData(gunId);
    }

    @Override
    public Set<Map.Entry<Identifier, CommonGunIndex>> getAllGuns() {
        return gunIndex.getAllData().entrySet();
    }

    @Nullable
    @Override
    public CommonAmmoIndex getAmmoIndex(Identifier ammoId) {
        return ammoIndex.getData(ammoId);
    }

    @Override
    public Set<Map.Entry<Identifier, CommonAmmoIndex>> getAllAmmos() {
        return ammoIndex.getAllData().entrySet();
    }

    @Nullable
    @Override
    public CommonAttachmentIndex getAttachmentIndex(Identifier attachmentId) {
        return attachmentIndex.getData(attachmentId);
    }

    @Nullable
    @Override
    public CommonAttachmentVariantIndex getAttachmentVariantIndex(Identifier variantId) {
        return attachmentVariantIndex.getData(variantId);
    }

    @Nullable
    @Override
    public CommonSlotAdapterIndex getSlotAdapterIndex(Identifier adapterId) {
        return slotAdapterIndex.getData(adapterId);
    }

    @Override
    public Set<Map.Entry<Identifier, CommonAttachmentIndex>> getAllAttachments() {
        return attachmentIndex.getAllData().entrySet();
    }

    @Override
    public Set<Map.Entry<Identifier, CommonAttachmentVariantIndex>> getAllAttachmentVariants() {
        return attachmentVariantIndex.getAllData().entrySet();
    }

    @Override
    public Set<Map.Entry<Identifier, CommonSlotAdapterIndex>> getAllSlotAdapters() {
        return slotAdapterIndex.getAllData().entrySet();
    }

    @Override
    public LuaTable getScript(Identifier scriptId) {
        return scriptManager.getScript(scriptId);
    }

    @Nullable
    @Override
    public CommonBlockIndex getBlockIndex(Identifier blockId) {
        return blockIndex.getData(blockId);
    }

    @Override
    public Set<Map.Entry<Identifier, CommonBlockIndex>> getAllBlocks() {
        return blockIndex.getAllData().entrySet();
    }

    @Override
    public Set<String> getAttachmentTags(Identifier registryName) {
        return attachmentsTagManager.getAttachmentTags(registryName);
    }

    @Override
    public Set<String> getAllowAttachmentTags(Identifier registryName) {
        return attachmentsTagManager.getAllowAttachmentTags(registryName);
    }

    /**
     * 获取实例<br/>
     * 实例仅当内置服务器/专用服务器启动时才会被创建<br/>
     * 当客户端正连接到多人游戏时，该方法将返回 null
     * @return CommonAssetsManger实例
     */
    @Nullable
    public static CommonAssetsManager getInstance() {
        return INSTANCE;
    }

    public static void clearInstance() {
        INSTANCE = null;
    }

    /**
     * 根据当前环境选择合适的缓存<br/>
     * 当前环境为单人游戏或多人游戏的服务端时，返回CommonAssetsManger实例<br/>
     * 当前环境为多人游戏的客户端时，返回CommonNetworkCache实例
     * @return ICommonResourceProvider实例
     */
    public static ICommonResourceProvider get() {
        return INSTANCE == null ? CommonNetworkCache.INSTANCE : INSTANCE;
    }

    @SubscribeEvent
    public static void onReload(AddServerReloadListenersEvent event) {
        var commonAssetsManager = new CommonAssetsManager();
        // 26.3: addListener now requires a unique Identifier key for dependency sorting.
        AtomicInteger listenerIndex = new AtomicInteger();
        commonAssetsManager.reloadAndRegister(listener -> event.addListener(
                Identifier.fromNamespaceAndPath("tacz", "common_assets_" + listenerIndex.getAndIncrement()), listener));
        INSTANCE = commonAssetsManager;
        INSTANCE.recipeManager = event.getServerResources().getRecipeManager();
        // M60: 编码 Ingredient 的 HolderSetCodec 只在 RegistryOps 下按 tag key 序列化；
        // 用裸 JsonOps 会走 input.stream() 解引用尚未绑定的 tag。
        INSTANCE.registryLookup = event.getServerResources().getRegistryLookup();
    }

    public RecipeManager recipeManager;

    /** 本次 reload 的 registry 上下文（组件/tag 绑定前的只读 lookup）。 */
    @Nullable
    public HolderLookup.Provider registryLookup;

    /**
     * 这个事件理论上会在server resource已经完成重载和传输到客户端之前触发<br/>
     * 尝试根据common data初始化延迟加载的配方
     * @param event
     */
    @SubscribeEvent
    public static void onReload(TagsUpdatedEvent.ServerDataLoad event) {
        // 26.3: UpdateCause enum + getRegistryAccess() -> sealed subclasses + getRegistries().
        if (getInstance() !=null && getInstance().recipeManager != null) {
            // M53: getAllRecipesFor 在 26.3 已删除，改为遍历 getRecipes() 按值类型过滤。
            List<GunSmithTableRecipe> recipes = getInstance().recipeManager.getRecipes().stream()
                    .filter(holder -> holder.value() instanceof GunSmithTableRecipe)
                    .map(holder -> (GunSmithTableRecipe) holder.value())
                    .toList();
            for (GunSmithTableRecipe recipe : recipes) {
                recipe.init(event.getRegistries());
            }
        }
    }


    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        clearInstance();
    }

    @SubscribeEvent
    public static void OnDatapackSync(OnDatapackSyncEvent event) {
        CommonAssetsManager manager = getInstance();
        if (manager == null) {
            return;
        }
        if (event.getPlayer() != null) {
            manager.networkSyncMessages.forEach(message -> NetworkHandler.sendToClientPlayer(message, event.getPlayer()));
        } else {
            event.getPlayerList().getPlayers().forEach(player ->
                    manager.networkSyncMessages.forEach(message -> NetworkHandler.sendToClientPlayer(message, player)));
        }
    }

    public static void reloadAllPack() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return;
        }
        PackRepository packrepository = server.getPackRepository();
        packrepository.reload();

        Collection<String> collection = packrepository.getSelectedIds();
        server.reloadResources(collection);
    }
}


