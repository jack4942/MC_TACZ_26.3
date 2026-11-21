package com.tacz.guns.resource.convert;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * 1.20.1 形状的 advancement -> 26.3 注册表元素。规则全部按 26.3 反编译源码核实（M106/M108）：
 *
 * <ul>
 *   <li>{@code display.icon} 是 {@code ItemStackTemplate.CODEC}（id/count/components），旧 item/nbt 要转换；</li>
 *   <li>{@code display.background} 是 {@code ClientAsset.ResourceTexture} 的 Identifier，
 *       代码里自己补 {@code textures/} 与 {@code .png}，所以这里反过来剥掉；</li>
 *   <li>{@code criteria.*.conditions} 里的战利品条件派发键是 {@code type}，1.20.1 是 {@code condition}；</li>
 *   <li>触发器的 {@code player}/{@code entity} 等字段是 {@code Holder<LootItemCondition>}，
 *       不再是裸 EntityPredicate，要包成 {@code minecraft:entity_properties}；</li>
 *   <li>EntityPredicate 是按 {@code Registries.ENTITY_SUB_PREDICATE_TYPE} 派发的 map，键带命名空间；</li>
 *   <li>ItemPredicate 只有 {@code items}/{@code count}/{@code components}/{@code predicates}，
 *       旧 {@code nbt} 变 {@code predicates.minecraft:custom_data}，旧 {@code tag} 变 {@code items: "#tag"}；</li>
 *   <li>{@code recipe_crafted.recipe_id} -> {@code recipes}；</li>
 *   <li>{@code item_used_on_block} 的 {@code item} 字段消失，拆进 {@code location} 的 all_of。</li>
 * </ul>
 *
 * <p>拿不准的形状一律抛 {@link UniversalPackConverter.MigrationException}（带路径与错误码），
 * 不做「猜一个形状」的静默改写：26.3 的数据包加载是硬失败，一个坏文件会让整包被拒。
 */
final class AdvancementConverter263 {
    /** 26.3 把 {@code minecraft:location} 注册成无字段的 PlayerTrigger，旧条件无处安放。 */
    private static final Set<String> FIELD_LESS_TRIGGERS = Set.of("minecraft:location");
    private static final Set<String> BLOCK_TRIGGERS = Set.of(
        "minecraft:enter_block", "minecraft:slide_down_block", "minecraft:bee_nest_destroyed");
    private static final Set<String> ENTITY_FIELDS = Set.of("player", "entity");
    private static final Set<String> DAMAGE_FIELDS = Set.of("killing_blow", "damage");
    private static final Set<String> DAMAGE_SOURCE_FIELDS = Set.of("direct_entity", "source_entity");
    private static final Set<String> ITEM_PREDICATE_FIELDS = Set.of(
        "tag", "items", "count", "durability", "nbt", "potion", "stored_enchantments", "enchantments", "components", "predicates");
    private static final Set<String> UNSUPPORTED_ITEM_PREDICATE_FIELDS = Set.of("durability", "potion", "stored_enchantments", "enchantments");
    private static final Set<String> ENTITY_PREDICATE_FIELDS = Set.of(
        "type", "nbt", "flags", "equipment", "vehicle", "passenger", "targeted_entity", "distance", "location",
        "stepping_on", "movement_affected_by", "effects", "team", "slots", "type_specific");
    private static final Set<String> LOCATION_PREDICATE_FIELDS = Set.of(
        "position", "biomes", "structures", "dimension", "smokey", "light", "block", "fluid", "can_see_sky");
    private static final Set<String> EQUIPMENT_SLOTS = Set.of("head", "chest", "legs", "feet", "body", "mainhand", "offhand");

    /** 解析成标签映射后的引用；入参带 '#' 表示是标签引用，返回值同样带 '#'（或退化成的物品 id）。 */
    @FunctionalInterface
    interface TagReference {
        String resolve(String reference, String path);
    }

    private final LegacyItemStackUpgrader items;
    private final Predicate<String> recipeExists;
    private final TagReference tags;

