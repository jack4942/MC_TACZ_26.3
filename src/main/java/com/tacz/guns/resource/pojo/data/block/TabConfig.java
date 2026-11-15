package com.tacz.guns.resource.pojo.data.block;

import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.DefaultAssets;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.init.ModItems;
import com.tacz.guns.resource.convert.LegacyItemStackUpgrader;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Type;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 工作台 tab 配置。
 *
 * <p><b>M71：不再是 record —— icon 必须惰性解析。</b>26.3 的
 * {@code ItemStack.CODEC} 走 {@code Item.CODEC_WITH_BOUND_COMPONENTS}，而枪包的
 * {@code BlockDataLoader} 在<b>数据包解析期</b>运行，那时物品默认组件尚未绑定，
 * 直接解析带 {@code components} 的 icon 会抛
 * {@code Item ... does not have components yet}（旧 {"item","nbt"} 写法则先报
 * {@code No key id}）。因此解析期只把 icon 的原始 JSON 挂起，等 GUI / 菜单真正取
 * icon 时再解析并缓存；组件仍未绑定就保持挂起、下次访问重试。
 * 与 M60 {@code GunSmithTableResult#materializeCustom} 是同一套时序处理。
 */
public final class TabConfig {
    public static final Identifier TAB_AMMO = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "ammo");

    public static final Identifier TAB_PISTOL = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "pistol");
    public static final Identifier TAB_SNIPER = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "sniper");
    public static final Identifier TAB_DMR = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "dmr");
    public static final Identifier TAB_RIFLE = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "rifle");
    public static final Identifier TAB_SHOTGUN = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "shotgun");
    public static final Identifier TAB_SMG = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "smg");
    public static final Identifier TAB_RPG = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "rpg");
    public static final Identifier TAB_MG = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "mg");

    public static final Identifier TAB_SCOPE = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "scope");
    public static final Identifier TAB_MUZZLE = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "muzzle");
    public static final Identifier TAB_STOCK = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "stock");
    public static final Identifier TAB_GRIP = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "grip");
    public static final Identifier TAB_EXTENDED_MAG = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "extended_mag");
    public static final Identifier TAB_LASER = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "laser");

    public static final Identifier TAB_MISC = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "misc");
    public static final Identifier TAB_EMPTY = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "empty");

    private final Identifier id;
    private final String name;
    /** 数据包解析期挂起的 icon 原始 JSON；程序构造的 tab 为 null。 */
    private final JsonObject iconJson;
    /** 惰性解析结果（或程序构造时直接给定的 icon）。 */
    private volatile ItemStack icon;

    /** M72 dev：本进程里被归一化的 1.x 旧 icon 数量，供实机 A/B 取证。 */
    private static final AtomicInteger LEGACY_ICON_CONVERSIONS = new AtomicInteger();

    public static int legacyIconConversions() {
        return LEGACY_ICON_CONVERSIONS.get();
    }

    /**
     * M72：把第三方 1.x 枪包仍在用的 {@code {"item","nbt"}} 图标写法归一化为 26.3 的
     * {@code {"id","count","components"}}，让旧包不必先跑转换器也能加载。
     * 已经是新格式（有 {@code id}）时原样返回。
     *
     * <p>{@code nbt} 交给 {@link LegacyItemStackUpgrader#readNbt} 用原版
     * {@code TagParser} 转成 {@code CompoundTag}，再以 {@code toString()} 得到 SNBT，
     * 避免手写转义（M71 在这上面踩过一次）。仍只挂起 JSON、不构造 ItemStack，
     * 组件绑定时序由 {@link #icon()} 负责。
     */
    private static JsonObject normalizeIcon(JsonObject raw) {
        if (raw.has("id") || !raw.has("item")) {
            return raw;
        }
        JsonObject out = new JsonObject();
        out.add("id", raw.get("item"));
        out.addProperty("count", raw.has("count") ? raw.get("count").getAsInt() : 1);
        JsonElement nbt = raw.get("nbt");
        if (nbt != null && !nbt.isJsonNull()) {
            CompoundTag tag = LegacyItemStackUpgrader.readNbt(nbt);
            if (!tag.isEmpty()) {
                JsonObject components = new JsonObject();
                components.addProperty("minecraft:custom_data", tag.toString());
                out.add("components", components);
            }
        }
        LEGACY_ICON_CONVERSIONS.incrementAndGet();
        return out;
    }

    public TabConfig(Identifier id, String name, ItemStack icon) {
        this.id = id;
        this.name = name;
        this.iconJson = null;
        this.icon = icon;
    }

    private TabConfig(Identifier id, String name, JsonObject iconJson) {
        this.id = id;
        this.name = name;
        this.iconJson = iconJson;
        this.icon = null;
    }

    public Identifier id() {
        return id;
    }

    public String name() {
        return name;
    }

    /**
     * 取 tab 图标。首次调用时若物品默认组件已绑定就解析挂起的 JSON 并缓存；
     * 否则返回空栈但<b>不缓存失败</b>，之后任意一次访问都会重试（不依赖事件时序）。
     */
    public ItemStack icon() {
        ItemStack resolved = icon;
        if (resolved != null) {
            return resolved;
        }
        if (iconJson == null) {
            return ItemStack.EMPTY;
        }
        synchronized (this) {
            if (icon != null) {
                return icon;
            }
            try {
                icon = ItemStack.CODEC.parse(JsonOps.INSTANCE, iconJson).getOrThrow();
            } catch (RuntimeException componentsNotBoundYet) {
                // 组件尚未绑定：保持挂起，下次访问重试。
                return ItemStack.EMPTY;
            }
            return icon;
        }
    }

    /**
     * M71：默认 tab 列表必须<b>惰性</b>构造。
     *
     * <p>每个 tab 的 icon 都是真实 {@link ItemStack}，由 AmmoItemBuilder /
     * GunItemBuilder / AttachmentItemBuilder 构造。26.3 的<b>数据包解析期</b>
     * （配方 codec decode → {@code GunSmithTableResult} 构造函数读
     * {@code TabConfig.TAB_EMPTY}）远早于物品默认组件绑定，静态构造 ItemStack 会抛
     * {@code NullPointerException: Components not bound yet}，再以
     * {@code ExceptionInInitializerError} 让整个世界加载失败。
     *
     * <p>改为按需构造后，{@code TabConfig} 的类初始化只剩 {@code Identifier} 常量，
     * 早期引用安全；真正取默认 tab 的地方（GUI / 菜单）组件早已绑定。
     */
    private static volatile List<TabConfig> defaultTabs;

    public static List<TabConfig> defaultTabs() {
        List<TabConfig> tabs = defaultTabs;
        if (tabs == null) {
            synchronized (TabConfig.class) {
                tabs = defaultTabs;
                if (tabs == null) {
                    tabs = createDefaultTabs();
                    defaultTabs = tabs;
                }
            }
        }
        return tabs;
    }

    private static List<TabConfig> createDefaultTabs() {
        return List.of(
                new TabConfig(TabConfig.TAB_AMMO, "tacz.type.ammo.name", AmmoItemBuilder.create().setId(DefaultAssets.DEFAULT_AMMO_ID).build()),
                new TabConfig(TabConfig.TAB_PISTOL, "tacz.type.pistol.name", GunItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "glock_17")).forceBuild(null)),
                new TabConfig(TabConfig.TAB_SNIPER, "tacz.type.sniper.name", GunItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "ai_awp")).forceBuild(null)),
                new TabConfig(TabConfig.TAB_DMR, "tacz.type.dmr.name", GunItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "mk14")).forceBuild(null)),
                new TabConfig(TabConfig.TAB_RIFLE, "tacz.type.rifle.name", GunItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "ak47")).forceBuild(null)),
                new TabConfig(TabConfig.TAB_SHOTGUN, "tacz.type.shotgun.name", GunItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "db_short")).forceBuild(null)),
                new TabConfig(TabConfig.TAB_SMG, "tacz.type.smg.name", GunItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "hk_mp5a5")).forceBuild(null)),
                new TabConfig(TabConfig.TAB_RPG, "tacz.type.rpg.name", GunItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "rpg7")).forceBuild(null)),
                new TabConfig(TabConfig.TAB_MG, "tacz.type.mg.name", GunItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "m249")).forceBuild(null)),
                new TabConfig(TabConfig.TAB_SCOPE, "tacz.type.scope.name",  AttachmentItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "scope_acog_ta31")).build()),
                new TabConfig(TabConfig.TAB_MUZZLE, "tacz.type.muzzle.name", AttachmentItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "muzzle_compensator_trident")).build()),
                new TabConfig(TabConfig.TAB_STOCK, "tacz.type.stock.name", AttachmentItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "stock_militech_b5")).build()),
                new TabConfig(TabConfig.TAB_GRIP, "tacz.type.grip.name", AttachmentItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "grip_magpul_afg_2")).build()),
                new TabConfig(TabConfig.TAB_EXTENDED_MAG, "tacz.type.extended_mag.name", AttachmentItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "extended_mag_3")).build()),
                new TabConfig(TabConfig.TAB_LASER, "tacz.type.laser.name", AttachmentItemBuilder.create().setId(Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "laser_compact")).build()),
                new TabConfig(TabConfig.TAB_MISC, "tacz.type.misc.name", ModItems.GUN_SMITH_TABLE.get().getDefaultInstance())
        );
    }

    public static class Deserializer implements JsonDeserializer<TabConfig> {
        @Override
        public TabConfig deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
            if (!json.isJsonObject()) {
                throw new JsonParseException("TabConfig must be a JSON object");
            }
            JsonObject object = json.getAsJsonObject();
            if (!object.has("id") || !object.get("id").isJsonPrimitive()) {
                throw new JsonParseException("TabConfig must have an id");
            }
            Identifier id = context.deserialize(object.get("id"), Identifier.class);
            String name = GsonHelper.getAsString(object, "name", "tacz.type.unknown.name");
            // M71：解析期绝不碰 ItemStack.CODEC，只挂起原始 JSON（见类 javadoc）。
            // M72：顺手把 1.x 的 {"item","nbt"} 归一化成 26.3 组件格式，兼容第三方旧枪包。
            JsonObject iconJson = normalizeIcon(GsonHelper.getAsJsonObject(object, "icon"));
            return new TabConfig(id, name, iconJson);
        }
    }

    @NotNull
    public Component getName() {
        return Component.translatable(name == null ? "tacz.type.unknown.name" : name);
    }
}
