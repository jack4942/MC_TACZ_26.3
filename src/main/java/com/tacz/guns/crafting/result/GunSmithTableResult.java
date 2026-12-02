package com.tacz.guns.crafting.result;

import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.tacz.guns.GunMod;
import com.tacz.guns.resource.CommonAssetsManager;
import com.tacz.guns.resource.pojo.data.block.TabConfig;
import com.tacz.guns.resource.pojo.data.recipe.GunResult;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.component.CustomData;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

public class GunSmithTableResult {
    public static final Codec<GunSmithTableResult> CODEC = ExtraCodecs.catchDecoderException(Codec.of(GunSmithTableResult::encode, GunSmithTableResult::decode));
    public static final StreamCodec<RegistryFriendlyByteBuf, GunSmithTableResult> STREAM_CODEC = StreamCodec.composite(
        ItemStack.OPTIONAL_STREAM_CODEC, GunSmithTableResult::getResult,
        Identifier.STREAM_CODEC, GunSmithTableResult::getGroup,
        GunSmithTableResult::new
    );

    /**
     * M60: 配方结果在解码时把原始 JSON 原样留档。26.3 的物品默认组件与 tag 都要等所有
     * reload listener 跑完才绑定，网络缓存又恰好在 reload listener 里生成；若此时用
     * {@code ItemStack.CODEC} / {@code Ingredient.CODEC} 重新编码，会撞上
     * "Components not bound yet" / "unbound tag"。直接回放原始 JSON 既无损也绕开时序问题。
     */
    public static <T> DataResult<T> encode(GunSmithTableResult input, DynamicOps<T> ops, T prefix) {
        if (input.rawJson != null) {
            return DataResult.success(JsonOps.INSTANCE.convertTo(ops, input.rawJson));
        }
        // 程序化构造（非数据包解析）的结果没有留档；用 ItemStackTemplate 兜底，
        // 它走 Item.CODEC，不要求默认组件已绑定。
        Map<T, T> fields = new LinkedHashMap<>();
        fields.put(ops.createString("type"), ops.createString(CUSTOM));
        ItemStackTemplate template = input.customTemplate != null
                ? input.customTemplate
                : (input.result.isEmpty() ? null : ItemStackTemplate.fromStack(input.result));
        if (template != null) {
            T encoded = ItemStackTemplate.MAP_CODEC.codec().encodeStart(ops, template).getOrThrow();
            fields.put(ops.createString("item"), encoded);
        }
        if (input.group != null && !input.group.equals(TabConfig.TAB_EMPTY)) {
            fields.put(ops.createString("group"), ops.createString(input.group.toString()));
        }
        return DataResult.success(ops.createMap(fields));
    }

    public static <T> DataResult<Pair<GunSmithTableResult, T>> decode(DynamicOps<T> ops, T input) {
        return ops.getMap(input).map(map -> {
            JsonElement rawJson = ops.convertTo(JsonOps.INSTANCE, input);
            String typeName = Codec.STRING.fieldOf("type").decode(ops, map).getOrThrow();
            int count = Codec.INT.optionalFieldOf("count", 1).decode(ops, map).getOrThrow();
            CompoundTag extraTag = CompoundTag.CODEC.optionalFieldOf("nbt", null).decode(ops, map).getOrThrow();
            if (map.get("nbt") != null && map.get("components") != null) {
                throw new IllegalArgumentException("Recipe result cannot specify both nbt and components");
            }
            DataComponentPatch components = DataComponentPatch.CODEC.optionalFieldOf("components", DataComponentPatch.EMPTY)
                .decode(ops, map).getOrThrow();
            Identifier tabOverride = Codec.STRING.optionalFieldOf("group").decode(ops, map).getOrThrow()
                .map(raw -> raw.contains(":") ? raw : GunMod.MOD_ID + ":" + raw)
                .map(Identifier::tryParse).orElse(null);

            GunSmithTableResult result;
            switch (typeName) {
                case GunSmithTableResult.GUN,
                     GunSmithTableResult.AMMO,
                     GunSmithTableResult.ATTACHMENT -> {
                    Identifier id = Identifier.CODEC.fieldOf("id").decode(ops, map).getOrThrow();
                    RawGunTableResult raw = new RawGunTableResult(typeName, id, count);
                    if (extraTag != null) raw.setNbt(extraTag);
                    raw.setComponents(components);
                    if (typeName.equals(GunSmithTableResult.GUN)) {
                        GunResult.CODEC.parse(ops, input).result().ifPresent(raw::setExtraData);
                    }
                    result = new GunSmithTableResult(raw, tabOverride);
                }
                case GunSmithTableResult.CUSTOM -> {
                    // M60: 26.3 的 ItemStack.CODEC 走 Item.CODEC_WITH_BOUND_COMPONENTS，而物品默认组件
                    // 是在所有 reload listener（含 RecipeManager）跑完之后，由
                    // ReloadableServerResources#updateComponentsAndStaticRegistryTags 才绑定的。
                    // 配方解析期因此不能解出 ItemStack；原版用 ItemStackTemplate（Item.CODEC，无绑定校验）
                    // 表达配方产物，这里同样先解模板，等组件绑定后再物化。
                    ItemStackTemplate template = ItemStackTemplate.CODEC.fieldOf("item").decode(ops, map).getOrThrow();
                    result = new GunSmithTableResult(ItemStack.EMPTY, tabOverride);
                    result.customTemplate = template;
                    result.extraComponents = components;
                    result.extraTag = extraTag;
                }
                default -> result = new GunSmithTableResult(ItemStack.EMPTY, TabConfig.TAB_EMPTY);
            }
            result.rawJson = rawJson;
            return Pair.of(result, input);
        });
    }