    AdvancementConverter263(LegacyItemStackUpgrader items, Predicate<String> recipeExists, TagReference tags) {
        this.items = items;
        this.recipeExists = recipeExists;
        this.tags = tags;
    }

    void convert(JsonObject advancement, PackConversionPlan plan) {
        if (advancement.has("display")) {
            convertDisplay(requireObject(advancement.get("display"), "$.display"), plan);
        }
        if (!advancement.has("criteria")) throw fail("$.criteria", "ADVANCEMENT_CRITERIA", "Advancement is missing its criteria");
        convertCriteria(advancement, plan);
    }

    private void convertDisplay(JsonObject display, PackConversionPlan plan) {
        if (display.has("icon")) {
            JsonObject icon = requireObject(display.get("icon"), "$.display.icon");
            if (icon.has("item") || icon.has("nbt")) {
                JsonObject upgraded = items.upgrade(icon, plan, "$.display.icon");
                // ItemStackTemplate.count 可省略；源文件没写就别补，免得把 23 个图标全改成显式 count:1。
                if (!icon.has("count")) upgraded.remove("count");
                display.add("icon", upgraded);
                plan.converted("$.display.icon", "upgrade_item_stack");
            } else if (!icon.has("id")) {
                throw fail("$.display.icon", "ADVANCEMENT_ICON", "Item icon is missing its id");
            }
        }
        if (display.has("background") && display.get("background").isJsonPrimitive()) {
            String source = display.get("background").getAsString();
            String normalized = textureReference(source);
            if (!normalized.equals(source)) {
                display.addProperty("background", normalized);
                plan.converted("$.display.background", "normalize_texture_reference");
            }
        }
    }

    /** {@code tacz:textures/block/uv/x.png} -> {@code tacz:block/uv/x}；已经是逻辑 id 时原样返回。 */
    static String textureReference(String value) {
        String namespace = "minecraft";
        String path = value;
        int separator = value.indexOf(':');
        if (separator >= 0) {
            namespace = value.substring(0, separator);
            path = value.substring(separator + 1);
        }
        if (path.startsWith("textures/")) path = path.substring("textures/".length());
        if (path.endsWith(".png")) path = path.substring(0, path.length() - ".png".length());
        return namespace + ":" + path;
    }

    private void convertCriteria(JsonObject advancement, PackConversionPlan plan) {
        JsonObject criteria = requireObject(advancement.get("criteria"), "$.criteria");
        List<String> dropped = new ArrayList<>();
        for (String name : List.copyOf(criteria.keySet())) {
            String path = "$.criteria." + name;
            if (!convertCriterion(requireObject(criteria.get(name), path), path, plan)) dropped.add(name);
        }
        for (String name : dropped) criteria.remove(name);
        if (criteria.isEmpty()) {
            throw fail("$.criteria", "ADVANCEMENT_EMPTY", "Every criterion referenced a recipe the target registry cannot resolve");
        }
        if (!dropped.isEmpty()) pruneRequirements(advancement, criteria, plan);
    }

    private boolean convertCriterion(JsonObject criterion, String path, PackConversionPlan plan) {
        if (!criterion.has("trigger") || !criterion.get("trigger").isJsonPrimitive()) {
            throw fail(path + ".trigger", "ADVANCEMENT_TRIGGER", "Criterion is missing its trigger");
        }
        String trigger = criterion.get("trigger").getAsString();
        if (!criterion.has("conditions")) return true;
        JsonObject conditions = requireObject(criterion.get("conditions"), path + ".conditions");
        if (FIELD_LESS_TRIGGERS.contains(trigger)) {
            if (!conditions.isEmpty()) {
                plan.warn("", path + ".conditions", "ADVANCEMENT_CONDITION_DROPPED",
                    "26.3 registers " + trigger + " as a field-less PlayerTrigger; the legacy predicate cannot be expressed and is dropped");
            }
            criterion.remove("conditions");
            return true;
        }
        if (trigger.equals("minecraft:recipe_crafted") && !recipeReferenceResolves(conditions, path, plan)) return false;
        convertConditions(trigger, conditions, path + ".conditions", plan);
        if (conditions.isEmpty()) criterion.remove("conditions");
        return true;
    }

