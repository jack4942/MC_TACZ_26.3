package com.tacz.guns.debug;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.util.ItemStackNbtCompat;
import com.tacz.guns.resource.convert.PackConversionRules;
import com.tacz.guns.resource.convert.UniversalPackConverter;
import net.minecraft.advancements.Advancement;
import net.minecraft.advancements.predicates.ItemPredicate;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import com.mojang.serialization.JsonOps;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * M108 dev：把 1.20.1 形状的枪包跑一遍 26.3 转换，然后用 26.3 的真实 codec 逐文件解一遍。
 *
 * <p>{@code RegistryDataLoader} 对注册表元素是硬失败：任何一个 advancement 解不动，
 * 整份数据包被拒、服务端起不来。所以这里用 {@code Advancement.CODEC}
 * （自带 {@code Advancement::validate}，会查 requirements 与 criteria 的名字对不对）
 * 在 {@code RegistryOps} 下解转换产物 —— 等价于加载期的第一道门。</p>
 *
 * <p>{@code -PtaczConvertProbe=<枪包目录名>} 打开；{@code -PtaczConvertProbeExit=true}
 * 跑完自动关服，便于无人值守。</p>
 */
@EventBusSubscriber(modid = GunMod.MOD_ID)
public final class ConvertProbe {
    private static final String PACK = System.getProperty("tacz.dev.convertProbe", "");
    private static final boolean EXIT = Boolean.getBoolean("tacz.dev.convertProbeExit");
    private static final boolean PREDICATE_PROBE = Boolean.getBoolean("tacz.dev.predicateProbe");
    /** M110: 1.21.1 target shares the converter with 26.3; pick it with -PtaczConvertTarget=1211. */
    private static final boolean TARGET_1211 = System.getProperty("tacz.dev.convertTarget", "26.3").equals("1211");

    private ConvertProbe() {
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (PREDICATE_PROBE) {
            predicateProbe(event.getServer());
        }
        if (PACK.isBlank()) {
            return;
        }
        MinecraftServer server = event.getServer();
        Path root = FMLPaths.GAMEDIR.get().resolve("tacz");
        Path source = root.resolve(PACK);
        Path output = FMLPaths.GAMEDIR.get().resolve("tacz-converted");
        var versions = new HashMap<String, String>();
        ModList.get().getMods().forEach(mod -> versions.put(mod.getModId(), mod.getVersion().toString()));
        // recipe/advancement 是 RegistryDataLoader.RELOADABLE_REGISTRIES 里的「可重载」层，
        // server.registryAccess()（compositeAccess）看不到它们，只有 reloadableRegistries 能。
        HolderLookup.Provider reloadable = server.reloadableRegistries().lookup();
        GunMod.LOGGER.info("[M108] registries: composite(recipe={}, item={}) reloadable(recipe={}, item={})",
            server.registryAccess().lookup(Registries.RECIPE).isPresent(),
            server.registryAccess().lookup(Registries.ITEM).isPresent(),
            reloadable.lookup(Registries.RECIPE).isPresent(), reloadable.lookup(Registries.ITEM).isPresent());
        try {
            var rules = PackConversionRules.load(FMLPaths.CONFIGDIR.get().resolve("tacz/gunpack-conversion-rules.json"));
            var conversionTarget = TARGET_1211
                ? UniversalPackConverter.ConversionTarget.V1_21_1
                : UniversalPackConverter.ConversionTarget.V26_3;
            GunMod.LOGGER.info("[M110] convert target={}", conversionTarget);
            var converter = new UniversalPackConverter(reloadable, versions, rules, conversionTarget);
            var result = converter.convert(source, output, true);
            var report = result.report();
            GunMod.LOGGER.info("[M108] convert {}: status={} baseFiles={} changedFiles={} convertedFields={} errors={} warnings={}",
                PACK, report.status, report.baseFiles, report.overlayFiles, report.convertedFields,
                report.diagnostics.stream().filter(d -> d.severity().equals("error")).count(),
                report.diagnostics.stream().filter(d -> d.severity().equals("warning")).count());
            report.diagnostics.stream().filter(d -> d.severity().equals("error")).limit(8)
                .forEach(d -> GunMod.LOGGER.warn("[M108]   error {} {} [{}] {}", d.file(), d.path(), d.code(), d.message()));
            report.diagnostics.stream().filter(d -> d.severity().equals("warning")).limit(8)
                .forEach(d -> GunMod.LOGGER.info("[M108]   warn  {} {} [{}] {}", d.file(), d.path(), d.code(), d.message()));
            GunMod.LOGGER.info("[M108] report: {}", result.reportPath());
            if (conversionTarget == UniversalPackConverter.ConversionTarget.V26_3) {
                audit(result.packPath(), reloadable);
            } else {
                GunMod.LOGGER.info("[M110] 1.21.1 target: 26.3 advancement codec audit skipped by design");
            }
        } catch (Exception e) {
            GunMod.LOGGER.error("[M108] convert probe failed for {}", source, e);
        }
        if (EXIT) {
            GunMod.LOGGER.info("[M108] convert probe finished -> halting");
            server.halt(false);
        }
    }