    public static final String GUN = "gun";
    public static final String AMMO = "ammo";
    public static final String ATTACHMENT = "attachment";
    public static final String CUSTOM = "custom";

    private ItemStack result = ItemStack.EMPTY;
    private Identifier group = null;

    /** M60: 数据包解析时留档的原始 result JSON，供网络同步无损回放。 */
    @Nullable
    private JsonElement rawJson = null;

    @Nullable
    private RawGunTableResult raw = null;

    /**
     * M105: 物化 gun/ammo/attachment 结果需要的注册表视图。
     *
     * <p>26.3 把配方提前到 registry 加载阶段，{@code TagsUpdatedEvent.ServerDataLoad} 触发时
     * 物品的默认组件还没绑定，{@code new ItemStack(...)} 会抛
     * {@code NullPointerException: Components not bound yet}。旧实现直接让这个异常冒到
     * {@code EventBus}，服务端会以「Failed to load datapacks」拒绝启动 —— 只要枪包里
     * 真有配方被读到就必然踩到。现在把 provider 存下来，物化失败时保持挂起，
     * 之后任意一次 {@link #getResult()} 会重试（与 custom 模板同一套策略）。</p>
     */
    @Nullable
    private HolderLookup.Provider provider = null;

    /** M156：物化异常只报一次，避免每帧刷屏。 */
    private static boolean M156_WARNED;

    /** M156: 客户端兜底取注册表视图的开关（专用服务器上永不为 true，避免加载客户端类）。 */
    private static final boolean CLIENT_SIDE = net.neoforged.fml.loading.FMLEnvironment.getDist()
            == net.neoforged.api.distmarker.Dist.CLIENT;

    /**
     * M156：物化前保证有 provider。
     *
     * <p>原来的 provider 只有 {@code TagsUpdatedEvent.ServerDataLoad} 这一个来源，
     * 而 {@link #getGroup()} 既不触发物化、也不会补 provider。只要那条事件因为时序
     * （更多模组 / 更慢的 reload）没赶上，配方的 group 就永远停在 {@code tacz:empty}，
     * 工作台界面里 gun/ammo/attachment 全部被当成「无分类」丢掉 —— 只剩模组自带、
     * JSON 里写死 {@code group} 的那条画。这里补两条兜底来源：</p>
     * <ul>
     *   <li>服务端 / 单机：{@link CommonAssetsManager#registryLookup}（server reload 时就有）；</li>
     *   <li>纯客户端（联机）：当前 level 的 registryAccess。</li>
     * </ul>
     */
    private void ensureProvider() {
        if (provider != null) {
            return;
        }
        CommonAssetsManager manager = CommonAssetsManager.getInstance();
        if (manager != null && manager.registryLookup != null) {
            provider = manager.registryLookup;
            return;
        }
        if (CLIENT_SIDE) {
            provider = com.tacz.guns.client.util.ClientRegistryAccess.registries();
        }
    }