    /** 引用 26.3 已删除的配方会让 {@code Registries.RECIPE} 出现 unbound value，整包加载失败。 */
    private boolean recipeReferenceResolves(JsonObject conditions, String path, PackConversionPlan plan) {
        JsonElement reference = conditions.has("recipe_id") ? conditions.get("recipe_id")
            : conditions.has("recipes") ? conditions.get("recipes") : null;
        if (reference == null || !reference.isJsonPrimitive()) return true;
        String id = reference.getAsString();
        if (id.startsWith("#") || recipeExists.test(id)) return true;
        plan.warn("", path, "ADVANCEMENT_MISSING_RECIPE",
            "Dropped a criterion that references " + id + ": the target registry has no such recipe, and an unbound reference rejects the whole data pack");
        return false;
    }

    private void pruneRequirements(JsonObject advancement, JsonObject criteria, PackConversionPlan plan) {
        if (!advancement.has("requirements") || !advancement.get("requirements").isJsonArray()) return;
        JsonArray pruned = new JsonArray();
        for (JsonElement group : advancement.getAsJsonArray("requirements")) {
            JsonArray kept = new JsonArray();
            for (JsonElement member : group.getAsJsonArray()) {
                if (criteria.has(member.getAsString())) kept.add(member.getAsString());
            }
            if (!kept.isEmpty()) pruned.add(kept);
        }
        if (pruned.isEmpty()) advancement.remove("requirements");
        else advancement.add("requirements", pruned);
        plan.converted("$.requirements", "prune_dropped_criteria");
    }

    private void convertConditions(String trigger, JsonObject conditions, String path, PackConversionPlan plan) {
        if (conditions.has("recipe_id")) {
            conditions.add("recipes", conditions.remove("recipe_id"));
            plan.converted(path + ".recipe_id", "rename_recipe_reference");
        }
        for (String field : List.of("items", "ingredients")) {
            if (conditions.has(field)) convertItemPredicateArray(conditions, field, path, plan);
        }
        if (trigger.equals("minecraft:item_used_on_block")) convertItemUsedOnBlock(conditions, path, plan);
        if (BLOCK_TRIGGERS.contains(trigger) && conditions.has("block")) flattenBlockPredicate(conditions, path, plan);
        if (conditions.has("item") && conditions.get("item").isJsonObject()) {
            conditions.add("item", itemPredicate(conditions.getAsJsonObject("item"), path + ".item", plan));
            plan.converted(path + ".item", "convert_item_predicate");
        }
        for (String field : ENTITY_FIELDS) {
            if (conditions.has(field)) conditions.add(field, entityCondition(conditions.get(field), path + "." + field, plan));
        }
        for (String field : DAMAGE_FIELDS) {
            if (conditions.has(field) && conditions.get(field).isJsonObject()) {
                conditions.add(field, damageSourcePredicate(conditions.getAsJsonObject(field), path + "." + field, plan));
            }
        }
        renameConditionKeys(conditions);
    }

    private void convertItemPredicateArray(JsonObject conditions, String field, String path, PackConversionPlan plan) {
        JsonElement value = conditions.get(field);
        if (!value.isJsonArray()) {
            if (value.isJsonObject()) conditions.add(field, itemPredicate(value.getAsJsonObject(), path + "." + field, plan));
            return;
        }
        JsonArray converted = new JsonArray();
        for (int i = 0; i < value.getAsJsonArray().size(); i++) {
            converted.add(itemPredicate(requireObject(value.getAsJsonArray().get(i), path + "." + field + "[" + i + "]"),
                path + "." + field + "[" + i + "]", plan));
        }
        conditions.add(field, converted);
        plan.converted(path + "." + field, "convert_item_predicate");
    }

