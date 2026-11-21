package com.tacz.guns.resource.convert;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.Set;

/**
 * 1.21.1 目标产物的形状闸门。
 *
 * <p>为什么不能用 vanilla codec：本移植的 classpath 上只有 26.3 的 codec，而 26.3 与 1.21.1
 * 的数据形状并不相同（{@code condition}→{@code type}、{@code recipe_id}→{@code recipes}、
 * 实体子谓词加命名空间、{@code items} 单值压成字符串）。拿 26.3 codec 去解 1.21.1 产物，
 * 会把合法数据判成 {@code INVALID_DATA}，导出直接 {@code status=failed}。
 *
 * <p>所以这里只检查「1.21.1 独有的不变量」，也就是最容易被 26.3 规则误伤的那几处。
 * 每条规则的依据都来自 TaCZ 1.21.1 自带的枪包覆盖层
 * （{@code tacz_default_gun/compat_1_21_1/data/tacz/{recipe,advancement}}，199+23 个文件）：
 *
 * <ul>
 *   <li>进度图标是 {@code {id, count, components}}，不是 {@code {item, nbt}}；</li>
 *   <li>实体谓词的子键不带命名空间（{@code type}/{@code nbt}/{@code equipment}）；</li>
 *   <li>{@code minecraft:recipe_crafted} 用 {@code recipe_id}，不是 {@code recipes}；</li>
 *   <li>{@code item_used_on_block.location} 是 loot condition 列表，{@code condition} 派发；</li>
 *   <li>物品谓词用 {@code predicates.minecraft:custom_data}，不能再出现 {@code nbt}。</li>
 * </ul>
 */
final class TargetShapeCheck1211 {
    /** 26.3 把实体谓词的子键改成 {@code minecraft:xxx} 的注册表查找；1.21.1 里这些键等于不存在。 */
    private static final Set<String> NAMESPACED_ENTITY_KEYS = Set.of(
        "minecraft:entity_type", "minecraft:distance", "minecraft:equipment", "minecraft:flags",
        "minecraft:location", "minecraft:effects", "minecraft:vehicle", "minecraft:passenger",
        "minecraft:targeted_entity", "minecraft:team", "minecraft:slots", "minecraft:nbt",
        "minecraft:movement_affected_by", "minecraft:periodic_tick", "minecraft:gamemode");

    private TargetShapeCheck1211() {
    }

    static void advancement(JsonObject advancement, PackConversionPlan plan, String path) {
        if (advancement.has("display") && advancement.get("display").isJsonObject()) {
            JsonObject display = advancement.getAsJsonObject("display");
            if (display.has("icon")) {
                JsonElement icon = display.get("icon");
                if (!icon.isJsonObject()) {
                    plan.error("", path + ".display.icon", "SHAPE_1211", "1.21.1 icon must be an item-stack object");
                } else {
                    JsonObject stack = icon.getAsJsonObject();
                    if (stack.has("item") || stack.has("nbt")) {
                        plan.error("", path + ".display.icon", "SHAPE_1211",
                            "1.21.1 icons are {id, count, components}; legacy item/nbt survived");
                    } else if (!stack.has("id")) {
                        plan.error("", path + ".display.icon", "SHAPE_1211", "1.21.1 icon is missing id");
                    }
                }
            }
            if (display.has("background") && display.get("background").isJsonPrimitive()) {
                String background = display.get("background").getAsString();
                if (!background.endsWith(".png")) {
                    plan.error("", path + ".display.background", "SHAPE_1211",
                        "1.21.1 backgrounds are namespace:textures/...png paths, not resource ids");
                }
            }
        }
        if (advancement.has("criteria") && advancement.get("criteria").isJsonObject()) {
            JsonObject criteria = advancement.getAsJsonObject("criteria");
            for (Map.Entry<String, JsonElement> entry : criteria.entrySet()) {
                String criterionPath = path + ".criteria." + entry.getKey();
                if (!entry.getValue().isJsonObject()) {
                    plan.error("", criterionPath, "SHAPE_1211", "Criterion must be an object");
                    continue;
                }
                JsonObject criterion = entry.getValue().getAsJsonObject();
                if (!criterion.has("trigger")) {
                    plan.error("", criterionPath, "SHAPE_1211", "Criterion is missing trigger");
                }
            }
        }
        scan(advancement, plan, path);
    }

    /** 战利品表 / 谓词 / 物品修饰器共用：只查实体子谓词命名空间与未转换的物品谓词。 */
    static void loot(JsonElement json, PackConversionPlan plan, String path) {
        scan(json, plan, path);
    }

