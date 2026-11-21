package com.tacz.guns.resource.convert;
import com.tacz.guns.api.util.NbtCompat;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.resource.GunPackOverlayResolver;
import com.tacz.guns.resource.PackMeta;
import com.tacz.guns.resource.pojo.data.recipe.TableRecipe;
import net.minecraft.advancements.Advancement;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.functions.LootItemFunctions;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.neoforge.common.conditions.ICondition;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class UniversalPackConverter {
    public static final String OVERLAY = "compat_1_21_1";

    /** Conversion output shape. Both targets write singular paths and c: tags --
     *  26.3 loads recipes/advancements/loot tables as registry elements whose directory comes from
     *  the registry key (`recipe/`, `advancement/`, `loot_table/`), and its NeoForge jar ships
     *  `data/c/tags/**` with zero `data/forge/**`. V26_3 additionally writes into the base data/
     *  path (no compat overlay) and keeps TaCZ legacy shapes such as recipe_id. M105 修正：
     *  此前 26.3 输出沿用复数路径与 forge: 标签，实测 199 条配方一条都进不了注册表。 */
    public enum ConversionTarget { V1_21_1, V26_3 }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int MAX_JSON_BYTES = 16 * 1024 * 1024;
    private static final Map<String, String> DIRECTORIES = Map.ofEntries(
        Map.entry("recipes", "recipe"), Map.entry("loot_tables", "loot_table"),
        Map.entry("advancements", "advancement"), Map.entry("predicates", "predicate"),
        Map.entry("item_modifiers", "item_modifier"), Map.entry("functions", "function"));
    private static final Map<String, String> TAG_DIRECTORIES = Map.of(
        "items", "item", "blocks", "block", "fluids", "fluid", "entity_types", "entity_type",
        "game_events", "game_event", "functions", "function");
    private static final Set<String> EMBEDDED_ATTACHMENTS = java.util.Arrays.stream(AttachmentType.values())
        .filter(type -> type != AttachmentType.NONE).map(type -> "Attachment" + type.name()).collect(java.util.stream.Collectors.toUnmodifiableSet());
    private static final Set<String> VANILLA_NBT = Set.of("Damage", "RepairCost", "Unbreakable", "HideFlags", "display",
        "Enchantments", "StoredEnchantments", "AttributeModifiers", "CustomModelData", "CanDestroy", "CanPlaceOn",
        "BlockEntityTag", "BlockStateTag", "EntityTag", "Potion", "CustomPotionEffects", "CustomPotionColor",
        "SkullOwner", "Fireworks", "Explosion", "Trim", "Charged", "ChargedProjectiles", "Items", "map",
        "LodestonePos", "LodestoneDimension", "LodestoneTracked", "pages", "filtered_pages", "author", "title",
        "resolved", "generation", "Decorations", "DebugProperty", "instrument", "Recipes", "ForgeCaps", "BucketVariantTag");
    private static final Set<String> VANILLA_RECIPES = Set.of("minecraft:crafting_shaped", "minecraft:crafting_shapeless",
        "minecraft:smelting", "minecraft:blasting", "minecraft:smoking", "minecraft:campfire_cooking",
        "minecraft:stonecutting", "minecraft:smithing_transform", "minecraft:smithing_trim");
    private final LegacyItemStackUpgrader items;
    private final HolderLookup.Provider registries;
    private final Map<String, String> installedVersions;
    private final PackConversionRules rules;
    private final ConversionTarget target;

    public UniversalPackConverter(HolderLookup.Provider registries, Map<String, String> installedVersions) {
        this(registries, installedVersions, PackConversionRules.defaults(), ConversionTarget.V1_21_1);
    }

    public UniversalPackConverter(HolderLookup.Provider registries, Map<String, String> installedVersions, PackConversionRules rules) {
        this(registries, installedVersions, rules, ConversionTarget.V1_21_1);
    }

    public UniversalPackConverter(HolderLookup.Provider registries, Map<String, String> installedVersions, PackConversionRules rules, ConversionTarget target) {
        items = new LegacyItemStackUpgrader(registries);
        this.registries = registries;
        this.installedVersions = Map.copyOf(installedVersions);
        this.rules = rules;
        this.target = Objects.requireNonNull(target, "target");
    }

    public record Result(PackConversionPlan report, Path reportPath, Path packPath) { }

    public Result convert(Path source, Path outputDirectory, boolean export) throws IOException {
        Path realSource = source.toRealPath();
        if (Files.isDirectory(realSource) && outputDirectory.toAbsolutePath().normalize().startsWith(realSource)) {
            throw new IOException("Conversion output must be outside the source gun pack");
        }
        List<String> reportTargets = target == ConversionTarget.V26_3
            ? List.of("26.3") : List.of("1.20.1", "1.21.1");
        PackConversionPlan plan = new PackConversionPlan(source.getFileName().toString(), reportTargets);
        plan.rulesSource = rules.source();
        Map<String, byte[]> generated = new TreeMap<>();
        String stem = source.getFileName().toString().replaceFirst("(?i)\\.zip$", "");
        Files.createDirectories(outputDirectory);
        if (Files.isDirectory(realSource) && outputDirectory.toRealPath().startsWith(realSource)) {
            throw new IOException("Conversion output resolves inside the source gun pack");
        }
        String suffix = target == ConversionTarget.V26_3 ? "-universal-26.3" : "-universal";
        Path reportPath = outputDirectory.resolve(stem + suffix + ".report.json");
        Path packPath = outputDirectory.resolve(stem + suffix + ".zip");
        if (export && Files.exists(packPath)) {
            plan.error("", "$", "OUTPUT_EXISTS", "Output already exists: " + packPath.getFileName());
            return finish(plan, reportPath, null);
        }
        try (GunPackInput input = new GunPackInput(source)) {
            plan.baseFiles = input.files.size();
            JsonObject meta = readObject(required(input, "gunpack.meta.json"));
            Set<String> existingOverlays = prepareMetadata(meta, input, plan);
            boolean replaceBase = target == ConversionTarget.V26_3;
            AdvancementConverter263 advancements = advancementConverter(packRecipes(input.files.keySet()), plan);
            if (!plan.hasErrors()) {
                for (var entry : input.files.entrySet()) {
                    String name = entry.getKey();
                    if (name.equals("gunpack.meta.json") || existingOverlays.contains(name.split("/", 2)[0])) continue;
                    if (!replaceBase && name.startsWith(OVERLAY + "/")) {
                        plan.error(name, "$", "OVERLAY_CONFLICT", "Target overlay directory already exists");
                        continue;
                    }
                    // 26.3 replaces files in place: skip any pre-existing 26.3 output overlay,
                    // but never skip base assets/data that need conversion.
                    if (replaceBase && name.startsWith(OVERLAY + "/")) continue;
                    try {
                        plan.beginFile(name);
                        String dest = pathFor(name);
                        if (!dest.equals(name) && input.files.containsKey(dest)) {
                            throw fail("$", "OUTPUT_COLLISION", "Both old and new resource paths exist: " + dest);
                        }
                        convertFile(name, entry.getValue(), generated, plan, advancements);
                        if (isLegacyRecipe(name)) plan.convertedRecipes++;
                    } catch (MigrationException e) {
                        if (isLegacyRecipe(name) && !e.code.equals("OUTPUT_COLLISION")) plan.skipRecipe(name, e.path, e.code, e.getMessage());
                        else plan.error(name, e.path, e.code, e.getMessage());
                    } catch (Exception e) {
                        if (isLegacyRecipe(name)) plan.skipRecipe(name, "$", "INVALID_DATA", message(e));
                        else plan.error(name, "$", "INVALID_DATA", message(e));
                    }
                }
            }
            if (!replaceBase && generated.isEmpty() && !plan.hasErrors()) {
                JsonObject overlays = meta.getAsJsonObject("overlays");
                JsonArray entries = overlays.getAsJsonArray("entries");
                entries.remove(entries.size() - 1);
                if (entries.isEmpty()) meta.remove("overlays");
            }
            plan.overlayFiles = generated.size();
            plan.generatedFiles.addAll(generated.keySet());
            plan.targetFormatValidated = !plan.hasErrors();
            if (export && !plan.hasErrors()) {
                writePack(input, meta, generated, packPath);
                plan.output = packPath.getFileName().toString();
                return finish(plan, reportPath, packPath);
            }
        } catch (Exception e) {
            plan.targetFormatValidated = false;
            plan.error("gunpack.meta.json", "$", "PACK_INPUT", message(e));
        }
        return finish(plan, reportPath, null);
    }

    private Set<String> prepareMetadata(JsonObject meta, GunPackInput input, PackConversionPlan plan) throws Exception {
        if (!meta.has("namespace") || meta.get("namespace").getAsString().isBlank()) {
            throw new IllegalArgumentException("Missing gun pack name in namespace metadata");
        }
        if (!Identifier.isValidNamespace(meta.get("namespace").getAsString())) {
            plan.warn("gunpack.meta.json", "$.namespace", "PACK_NAME_LABEL", "Preserved legacy pack name; resource namespaces are validated independently");
        }
        Set<String> existing = new HashSet<>();
        if (meta.has("overlays")) {
            PackMeta parsed = GSON.fromJson(meta, PackMeta.class);
            GunPackOverlayResolver.resolve(parsed, "1.20.1");
            for (var overlay : parsed.getOverlays().entries()) {
                existing.add(overlay.directory());
                if (target == ConversionTarget.V1_21_1
                        && (overlay.directory().equals(OVERLAY) || GunPackOverlayResolver.matches(overlay.minecraft(), "1.21.1"))) {
                    plan.error("gunpack.meta.json", "$.overlays", "OVERLAY_CONFLICT", "Pack already has a 1.21.1 overlay; refusing to overwrite it");
                }
            }
        }
        if (target == ConversionTarget.V1_21_1 && input.files.keySet().stream().anyMatch(name -> name.startsWith(OVERLAY + "/"))) {
            plan.error("gunpack.meta.json", "$.overlays", "OVERLAY_CONFLICT", "Target overlay directory already exists");
        }
        // A source-version overlay would have to be flattened before converting the effective old pack.
        if (meta.has("overlays")) {
            PackMeta parsed = GSON.fromJson(meta, PackMeta.class);
            if (!GunPackOverlayResolver.resolve(parsed, "1.20.1").isEmpty()) {
                plan.error("gunpack.meta.json", "$.overlays", "SOURCE_OVERLAY", "Flatten 1.20.1 overlays before converting this pack");
            }
        }
        JsonObject dependencies = meta.has("dependencies") ? meta.getAsJsonObject("dependencies") : new JsonObject();
        for (var dependency : dependencies.entrySet()) {
            if (dependency.getKey().equals("minecraft")) {
                if (!GunPackOverlayResolver.matches(dependency.getValue().getAsString(), "1.20.1")) {
                    plan.error("gunpack.meta.json", "$.dependencies.minecraft", "SOURCE_VERSION", "Pack does not declare support for 1.20.1");
                }
                continue;
            }
            String installed = installedVersions.get(dependency.getKey());
            VersionRange range = VersionRange.createFromVersionSpec(dependency.getValue().getAsString());
            if (installed == null || !range.containsVersion(new DefaultArtifactVersion(installed))) {
                plan.error("gunpack.meta.json", "$.dependencies." + dependency.getKey(), "DEPENDENCY", "Dependency is unavailable or incompatible on the target version");
            }
        }
        dependencies.addProperty("minecraft", target == ConversionTarget.V26_3 ? "[26.3,27)" : "[1.20.1],[1.21.1]");
        meta.add("dependencies", dependencies);
        // V26_3 writes converted data directly into the base data/ path, so no overlay entry is
        // needed (an overlay would be picked up by vanilla's registry loader and reparse legacy
        // shapes as 26.3 registries -- exactly the M71b failure). V1_21_1 keeps its compat overlay.
        if (target == ConversionTarget.V1_21_1) {
            JsonObject overlays = meta.has("overlays") ? meta.getAsJsonObject("overlays") : new JsonObject();
            JsonArray entries = overlays.has("entries") ? overlays.getAsJsonArray("entries") : new JsonArray();
            JsonObject entry = new JsonObject();
            entry.addProperty("directory", OVERLAY);
            entry.addProperty("minecraft", "[1.21.1]");
            entries.add(entry);
            overlays.add("entries", entries);
            meta.add("overlays", overlays);
        }
        return existing;
    }

    private void convertFile(String name, GunPackInput.Opener source, Map<String, byte[]> generated,
                             PackConversionPlan plan, AdvancementConverter263 advancements) throws IOException {
        String dest = pathFor(name);
        if (!name.endsWith(".json")) {
            if (name.endsWith(".lua") || name.endsWith(".js")) {
                String script = new String(readLimited(source), StandardCharsets.UTF_8);
                if (Pattern.compile("[.:](?:getTag|getOrCreateTag)\\s*\\(|[a-z0-9_.-]+:[a-z0-9_./-]+\\{").matcher(script).find()) {
                    throw fail("$", "SCRIPT_API", "Script uses old item NBT APIs or commands and requires manual migration");
                }
                plan.warn(name, "$", "SCRIPT_PRESERVED", "Script copied unchanged; review cross-version API compatibility in game");
            }
            if (!dest.equals(name)) {
                byte[] bytes = readLimited(source);
                String text = new String(bytes, StandardCharsets.UTF_8);
                if (Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+\\{|\\b(tag|SelectedItem)\\s*:\\s*\\{").matcher(text).find()) {
                    throw fail("$", "COMMAND_SYNTAX", "Old item NBT command syntax requires manual migration");
                }
                putGenerated(generated, dest, bytes);
            }
            return;
        }
        if (!name.startsWith("data/") && !name.startsWith("assets/")) return;
        String[] segments = name.split("/", 4);
        if (segments.length < 4) return;
        String local = segments[2] + "/" + segments[3];
        if (name.startsWith("data/") && !Set.of("recipes", "loot_tables", "tacz_loot_injectors", "tags", "advancements", "predicates", "item_modifiers").contains(segments[2])
                && !local.startsWith("data/blocks/")) return;
        JsonElement original;
        try (InputStream stream = source.open(); JsonReader reader = new JsonReader(new InputStreamReader(new ByteArrayInputStream(readLimited(stream)), StandardCharsets.UTF_8))) {
            original = JsonParser.parseReader(reader);
            try {
                if (reader.peek() != JsonToken.END_DOCUMENT) plan.warn(name, "$", "TRAILING_JSON_CONTENT", "Trailing source content preserved; only the first JSON value is used, as by the legacy loader");
            } catch (IOException e) {
                plan.warn(name, "$", "TRAILING_JSON_CONTENT", "Trailing source content preserved; only the first JSON value is used, as by the legacy loader");
            }
        }
        JsonElement converted = original.deepCopy();
        if (name.startsWith("data/")) {
            if (segments[2].equals("recipes")) {
                convertRecipe(converted.getAsJsonObject(), plan);
            } else if (local.startsWith("data/blocks/")) {
                convertTabs(converted.getAsJsonObject(), plan);
            } else if (segments[2].equals("loot_tables") || segments[2].equals("tacz_loot_injectors")) {
                convertLegacyPredicatesIfNeeded(converted, plan);
                convertLoot(converted, null, "$", plan);
                validateTarget(Shape.LOOT, converted, plan, "$");
            } else if (segments[2].equals("tags")) {
                convertTagFile(converted.getAsJsonObject(), plan);
            } else if (segments[2].equals("advancements")) {
                if (target == ConversionTarget.V26_3) {
                    // 26.3 的 advancement 是注册表元素，走 vanilla codec；旧形状必须整形成 26.3 形状。
                    advancements.convert(converted.getAsJsonObject(), plan);
                } else {
                    upgradeAdvancementIcon(converted.getAsJsonObject(), plan);
                }
                convertLegacyPredicatesIfNeeded(converted, plan);
                validateTarget(Shape.ADVANCEMENT, converted, plan, "$");
            } else if (segments[2].equals("predicates")) {
                convertLegacyPredicatesIfNeeded(converted, plan);
                validateTarget(Shape.LOOT, converted, plan, "$");
            } else if (segments[2].equals("item_modifiers")) {
                convertLegacyPredicatesIfNeeded(converted, plan);
                JsonObject wrapper = new JsonObject();
                JsonArray functions = converted.isJsonArray() ? converted.getAsJsonArray() : new JsonArray();
                if (!converted.isJsonArray()) functions.add(converted);
                wrapper.add("functions", functions);
                convertLoot(wrapper, null, "$", plan);
                converted = wrapper.get("functions");
                validateTarget(Shape.ITEM_MODIFIER, converted, plan, "$");
            }
            if (converted.isJsonObject()) convertConditions(converted.getAsJsonObject(), "$", plan);
            rejectUnconvertedForge(converted, "$");
        } else {
            // No current client POJO declares ItemStack fields. Do not rewrite unrelated objects by shape.
            if (containsField(converted, "nbt")) {
                throw fail("$", "CLIENT_ITEM_ADAPTER", "Client resource contains NBT; its field requires a schema-specific adapter");
            }
        }
        if (!dest.equals(name) || !converted.equals(original)) {
            putGenerated(generated, dest, GSON.toJson(converted).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Which target contract {@link #validateTarget} should enforce. */
    private enum Shape { TACZ_RECIPE, VANILLA_RECIPE, ADVANCEMENT, LOOT, ITEM_MODIFIER, INGREDIENT }

    /** V26_3 output keeps TaCZ legacy shapes (recipe_id, entity.type, tag predicates) that TaCZ's
     *  own loader reads; vanilla 26.3 codecs would reject them, so codec validation is skipped there.
     *  Item/component upgrades are still validated by LegacyItemStackUpgrader itself.
     *
     *  <p>V1_21_1 is the mirror image: the only codecs on the classpath are 26.3's, and 26.3 changed
     *  the dispatch key, the recipe_crafted field, the entity sub-predicate namespace and the
     *  ingredient shape. Running them on 1.21.1 output reported eleven false {@code INVALID_DATA}
     *  errors per pack (M110) and forced {@code status=failed}. M110 replaces that with an explicit
     *  1.21.1 shape gate; TaCZ's own recipe codec is shape-stable between the targets and stays. */
    private void validateTarget(Shape shape, JsonElement json, PackConversionPlan plan, String path) {
        if (target != ConversionTarget.V1_21_1) return;
        switch (shape) {
            // 26.3 的 TaCZ / vanilla recipe codec 都建立在 26.3 的 Ingredient 之上（字符串形式），
            // 用它校验 1.21.1 的映射形式成分会把每条配方都判成 INVALID_DATA，于是 199 条全被跳过。
            case TACZ_RECIPE, VANILLA_RECIPE -> TargetShapeCheck1211.recipe(json.getAsJsonObject(), plan, path);
            case ADVANCEMENT -> TargetShapeCheck1211.advancement(json.getAsJsonObject(), plan, path);
            case LOOT, ITEM_MODIFIER -> TargetShapeCheck1211.loot(json, plan, path);
            case INGREDIENT -> TargetShapeCheck1211.ingredient(json, plan, path);
        }
    }

    /** Upgrade advancement display icons from item/nbt to components for both targets; the 26.3
     *  default gun pack stores icons in component form, so this conversion is shared. */
    private void upgradeAdvancementIcon(JsonObject advancement, PackConversionPlan plan) {
        if (advancement.has("display") && advancement.getAsJsonObject("display").has("icon")) {
            JsonObject display = advancement.getAsJsonObject("display");
            display.add("icon", items.upgrade(display.getAsJsonObject("icon"), plan, "$.display.icon"));
            plan.converted("$.display.icon", "upgrade_item_stack");
        }
    }

    private void convertRecipe(JsonObject recipe, PackConversionPlan plan) {
        if (!recipe.has("type")) throw fail("$.type", "RECIPE_TYPE", "Recipe is missing its type");
        String type = recipe.get("type").getAsString();
        convertConditions(recipe, "$", plan);
        if (type.equals("tacz:gun_smith_table_crafting")) {
            JsonArray materials = recipe.getAsJsonArray("materials");
            for (int i = 0; i < materials.size(); i++) {
                JsonObject material = materials.get(i).getAsJsonObject();
                normalizeLegacyCount(material, "$.materials[" + i + "].count", plan);
                material.add("item", ingredient(material.get("item"), "$.materials[" + i + "].item", plan));
            }
            JsonObject result = recipe.getAsJsonObject("result");
            if (!result.has("type")) throw fail("$.result.type", "RESULT_TYPE", "TACZ recipe result is missing its type");
            String resultType = result.get("type").getAsString();
            if (resultType.equals("custom")) {
                result.add("item", items.upgrade(result.getAsJsonObject("item"), plan, "$.result.item"));
                plan.converted("$.result.item", "upgrade_item_stack");
                if (result.remove("nbt") != null) {
                    plan.warn("", "$.result.nbt", "IGNORED_LEGACY_FIELD", "Removed outer custom-result NBT which 1.20.1 did not apply");
                }
            } else if (Set.of("gun", "ammo", "attachment").contains(resultType)) {
                normalizeLegacyCount(result, "$.result.count", plan);
                if (result.has("components")) throw fail("$.result.components", "SOURCE_COMPONENTS", "Source recipe already contains 1.21.1 component data");
                if (result.has("nbt")) {
                    String itemId = switch (resultType) {
                        case "gun" -> "tacz:modern_kinetic_gun";
                        case "ammo" -> "tacz:ammo";
                        default -> "tacz:attachment";
                    };
                    result.add("components", items.upgradeComponents(itemId, result.remove("nbt"), plan, "$.result"));
                    plan.converted("$.result.components", "upgrade_typed_result_components");
                }
            } else throw fail("$.result.type", "RESULT_TYPE", "Unknown TACZ recipe result type: " + resultType);
            validateTarget(Shape.TACZ_RECIPE, recipe, plan, "$");
        } else if (VANILLA_RECIPES.contains(type) || type.startsWith("minecraft:crafting_special_")) {
            if (recipe.has("key")) {
                JsonObject key = recipe.getAsJsonObject("key");
                for (String symbol : new ArrayList<>(key.keySet())) key.add(symbol, ingredient(key.get(symbol), "$.key." + symbol, plan));
            }
            if (recipe.has("ingredients")) {
                JsonArray array = recipe.getAsJsonArray("ingredients");
                for (int i = 0; i < array.size(); i++) array.set(i, ingredient(array.get(i), "$.ingredients[" + i + "]", plan));
            }
            for (String field : List.of("ingredient", "template", "base", "addition")) {
                if (recipe.has(field)) recipe.add(field, ingredient(recipe.get(field), "$." + field, plan));
            }
            if (recipe.has("result")) {
                JsonElement result = recipe.get("result");
                JsonObject oldItem = result.isJsonObject() ? result.getAsJsonObject() : new JsonObject();
                if (result.isJsonPrimitive()) oldItem.addProperty("item", result.getAsString());
                recipe.add("result", items.upgrade(oldItem, plan, "$.result"));
                plan.converted("$.result", "upgrade_item_stack");
            }
            validateTarget(Shape.VANILLA_RECIPE, recipe, plan, "$");
        } else throw fail("$.type", "RECIPE_ADAPTER", "Recipe serializer requires an adapter: " + type);
    }

    private JsonElement ingredient(JsonElement input, String path, PackConversionPlan plan) {
        if (input == null) throw fail(path, "INGREDIENT", "Missing ingredient");
        if (input.isJsonArray()) {
            JsonArray out = new JsonArray();
            for (int i = 0; i < input.getAsJsonArray().size(); i++) out.add(ingredient(input.getAsJsonArray().get(i), path + "[" + i + "]", plan));
            return out;
        }
        JsonObject object = input.getAsJsonObject().deepCopy();
        String type = object.has("type") ? object.get("type").getAsString() : "minecraft:item";
        if (type.equals("forge:nbt")) throw fail(path, "STRICT_NBT", "Strict Forge share-tag matching has no verified component equivalent");
        if (type.equals("forge:partial_nbt")) {
            CompoundTag nbt = upgradeCustomPredicate(LegacyItemStackUpgrader.readNbt(object.get("nbt")), path + ".nbt", 0);
            JsonObject out = new JsonObject();
            out.addProperty("type", "tacz:nbt");
            JsonArray accepted = new JsonArray();
            if (object.has("item")) accepted.add(object.get("item"));
            else if (object.has("items")) accepted = object.getAsJsonArray("items");
            else throw fail(path, "INGREDIENT_ITEMS", "Missing item/items for partial NBT ingredient");
            out.add("items", accepted);
            out.addProperty("nbt", nbt.toString());
            out.addProperty("partial", true);
            object = out;
            plan.converted(path, "convert_partial_nbt_predicate");
        } else if (type.equals("forge:intersection") || type.equals("forge:difference")) {
            object.addProperty("type", type.replace("forge:", "neoforge:"));
            if (object.has("children")) {
                JsonArray children = object.getAsJsonArray("children");
                for (int i = 0; i < children.size(); i++) children.set(i, ingredient(children.get(i), path + ".children[" + i + "]", plan));
            }
            for (String field : List.of("base", "subtracted")) if (object.has(field)) object.add(field, ingredient(object.get(field), path + "." + field, plan));
        } else if (!type.equals("minecraft:item")) {
            throw fail(path + ".type", "INGREDIENT_ADAPTER", "Ingredient requires an adapter: " + type);
        }
        if (object.has("tag")) {
            String before = object.get("tag").getAsString();
            PackConversionRules.Rule rule = rule(before, path + ".tag", plan);
            if (rule != null) {
                object.remove("tag");
                if (rule.tag() != null) object.addProperty("tag", rule.tag());
                else if (rule.item() != null) {
                    object.remove("type");
                    object.addProperty("item", rule.item());
                    plan.warn("", path, "TAG_ITEM_FALLBACK", "Mapped " + before + " to the single item " + rule.item());
                } else {
                    object.addProperty("type", "neoforge:intersection");
                    JsonArray children = new JsonArray();
                    for (String tag : rule.allOf()) {
                        JsonObject child = new JsonObject();
                        child.addProperty("tag", tag);
                        children.add(child);
                    }
                    object.add("children", children);
                }
                plan.converted(path + ".tag", "apply_item_tag_rule");
            }
        }
        if (target == ConversionTarget.V26_3) {
            // 26.3 的 Ingredient codec 只接受「字符串 / #tag 字符串 / 显式 map」。
            // 纯 tag / 纯 item 一律压成字符串形式；交集等复杂形状继续走显式 map。
            if (object.size() == 1 && object.has("tag")) {
                plan.converted(path, "stringify_tag_ingredient");
                return new JsonPrimitive("#" + object.get("tag").getAsString());
            }
            if (object.size() == 1 && object.has("item")) {
                plan.converted(path, "stringify_item_ingredient");
                return new JsonPrimitive(object.get("item").getAsString());
            }
        }
        validateTarget(Shape.INGREDIENT, object, plan, path);
        return object;
    }

    private void convertTabs(JsonObject block, PackConversionPlan plan) {
        if (!block.has("tabs")) return;
        JsonArray tabs = block.getAsJsonArray("tabs");
        for (int i = 0; i < tabs.size(); i++) {
            JsonObject entry = tabs.get(i).getAsJsonObject();
            entry.add("icon", items.upgrade(entry.getAsJsonObject("icon"), plan, "$.tabs[" + i + "].icon"));
            plan.converted("$.tabs[" + i + "].icon", "upgrade_item_stack");
        }
    }

    private static void normalizeLegacyCount(JsonObject object, String path, PackConversionPlan plan) {
        if (object.has("count") && object.get("count").getAsInt() < 1) {
            object.addProperty("count", 1);
            plan.converted(path, "preserve_legacy_minimum_count");
        }
    }

    private void convertLoot(JsonElement element, String inheritedItem, String path, PackConversionPlan plan) {
        if (element.isJsonArray()) {
            for (int i = 0; i < element.getAsJsonArray().size(); i++) convertLoot(element.getAsJsonArray().get(i), inheritedItem, path + "[" + i + "]", plan);
        } else if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            String item = inheritedItem;
            if (object.has("type") && object.get("type").getAsString().equals("minecraft:item") && object.has("name")) item = object.get("name").getAsString();
            for (String key : new ArrayList<>(object.keySet())) {
                if (key.equals("functions")) {
                    JsonArray converted = new JsonArray();
                    for (JsonElement function : object.getAsJsonArray(key)) {
                        JsonObject fn = function.getAsJsonObject();
                        String functionType = fn.get("function").getAsString();
                        if (functionType.equals("minecraft:set_nbt")) {
                            CompoundTag oldTag = LegacyItemStackUpgrader.readNbt(fn.get("tag"));
                            if (oldTag.keySet().stream().anyMatch(VANILLA_NBT::contains)) {
                                throw fail(path + ".functions", "LOOT_NBT_SEMANTICS", "set_nbt with vanilla fields requires a context-preserving component adapter");
                            }
                            JsonObject components = items.upgradeComponents(item == null ? "minecraft:stick" : item, fn.get("tag"), plan, path + ".functions");
                            JsonElement custom = components.remove("minecraft:custom_data");
                            if (!components.isEmpty()) {
                                JsonObject output = fn.deepCopy();
                                output.remove("tag");
                                output.addProperty("function", "minecraft:set_components");
                                output.add("components", components);
                                converted.add(output);
                            }
                            if (custom != null) {
                                JsonObject output = fn.deepCopy();
                                output.addProperty("function", "minecraft:set_custom_data");
                                output.add("tag", custom);
                                converted.add(output);
                            }
                            plan.converted(path + ".functions", "convert_custom_nbt_loot_function");
                        } else {
                            if (functionType.equals("minecraft:copy_nbt")) throw fail(path, "LOOT_FUNCTION", "copy_nbt requires a component-aware adapter");
                            convertLoot(fn, item, path + ".functions", plan);
                            converted.add(fn);
                        }
                    }
                    object.add(key, converted);
                } else convertLoot(object.get(key), item, path + "." + key, plan);
            }
        }
    }

    private void convertConditions(JsonObject object, String path, PackConversionPlan plan) {
        if (!object.has("forge:conditions")) return;
        if (object.has("neoforge:conditions")) throw fail(path, "CONDITIONS", "Both Forge and NeoForge conditions are present");
        JsonArray conditions = object.remove("forge:conditions").getAsJsonArray();
        for (JsonElement condition : conditions) convertCondition(condition.getAsJsonObject(), path + ".forge:conditions", plan);
        object.add("neoforge:conditions", conditions);
        ConversionValidation.validate(ICondition.LIST_CODEC, items.ops(), conditions, plan, path + ".neoforge:conditions");
    }

    private void convertCondition(JsonObject condition, String path, PackConversionPlan plan) {
        String type = condition.get("type").getAsString();
        if (!Set.of("forge:mod_loaded", "forge:item_exists", "forge:tag_empty", "forge:not", "forge:or", "forge:and", "forge:true", "forge:false").contains(type)) {
            throw fail(path, "CONDITION_ADAPTER", "Condition requires an adapter: " + type);
        }
        condition.addProperty("type", type.replace("forge:", "neoforge:"));
        if (type.equals("forge:mod_loaded") && condition.has("modid") && condition.get("modid").getAsString().equals("forge")) {
            throw fail(path + ".modid", "LOADER_CONDITION", "Forge-specific loader condition requires manual migration");
        }
        if (condition.has("tag")) {
            String id = condition.get("tag").getAsString();
            PackConversionRules.Rule rule = rule(id, path + ".tag", plan);
            if (rule != null) {
                if (rule.tag() != null) condition.addProperty("tag", rule.tag());
                else {
                    JsonObject exists = new JsonObject();
                    exists.addProperty("type", "neoforge:item_exists");
                    exists.addProperty("item", fallbackItem(rule, id, path + ".tag", plan));
                    condition.remove("tag");
                    condition.addProperty("type", "neoforge:not");
                    condition.add("value", exists);
                    return;
                }
            }
        }
        if (condition.has("value")) convertCondition(condition.getAsJsonObject("value"), path + ".value", plan);
        for (String key : List.of("values", "children")) {
            if (condition.has(key)) for (JsonElement child : condition.getAsJsonArray(key)) convertCondition(child.getAsJsonObject(), path + "." + key, plan);
        }
    }

    private void convertTagFile(JsonObject object, PackConversionPlan plan) {
        JsonArray values = object.getAsJsonArray("values");
        if (values == null) throw fail("$.values", "TAG_VALUES", "Tag file is missing values");
        for (int i = 0; i < values.size(); i++) {
            JsonElement entry = values.get(i);
            String path = "$.values[" + i + "]";
            if (entry.isJsonPrimitive()) values.set(i, new JsonPrimitive(tagReference(entry.getAsString(), path, plan)));
            else {
                JsonObject reference = entry.getAsJsonObject();
                reference.addProperty("id", tagReference(reference.get("id").getAsString(), path + ".id", plan));
            }
        }
    }

    private String tagReference(String value, String path, PackConversionPlan plan) {
        if (!value.startsWith("#")) {
            Identifier.parse(value);
            return value;
        }
        String id = value.substring(1);
        PackConversionRules.Rule rule = rule(id, path, plan);
        if (rule == null) return value;
        if (rule.tag() != null) return "#" + rule.tag();
        return fallbackItem(rule, id, path, plan);
    }

    private PackConversionRules.Rule rule(String id, String path, PackConversionPlan plan) {
        Identifier.parse(id);
        // M105: 26.3 的 NeoForge 通用标签同样在 c: 命名空间（data/forge/ 在 neoforge jar 内 0 文件），
        // 规则表对两个目标都要应用。
        PackConversionRules.Rule rule = rules.get(id);
        if (rule == null && id.startsWith("forge:")) {
            plan.warn("", path, "UNMAPPED_TAG", "Preserved tag without a mapping; it may be supplied by an optional mod or datapack: " + id);
        }
        return rule;
    }

    private static String fallbackItem(PackConversionRules.Rule rule, String id, String path, PackConversionPlan plan) {
        String item = rule.item() != null ? rule.item() : rule.fallbackItem();
        if (item == null) throw fail(path, "TAG_REFERENCE", "This context requires a single tag or an explicit fallback_item: " + id);
        plan.warn("", path, "TAG_ITEM_FALLBACK", "Mapped " + id + " to the single item " + item);
        return item;
    }

    private static boolean isLegacyRecipe(String name) {
        return name.matches("data/[^/]+/recipes/.+\\.json");
    }

    private AdvancementConverter263 advancementConverter(Set<String> packRecipes, PackConversionPlan plan) {
        return new AdvancementConverter263(items, id -> packRecipes.contains(id) || recipeInstalled(id),
            (reference, path) -> tagReference(reference, path, plan));
    }

    /** 引用 26.3 已删除的配方（如 {@code minecraft:armor_dye}）会让注册表出现 unbound value，
     *  整份数据包被拒。转换保持配方 id 不变，所以「包内自带」与「当前环境已注册」都算可解析；
     *  注册表拿不到时放行，避免在专用服务器之外误删条件。 */
    private boolean recipeInstalled(String id) {
        Identifier key = Identifier.tryParse(id);
        if (key == null) return false;
        return registries.lookup(Registries.RECIPE)
            .map(lookup -> lookup.get(ResourceKey.create(Registries.RECIPE, key)).isPresent())
            .orElse(true);
    }

    /** 枪包自带的配方 id：1.20.1 的 {@code recipes/} 与 26.3 的 {@code recipe/} 都算。 */
    private static Set<String> packRecipes(Set<String> files) {
        Set<String> ids = new HashSet<>();
        for (String name : files) {
            if (!name.startsWith("data/") || !name.endsWith(".json")) continue;
            String[] parts = name.split("/", 4);
            if (parts.length < 4 || !parts[2].equals("recipes") && !parts[2].equals("recipe")) continue;
            ids.add(parts[1] + ":" + parts[3].substring(0, parts[3].length() - ".json".length()));
        }
        return ids;
    }

    public static String targetPath(String source) {
        String[] parts = source.split("/", 5);
        if (parts.length >= 4 && parts[0].equals("data")) {
            parts[2] = DIRECTORIES.getOrDefault(parts[2], parts[2]);
            if (parts[2].equals("tags") && parts.length == 5) parts[3] = TAG_DIRECTORIES.getOrDefault(parts[3], parts[3]);
        }
        return String.join("/", parts);
    }

    /** 26.3 与 1.21.1 一样用单数路径（recipe/、advancement/、loot_table/）；不要再按复数输出。 */
    private String pathFor(String source) {
        return targetPath(source);
    }

    /** 26.3's TaCZ loader still reads the legacy item-predicate shape. A/B evidence:
     *  the default 26.3 gun pack contains the same `nbt` predicates and zero `predicates`
     *  wrappers, so rewriting them would break the target contract. */
    private void convertLegacyPredicatesIfNeeded(JsonElement json, PackConversionPlan plan) {
        if (target == ConversionTarget.V1_21_1) convertOldPredicates(json, "$", plan);
    }

    private static void convertOldPredicates(JsonElement json, String path, PackConversionPlan plan) {
        if (json.isJsonArray()) {
            for (int i = 0; i < json.getAsJsonArray().size(); i++) convertOldPredicates(json.getAsJsonArray().get(i), path + "[" + i + "]", plan);
        } else if (json.isJsonObject()) {
            JsonObject object = json.getAsJsonObject();
            if (object.has("nbt") && object.has("items")) {
                CompoundTag nbt = LegacyItemStackUpgrader.readNbt(object.get("nbt"));
                if (nbt.isEmpty()) throw fail(path + ".nbt", "VANILLA_PREDICATE", "Empty legacy NBT presence tests require a dedicated adapter");
                nbt = upgradeCustomPredicate(nbt, path + ".nbt", 0);
                JsonObject predicates = object.has("predicates") ? object.getAsJsonObject("predicates") : new JsonObject();
                if (predicates.has("minecraft:custom_data")) throw fail(path, "PREDICATE_CONFLICT", "Both old and new custom-data predicates are present");
                predicates.addProperty("minecraft:custom_data", nbt.toString());
                object.remove("nbt");
                object.add("predicates", predicates);
                plan.converted(path + ".nbt", "convert_custom_data_item_predicate");
            }
            // M110: 旧代码对任何深度上的 nbt/durability/potion 都直接报错，把 1.21.1 仍然合法的
            // 实体谓词（conditions.player.nbt、conditions.entity.nbt）也判成了「需要适配器」。
            // 1.21.1 的 EntityPredicate 保留 nbt 字段（TaCZ 自带的 compat_1_21_1 包就是这么写的），
            // 只有 ItemPredicate 的 nbt 被 predicates.minecraft:custom_data 取代 —— 而 ItemPredicate
            // 一定带 items，所以「有 items 才算物品谓词」是这里唯一可靠的判据。
            boolean itemPredicate = object.has("items");
            for (var field : json.getAsJsonObject().entrySet()) {
                if (itemPredicate && Set.of("durability", "potion", "stored_enchantments", "enchantments", "tag", "nbt").contains(field.getKey())) {
                    throw fail(path + "." + field.getKey(), "VANILLA_PREDICATE", "Legacy item predicate requires a component-aware adapter");
                }
                if (!field.getKey().equals("components")) convertOldPredicates(field.getValue(), path + "." + field.getKey(), plan);
            }
        }
    }

    /** Rewrite only specified attachment fields; full-stack DFU would introduce extra predicate constraints. */
    static CompoundTag upgradeCustomPredicate(CompoundTag input, String path, int depth) {
        if (depth > 16) throw fail(path, "NBT_PREDICATE", "Embedded predicate nesting exceeds 16 levels");
        CompoundTag output = input.copy();
        for (String key : input.keySet()) {
            if (VANILLA_NBT.contains(key)) throw fail(path + "." + key, "NBT_PREDICATE", "Vanilla component fields require a dedicated predicate adapter");
            if (!EMBEDDED_ATTACHMENTS.contains(key)) continue;
            if (!NbtCompat.contains(input, key, net.minecraft.nbt.Tag.TAG_COMPOUND)) throw fail(path + "." + key, "NBT_PREDICATE", "Attachment predicate must be a compound");
            CompoundTag oldStack = input.getCompoundOrEmpty(key);
            CompoundTag newStack = new CompoundTag();
            for (String field : oldStack.keySet()) {
                switch (field) {
                    case "id" -> {
                        if (!NbtCompat.contains(oldStack, field, net.minecraft.nbt.Tag.TAG_STRING)) throw fail(path, "NBT_PREDICATE", "Attachment ID must be a string");
                        Identifier.parse(oldStack.getStringOr(field, ""));
                        newStack.putString("id", oldStack.getStringOr(field, ""));
                    }
                    case "Count" -> {
                        if (!NbtCompat.containsNumeric(oldStack, field)) throw fail(path, "NBT_PREDICATE", "Attachment Count must be numeric");
                        newStack.putInt("count", oldStack.getIntOr(field, 0));
                    }
                    case "tag" -> {
                        if (!NbtCompat.contains(oldStack, field, net.minecraft.nbt.Tag.TAG_COMPOUND) || oldStack.getCompound(field).isEmpty()) {
                            throw fail(path, "NBT_PREDICATE", "Attachment NBT presence tests require a dedicated adapter");
                        }
                        CompoundTag components = new CompoundTag();
                        components.put("minecraft:custom_data", upgradeCustomPredicate(oldStack.getCompoundOrEmpty(field), path + "." + key + ".tag", depth + 1));
                        newStack.put("components", components);
                    }
                    default -> throw fail(path + "." + key + "." + field, "NBT_PREDICATE", "Unsupported legacy attachment predicate field");
                }
            }
            output.put(key, newStack);
        }
        return output;
    }

    private static void rejectUnconvertedForge(JsonElement json, String path) {
        if (json.isJsonArray()) {
            for (int i = 0; i < json.getAsJsonArray().size(); i++) rejectUnconvertedForge(json.getAsJsonArray().get(i), path + "[" + i + "]");
        } else if (json.isJsonObject()) {
            for (var field : json.getAsJsonObject().entrySet()) {
                if (field.getKey().startsWith("forge:") || (Set.of("type", "condition", "function").contains(field.getKey())
                    && field.getValue().isJsonPrimitive() && field.getValue().getAsString().startsWith("forge:"))) {
                    throw fail(path + "." + field.getKey(), "FORGE_ADAPTER", "Unconverted Forge data requires an adapter");
                }
                rejectUnconvertedForge(field.getValue(), path + "." + field.getKey());
            }
        }
    }

    private static boolean containsField(JsonElement json, String key) {
        if (json.isJsonArray()) {
            for (JsonElement child : json.getAsJsonArray()) if (containsField(child, key)) return true;
        } else if (json.isJsonObject()) {
            if (json.getAsJsonObject().has(key)) return true;
            for (JsonElement child : json.getAsJsonObject().asMap().values()) if (containsField(child, key)) return true;
        }
        return false;
    }

    private void putGenerated(Map<String, byte[]> generated, String dest, byte[] bytes) {
        String key = target == ConversionTarget.V26_3 ? dest : OVERLAY + "/" + dest;
        if (generated.putIfAbsent(key, bytes) != null) {
            throw fail("$", "OUTPUT_COLLISION", "Multiple source files map to " + dest);
        }
    }

    private static GunPackInput.Opener required(GunPackInput input, String name) throws IOException {
        GunPackInput.Opener opener = input.files.get(name);
        if (opener == null) throw new IOException("Missing " + name + " at pack root");
        return opener;
    }

    private static JsonObject readObject(GunPackInput.Opener source) throws IOException {
        return JsonParser.parseString(new String(readLimited(source), StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static byte[] readLimited(GunPackInput.Opener source) throws IOException {
        try (InputStream stream = source.open()) { return readLimited(stream); }
    }

    private static byte[] readLimited(InputStream source) throws IOException {
        byte[] bytes = source.readNBytes(MAX_JSON_BYTES + 1);
        if (bytes.length > MAX_JSON_BYTES) throw new IOException("Data file exceeds 16 MiB conversion limit");
        return bytes;
    }

    private void writePack(GunPackInput input, JsonObject meta, Map<String, byte[]> generated, Path output) throws IOException {
        boolean replaceBase = target == ConversionTarget.V26_3;
        if (!replaceBase) {
            for (String name : generated.keySet()) if (input.files.containsKey(name)) throw new IOException("Generated file conflicts with source: " + name);
        }
        Path temporary = Files.createTempFile(output.getParent(), ".universal-", ".zip.tmp");
        try {
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
                Set<String> emitted = new HashSet<>();
                for (var entry : input.files.entrySet()) {
                    String name = entry.getKey();
                    // V26_3: converted output replaces the original file at the same path.
                    if (replaceBase && generated.containsKey(name)) {
                        ZipEntry file = new ZipEntry(name);
                        file.setTime(0);
                        zip.putNextEntry(file);
                        zip.write(generated.get(name));
                        zip.closeEntry();
                        emitted.add(name);
                        continue;
                    }
                    ZipEntry file = new ZipEntry(name);
                    file.setTime(0);
                    zip.putNextEntry(file);
                    emitted.add(name);
                    if (name.equals("gunpack.meta.json")) zip.write(GSON.toJson(meta).getBytes(StandardCharsets.UTF_8));
                    else try (InputStream stream = entry.getValue().open()) { stream.transferTo(zip); }
                    zip.closeEntry();
                }
                for (var entry : generated.entrySet()) {
                    if (emitted.contains(entry.getKey())) continue;
                    ZipEntry file = new ZipEntry(entry.getKey());
                    file.setTime(0);
                    zip.putNextEntry(file);
                    zip.write(entry.getValue());
                    zip.closeEntry();
                    emitted.add(entry.getKey());
                }
            }
            // No REPLACE_EXISTING: an output created concurrently must also remain untouched.
            Files.move(temporary, output);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static Result finish(PackConversionPlan plan, Path report, Path pack) throws IOException {
        plan.finish();
        // Reports are snapshots; choose a new filename so check/export never destroy an earlier report.
        Path destination = report;
        int sequence = 1;
        while (Files.exists(destination)) destination = report.resolveSibling(report.getFileName().toString().replace(".json", "-" + sequence++ + ".json"));
        Files.writeString(destination, GSON.toJson(plan), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
        return new Result(plan, destination, pack);
    }

    private static String message(Exception e) { return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(); }
    private static MigrationException fail(String path, String code, String message) { return new MigrationException(path, code, message); }
    static final class MigrationException extends IllegalArgumentException {
        final String path;
        final String code;
        MigrationException(String path, String code, String message) { super(message); this.path = path; this.code = code; }
    }
}