    /** 26.3 的 item_used_on_block 不再有 item 字段：location 变成 LootItemCondition，物品谓词进 match_tool。 */
    private void convertItemUsedOnBlock(JsonObject conditions, String path, PackConversionPlan plan) {
        JsonArray terms = new JsonArray();
        if (conditions.has("location")) {
            JsonElement location = conditions.remove("location");
            if (location.isJsonArray()) {
                JsonArray array = location.getAsJsonArray();
                for (int i = 0; i < array.size(); i++) {
                    terms.add(locationTerm(array.get(i), path + ".location[" + i + "]", plan));
                }
            } else {
                terms.add(locationTerm(location, path + ".location", plan));
            }
        }
        if (conditions.has("item") && conditions.get("item").isJsonObject()) {
            JsonObject item = conditions.remove("item").getAsJsonObject();
            terms.add(condition("minecraft:match_tool", itemPredicate(item, path + ".item", plan)));
        }
        if (terms.isEmpty()) return;
        if (terms.size() == 1) {
            conditions.add("location", terms.get(0));
        } else {
            JsonObject allOf = new JsonObject();
            allOf.addProperty("type", "minecraft:all_of");
            allOf.add("terms", terms);
            conditions.add("location", allOf);
        }
        plan.converted(path + ".location", "rewrite_item_used_on_block");
    }

    /** location 在 1.20.1 里既可能是 LocationPredicate，也可能是已经包好的条件列表（枪包用的是后者）。 */
    private JsonElement locationTerm(JsonElement value, String path, PackConversionPlan plan) {
        renameConditionKeys(value);
        if (isLootCondition(value)) return value;
        return condition("minecraft:location_check", locationPredicate(requireObject(value, path), path, plan));
    }

    private void flattenBlockPredicate(JsonObject conditions, String path, PackConversionPlan plan) {
        JsonObject legacy = requireObject(conditions.remove("block"), path + ".block");
        JsonObject predicate = blockPredicate(legacy, path + ".block", plan);
        if (predicate.has("nbt")) {
            throw fail(path + ".block.nbt", "BLOCK_PREDICATE_ADAPTER",
                "26.3 splits the block predicate into blocks/state and has no NBT field here");
        }
        for (String key : List.of("blocks", "state")) {
            if (predicate.has(key)) conditions.add(key, predicate.get(key));
        }
        plan.converted(path + ".block", "flatten_block_predicate");
    }

    private JsonObject blockPredicate(JsonObject legacy, String path, PackConversionPlan plan) {
        rejectUnknown(legacy, Set.of("blocks", "tag", "state", "nbt"), path, "BLOCK_PREDICATE_ADAPTER", "block predicate");
        JsonObject output = new JsonObject();
        if (legacy.has("tag")) {
            if (legacy.has("blocks")) throw fail(path, "BLOCK_PREDICATE_CONFLICT", "Block predicate has both blocks and tag");
            output.addProperty("blocks", itemReference("#" + legacy.get("tag").getAsString(), path + ".tag"));
        } else if (legacy.has("blocks")) {
            output.add("blocks", itemReferences(legacy.get("blocks"), path + ".blocks"));
        }
        for (String key : List.of("state", "nbt")) {
            if (legacy.has(key)) output.add(key, legacy.get(key));
        }
        if (!output.equals(legacy)) plan.converted(path, "convert_block_predicate");
        return output;
    }