    /** M60: 26.3 配方解析期物品默认组件尚未绑定，custom 结果先以模板形式挂起。 */
    @Nullable
    private ItemStackTemplate customTemplate = null;
    @Nullable
    private DataComponentPatch extraComponents = DataComponentPatch.EMPTY;
    @Nullable
    private CompoundTag extraTag = null;

    public GunSmithTableResult(ItemStack result, @Nullable Identifier group) {
        this.result = result;
        this.group = group==null ? TabConfig.TAB_EMPTY : group;
    }


    public GunSmithTableResult(@NotNull RawGunTableResult raw) {
        this.raw = raw;
    }

    public GunSmithTableResult(@NotNull RawGunTableResult raw, @Nullable Identifier group) {
        this.raw = raw;
        this.group = group==null ? TabConfig.TAB_EMPTY : group;
    }

    public void init(HolderLookup.Provider provider) {
        this.provider = provider;
        materializeRaw();
        materializeCustom();
    }

    /**
     * 把挂起的 gun/ammo/attachment 结果物化成 ItemStack。
     * 物品默认组件尚未绑定时保持挂起（26.3 抛 NPE），等下一次 {@link #getResult()} 重试。
     */
    private void materializeRaw() {
        if (raw == null) {
            return;
        }
        ensureProvider();
        if (provider == null) {
            return;
        }
        GunSmithTableResult result;
        try {
            result = RawGunTableResult.init(provider, raw);
        } catch (NullPointerException notBoundYet) {
            // Components not bound yet —— 保持 raw 挂起，稍后重试。
            return;
        } catch (RuntimeException other) {
            // M156：getGroup() 现在会主动触发物化，异常必须就地吞掉 ——
            // 否则一条坏配方就能把整个工作台界面打崩（原来这里只读字段，永不抛）。
            if (!M156_WARNED) {
                M156_WARNED = true;
                GunMod.LOGGER.warn("[M156] failed to materialise table recipe result, keeping it pending", other);
            }
            return;
        }
        this.result = result.getResult();
        if (group == null || group.equals(TabConfig.TAB_EMPTY)) {
            this.group = result.getGroup();
        }
        this.raw = null;
    }

    /**
     * 把挂起的 custom 模板物化成 ItemStack。组件未绑定时保持挂起，
     * 之后任意一次 {@link #getResult()} 访问都会重试，因此不依赖具体事件时序。
     */
    private void materializeCustom() {
        if (customTemplate == null || !customTemplate.item().areComponentsBound()) {
            return;
        }
        ItemStack stack = customTemplate.create();
        RawGunTableResult.applyComponents(stack, extraComponents);
        if (extraTag != null && !stack.isEmpty()) {
            stack.update(DataComponents.CUSTOM_DATA, CustomData.EMPTY, data -> data.update(tag -> {
                for (String key : extraTag.keySet()) {
                    Tag value = extraTag.get(key);
                    if (value != null) {
                        tag.put(key, value);
                    }
                }
            }));
        }
        this.result = stack;
        this.customTemplate = null;
    }

    public ItemStack getResult() {
        materializeRaw();
        materializeCustom();
        return result;
    }

    /**
     * M156：取分组前先尝试物化。
     *
     * <p>gun / ammo / attachment 的 group 不是 JSON 字段，而是物化后由索引推导
     * （gun index 的 {@code type} → {@code tacz:rifle} 之类）。原实现直接读字段，
     * 一旦 {@link #init} 那次物化没成功，分组就永远是 {@code tacz:empty}，
     * 工作台把它当「无分类配方」丢弃，且不会再有第二次机会。</p>
     */
    public Identifier getGroup() {
        materializeRaw();
        materializeCustom();
        return group;
    }

    /**
     * M156 诊断：结果是否还挂在 raw/custom 模板上（即 {@link #init} 那次物化没成功）。
     * 只读，不触发重试，用于把「group 错」和「根本没物化」区分开。
     */
    public boolean hasPendingRaw() {
        return raw != null || customTemplate != null;
    }
}