    /**
     * 26.3 里「枪装了配件」的落盘形状是 {@code AttachmentX: {id, count, components}}，
     * 所以写自定义数据谓词时必须用 components 形状。这里用模组自己的序列化器造一把
     * 装满 6 个配件的枪，再拿两种谓词各测一次 —— 只有 components 形状能匹配上。
     */
    private static void predicateProbe(MinecraftServer server) {
        HolderLookup.Provider registries = server.reloadableRegistries().lookup();
        String[][] attachments = {
            {"SCOPE", "tacz:scope_acog_ta31"}, {"MUZZLE", "tacz:muzzle_silencer_wraith"},
            {"STOCK", "tacz:stock_militech_b5"}, {"GRIP", "tacz:grip_cobra"},
            {"LASER", "tacz:laser_peq6"}, {"EXTENDED_MAG", "tacz:extended_mag_1"}};
        CompoundTag customData = new CompoundTag();
        for (String[] entry : attachments) {
            ItemStack attachment = AttachmentItemBuilder.create().setId(Identifier.parse(entry[1])).build();
            customData.put("Attachment" + entry[0], ItemStackNbtCompat.saveOptional(registries, attachment));
        }
        ItemStack gun = GunItemBuilder.create().setId(Identifier.fromNamespaceAndPath("tacz", "ak47")).build();
        gun.set(DataComponents.CUSTOM_DATA, CustomData.of(customData));
        GunMod.LOGGER.info("[M108] predicate probe: gun custom_data={}", customData);

        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        String converted = "{\"items\":\"tacz:modern_kinetic_gun\",\"predicates\":{\"minecraft:custom_data\":"
            + "\"{AttachmentSCOPE:{components:{\\\"minecraft:custom_data\\\":{}}},"
            + "AttachmentMUZZLE:{components:{\\\"minecraft:custom_data\\\":{}}}}\"}}";
        String legacy = "{\"items\":\"tacz:modern_kinetic_gun\",\"predicates\":{\"minecraft:custom_data\":"
            + "\"{AttachmentSCOPE:{tag:{}},AttachmentMUZZLE:{tag:{}}}\"}}";
        GunMod.LOGGER.info("[M108] predicate probe: components-form={} legacy-form={}",
            testItemPredicate(ops, converted, gun), testItemPredicate(ops, legacy, gun));
    }

    private static String testItemPredicate(RegistryOps<JsonElement> ops, String json, ItemStack stack) {
        var decoded = ItemPredicate.CODEC.parse(ops, JsonParser.parseString(json));
        if (decoded.error().isPresent()) {
            return "parse-error: " + decoded.error().get().message();
        }
        return decoded.result().orElseThrow().test(stack) ? "match" : "no-match";
    }

    /** 用 26.3 的 Advancement codec 把转换产物逐文件解一遍；解不动就是加载期会炸的文件。 */
    private static void audit(Path pack, HolderLookup.Provider registries) {
        if (pack == null || !Files.exists(pack)) {
            GunMod.LOGGER.warn("[M108] audit skipped: no exported pack");
            return;
        }
        RegistryOps<JsonElement> ops = RegistryOps.create(JsonOps.INSTANCE, registries);
        int files = 0, parsed = 0, failed = 0, iconFailures = 0;
        List<String> failures = new ArrayList<>();
        try (ZipFile archive = new ZipFile(pack.toFile())) {
            Enumeration<? extends ZipEntry> entries = archive.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith("data/") || !name.contains("/advancement/") || !name.endsWith(".json")) {
                    continue;
                }
                files++;
                try (InputStream stream = archive.getInputStream(entry)) {
                    JsonElement json = JsonParser.parseString(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
                    var decoded = Advancement.CODEC.parse(ops, json);
                    if (decoded.error().isPresent()) {
                        failed++;
                        failures.add(name + " -> " + decoded.error().get().message());
                        continue;
                    }
                    parsed++;
                    var display = decoded.result().orElseThrow().display();
                    if (display.isPresent() && display.get().icon().create().isEmpty()) {
                        iconFailures++;
                        failures.add(name + " -> display.icon did not materialise");
                    }
                } catch (Exception e) {
                    failed++;
                    failures.add(name + " -> " + e);
                }
            }
        } catch (Exception e) {
            GunMod.LOGGER.error("[M108] audit failed to read {}", pack, e);
            return;
        }
        GunMod.LOGGER.info("[M108] converted advancement audit: files={} parsed={} failed={} iconFailures={}",
            files, parsed, failed, iconFailures);
        failures.stream().limit(10).forEach(failure -> GunMod.LOGGER.warn("[M108]   {}", failure));
        if (files == 0) {
            GunMod.LOGGER.warn("[M108] audit found no data/*/advancement/ entries in {}", pack.getFileName());
        }
    }
}