    private JsonObject itemPredicate(JsonObject legacy, String path, PackConversionPlan plan) {
        rejectUnknown(legacy, ITEM_PREDICATE_FIELDS, path, "ITEM_PREDICATE_ADAPTER", "item predicate");
        for (String unsupported : UNSUPPORTED_ITEM_PREDICATE_FIELDS) {
            if (legacy.has(unsupported)) {
                throw fail(path + "." + unsupported, "ITEM_PREDICATE_ADAPTER",
                    "26.3 ItemPredicate has no " + unsupported + " field; it needs a component predicate adapter");
            }
        }
        JsonObject output = new JsonObject();
        if (legacy.has("components")) output.add("components", legacy.get("components"));
        if (legacy.has("predicates")) output.add("predicates", legacy.get("predicates"));
        if (legacy.has("tag")) {
            if (legacy.has("items")) throw fail(path, "ITEM_PREDICATE_CONFLICT", "Item predicate has both items and tag");
            output.addProperty("items", itemReference("#" + legacy.get("tag").getAsString(), path + ".tag"));
        } else if (legacy.has("items")) {
            output.add("items", itemReferences(legacy.get("items"), path + ".items", true));
        }
        if (legacy.has("count")) output.add("count", legacy.get("count"));
        if (legacy.has("nbt")) {
            CompoundTag nbt = LegacyItemStackUpgrader.readNbt(legacy.get("nbt"));
            if (nbt.isEmpty()) {
                throw fail(path + ".nbt", "VANILLA_PREDICATE", "Empty legacy NBT presence tests require a dedicated adapter");
            }
            nbt = UniversalPackConverter.upgradeCustomPredicate(nbt, path + ".nbt", 0);
            JsonObject predicates = output.has("predicates") ? output.getAsJsonObject("predicates") : new JsonObject();
            if (predicates.has("minecraft:custom_data")) {
                throw fail(path, "PREDICATE_CONFLICT", "Both old and new custom-data predicates are present");
            }
            predicates.addProperty("minecraft:custom_data", nbt.toString());
            output.add("predicates", predicates);
            plan.converted(path + ".nbt", "convert_custom_data_item_predicate");
        }
        return output;
    }

    private JsonObject locationPredicate(JsonObject legacy, String path, PackConversionPlan plan) {
        rejectUnknown(legacy, LOCATION_PREDICATE_FIELDS, path, "LOCATION_PREDICATE_ADAPTER", "location predicate");
        JsonObject output = new JsonObject();
        for (String key : legacy.keySet()) {
            JsonElement value = legacy.get(key);
            switch (key) {
                case "block" -> output.add("block", blockPredicate(requireObject(value, path + ".block"), path + ".block", plan));
                case "fluid" -> output.add("fluid", fluidPredicate(requireObject(value, path + ".fluid"), path + ".fluid", plan));
                default -> output.add(key, value);
            }
        }
        return output;
    }

    private JsonObject fluidPredicate(JsonObject legacy, String path, PackConversionPlan plan) {
        rejectUnknown(legacy, Set.of("fluid", "tag", "state"), path, "FLUID_PREDICATE_ADAPTER", "fluid predicate");
        JsonObject output = new JsonObject();
        if (legacy.has("tag")) {
            if (legacy.has("fluid")) throw fail(path, "FLUID_PREDICATE_CONFLICT", "Fluid predicate has both fluid and tag");
            output.addProperty("fluids", itemReference("#" + legacy.get("tag").getAsString(), path + ".tag"));
        } else if (legacy.has("fluid")) {
            output.add("fluids", itemReferences(legacy.get("fluid"), path + ".fluid"));
        }
        if (legacy.has("state")) output.add("state", legacy.get("state"));
        if (!output.equals(legacy)) plan.converted(path, "convert_fluid_predicate");
        return output;
    }

    private JsonObject damageSourcePredicate(JsonObject legacy, String path, PackConversionPlan plan) {
        rejectUnknown(legacy, Set.of("tags", "direct_entity", "source_entity", "is_direct"), path,
            "DAMAGE_SOURCE_ADAPTER", "damage source predicate");
        JsonObject output = new JsonObject();
        for (String key : legacy.keySet()) {
            JsonElement value = legacy.get(key);
            if (DAMAGE_SOURCE_FIELDS.contains(key)) output.add(key, entityPredicate(requireObject(value, path + "." + key), path + "." + key, plan));
            else output.add(key, value);
        }
        if (!output.equals(legacy)) plan.converted(path, "convert_damage_source_predicate");
        return output;
    }