    /**
     * TaCZ 自己的配方（{@code tacz:gun_smith_table_crafting}）与 vanilla 配方在 1.21.1 仍是
     * 映射形式的成分：{@code {"item":..}} / {@code {"tag":..}}。26.3 的 Ingredient codec 只吃字符串、
     * {@code "#tag"} 或显式 type map，用它校验 1.21.1 产物会把 199 条配方全部判成 INVALID_DATA
     * （M110 实测），所以这里只查「成分没被压成字符串」「结果有类型」两条最低不变量。
     */
    static void recipe(JsonObject recipe, PackConversionPlan plan, String path) {
        if (!recipe.has("type") || !recipe.get("type").isJsonPrimitive()) {
            plan.error("", path + ".type", "SHAPE_1211", "Recipe is missing its type");
            return;
        }
        String type = recipe.get("type").getAsString();
        if (type.equals("tacz:gun_smith_table_crafting")) {
            if (!recipe.has("materials") || !recipe.get("materials").isJsonArray()) {
                plan.error("", path + ".materials", "SHAPE_1211", "Gunsmith table recipe is missing materials");
            } else {
                JsonArray materials = recipe.getAsJsonArray("materials");
                for (int i = 0; i < materials.size(); i++) {
                    JsonObject material = materials.get(i).getAsJsonObject();
                    if (!material.has("item")) {
                        plan.error("", path + ".materials[" + i + "]", "SHAPE_1211", "Material is missing item");
                    } else {
                        ingredient(material.get("item"), plan, path + ".materials[" + i + "].item");
                    }
                }
            }
            if (!recipe.has("result") || !recipe.get("result").isJsonObject()
                || !recipe.getAsJsonObject("result").has("type")) {
                plan.error("", path + ".result", "SHAPE_1211", "Recipe result is missing its type");
                return;
            }
            JsonObject result = recipe.getAsJsonObject("result");
            if (result.has("nbt")) {
                plan.error("", path + ".result.nbt", "SHAPE_1211",
                    "1.21.1 results carry components, not nbt");
            }
            if (result.get("type").getAsString().equals("custom") && result.has("item")) {
                scan(result.get("item"), plan, path + ".result.item");
            }
        } else {
            if (recipe.has("key") && recipe.get("key").isJsonObject()) {
                for (var entry : recipe.getAsJsonObject("key").entrySet()) {
                    ingredient(entry.getValue(), plan, path + ".key." + entry.getKey());
                }
            }
            for (String field : java.util.List.of("ingredients", "ingredient", "template", "base", "addition")) {
                if (recipe.has(field)) ingredient(recipe.get(field), plan, path + "." + field);
            }
            if (!recipe.has("result")) {
                plan.error("", path + ".result", "SHAPE_1211", "Vanilla-shaped recipe is missing result");
            }
        }
    }

    static void ingredient(JsonElement json, PackConversionPlan plan, String path) {
        if (json.isJsonArray()) {
            JsonArray array = json.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) ingredient(array.get(i), plan, path + "[" + i + "]");
            return;
        }
        if (json.isJsonPrimitive()) {
            // 1.21.1 Ingredient codec 只吃 {"item":..}/{"tag":..}/列表；字符串形式是 26.3 的写法。
            plan.warn("", path, "SHAPE_1211",
                "Bare-string ingredient is a 26.3 shape; 1.21.1 expects {\"item\":..} or {\"tag\":..}");
            return;
        }
        if (json.isJsonObject()) scan(json, plan, path);
    }

    private static void scan(JsonElement json, PackConversionPlan plan, String path) {
        if (json.isJsonArray()) {
            JsonArray array = json.getAsJsonArray();
            for (int i = 0; i < array.size(); i++) scan(array.get(i), plan, path + "[" + i + "]");
            return;
        }
        if (!json.isJsonObject()) return;
        JsonObject object = json.getAsJsonObject();
        for (String key : object.keySet()) {
            if (NAMESPACED_ENTITY_KEYS.contains(key)) {
                plan.error("", path + "." + key, "SHAPE_1211",
                    "26.3 namespaced entity sub-predicate; 1.21.1 uses the bare " + key.substring("minecraft:".length()) + " key");
            }
            if (key.equals("recipes")) {
                plan.error("", path + ".recipes", "SHAPE_1211",
                    "26.3 recipe_crafted field; 1.21.1 still reads recipe_id");
            }
        }
        if (object.has("items") && object.has("nbt")) {
            plan.error("", path, "SHAPE_1211",
                "Item predicate still carries nbt; 1.21.1 expects predicates.minecraft:custom_data");
        }
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            String key = entry.getKey();
            // components/predicates 里是组件谓词树，不是布局对象，递归进去会误判 items/nbt。
            if (key.equals("components") || key.equals("predicates")) continue;
            scan(entry.getValue(), plan, path + "." + key);
        }
    }
}