    /** 26.3 的 player/entity 字段是 {@code Holder<LootItemCondition>}，旧裸谓词要包一层 entity_properties。 */
    private JsonElement entityCondition(JsonElement value, String path, PackConversionPlan plan) {
        if (!value.isJsonObject()) return value;
        if (isLootCondition(value)) return value;
        JsonObject wrapper = new JsonObject();
        wrapper.addProperty("type", "minecraft:entity_properties");
        wrapper.addProperty("entity", "this");
        wrapper.add("predicate", entityPredicate(value.getAsJsonObject(), path, plan));
        plan.converted(path, "wrap_entity_predicate");
        return wrapper;
    }

    private JsonObject entityPredicate(JsonObject legacy, String path, PackConversionPlan plan) {
        rejectUnknown(legacy, ENTITY_PREDICATE_FIELDS, path, "ENTITY_PREDICATE_ADAPTER", "entity predicate");
        JsonObject output = new JsonObject();
        for (String key : legacy.keySet()) {
            JsonElement value = legacy.get(key);
            String field = path + "." + key;
            switch (key) {
                case "type" -> output.add("minecraft:entity_type", itemReferences(value, field));
                case "distance" -> output.add("minecraft:distance", value);
                case "effects" -> output.add("minecraft:effects", value);
                case "flags" -> output.add("minecraft:flags", value);
                case "team" -> output.add("minecraft:team", value);
                case "slots" -> output.add("minecraft:slots", value);
                case "location" -> output.add("minecraft:location", locationPredicate(requireObject(value, field), field, plan));
                case "stepping_on", "movement_affected_by" ->
                    output.add("minecraft:" + key, locationPredicate(requireObject(value, field), field, plan));
                case "equipment" -> output.add("minecraft:equipment", equipmentPredicate(requireObject(value, field), field, plan));
                case "vehicle" -> output.add("minecraft:vehicle", entityPredicate(requireObject(value, field), field, plan));
                case "passenger" -> output.add("minecraft:passenger", entityPredicate(requireObject(value, field), field, plan));
                case "targeted_entity" ->
                    output.add("minecraft:targeted_entity", entityPredicate(requireObject(value, field), field, plan));
                case "nbt" -> convertEntityNbt(output, value, field, plan);
                case "type_specific" -> convertTypeSpecific(output, requireObject(value, field), field, plan);
                default -> throw fail(field, "ENTITY_PREDICATE_ADAPTER", "Unsupported entity predicate field: " + key);
            }
        }
        if (!output.isEmpty()) plan.converted(path, "convert_entity_predicate");
        return output;
    }

    /** 26.3 有专门的 flags 子谓词；枪包里唯一的 NBT 用法就是 {@code {FallFlying:1b}}。 */
    private void convertEntityNbt(JsonObject output, JsonElement value, String path, PackConversionPlan plan) {
        CompoundTag nbt;
        try {
            nbt = LegacyItemStackUpgrader.readNbt(value);
        } catch (RuntimeException e) {
            throw fail(path, "ENTITY_PREDICATE_ADAPTER", "Entity NBT predicate is not a compound: " + e.getMessage());
        }
        if (nbt.keySet().equals(Set.of("FallFlying"))) {
            JsonObject flags = new JsonObject();
            flags.addProperty("is_fall_flying", true);
            output.add("minecraft:flags", flags);
            plan.converted(path, "convert_fall_flying_flag");
            return;
        }
        output.add("minecraft:nbt", value);
    }

    private void convertTypeSpecific(JsonObject output, JsonObject specific, String path, PackConversionPlan plan) {
        if (!specific.has("type")) throw fail(path + ".type", "ENTITY_PREDICATE_ADAPTER", "type_specific predicate is missing its type");
        String type = specific.get("type").getAsString();
        String id = type.indexOf(':') < 0 ? "minecraft:" + type : type;
        JsonObject value = specific.deepCopy();
        value.remove("type");
        int separator = id.indexOf(':');
        output.add(id.substring(0, separator) + ":type_specific/" + id.substring(separator + 1), value);
        plan.converted(path, "rekey_type_specific_predicate");
    }

    private JsonObject equipmentPredicate(JsonObject legacy, String path, PackConversionPlan plan) {
        rejectUnknown(legacy, EQUIPMENT_SLOTS, path, "EQUIPMENT_PREDICATE_ADAPTER", "equipment predicate");
        JsonObject output = new JsonObject();
        for (String slot : legacy.keySet()) {
            output.add(slot, itemPredicate(requireObject(legacy.get(slot), path + "." + slot), path + "." + slot, plan));
        }
        if (!output.isEmpty()) plan.converted(path, "convert_equipment_predicate");
        return output;
    }

    /** 26.3 的战利品条件派发键是 type；1.20.1 的 condition 在嵌套项里也要一起改。 */
    private static void renameConditionKeys(JsonElement element) {
        if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) renameConditionKeys(child);
        } else if (element.isJsonObject()) {
            JsonObject object = element.getAsJsonObject();
            JsonElement condition = object.get("condition");
            if (condition != null && condition.isJsonPrimitive() && condition.getAsString().indexOf(':') > 0 && !object.has("type")) {
                object.add("type", object.remove("condition"));
            }
            for (String key : List.copyOf(object.keySet())) {
                if (!key.equals("predicates") && !key.equals("components")) renameConditionKeys(object.get(key));
            }
        }
    }

    private boolean isLootCondition(JsonElement value) {
        if (!value.isJsonObject()) return false;
        JsonElement type = value.getAsJsonObject().get("type");
        if (type == null || !type.isJsonPrimitive()) return false;
        Identifier id = Identifier.tryParse(type.getAsString());
        return id != null && BuiltInRegistries.LOOT_CONDITION_TYPE.containsKey(id);
    }

    private static JsonObject condition(String type, JsonObject predicate) {
        JsonObject condition = new JsonObject();
        condition.addProperty("type", type);
        condition.add("predicate", predicate);
        return condition;
    }

    /** 引用列表里的标签要过规则表；HolderSet 同时收单个 id 与列表，这里保持原形状（items 除外）。 */
    private JsonElement itemReferences(JsonElement value, String path) {
        return itemReferences(value, path, false);
    }

    /** 单值压成字符串，与原版 26.3 数据文件的写法一致；HolderSet 语义不受影响。 */
    private JsonElement itemReferences(JsonElement value, String path, boolean compress) {
        if (value.isJsonPrimitive()) return new com.google.gson.JsonPrimitive(itemReference(value.getAsString(), path));
        if (!value.isJsonArray()) throw fail(path, "ITEM_REFERENCE", "Item reference must be an id or a list of ids");
        JsonArray array = value.getAsJsonArray();
        JsonArray mapped = new JsonArray();
        for (JsonElement entry : array) mapped.add(itemReference(entry.getAsString(), path));
        if (compress && mapped.size() == 1) return mapped.get(0);
        return mapped;
    }

    private String itemReference(String reference, String path) {
        Identifier.parse(reference.startsWith("#") ? reference.substring(1) : reference);
        return reference.startsWith("#") ? tags.resolve(reference, path) : reference;
    }

    private static void rejectUnknown(JsonObject object, Set<String> allowed, String path, String code, String what) {
        for (String key : object.keySet()) {
            if (!allowed.contains(key)) throw fail(path + "." + key, code, "Unsupported " + what + " field: " + key);
        }
    }

    private static JsonObject requireObject(JsonElement value, String path) {
        if (value == null || !value.isJsonObject()) throw fail(path, "ADVANCEMENT_SHAPE", "Expected an object");
        return value.getAsJsonObject();
    }

    private static UniversalPackConverter.MigrationException fail(String path, String code, String message) {
        return new UniversalPackConverter.MigrationException(path, code, message);
    }
}
