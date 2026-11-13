/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 粒子方块过期组件。对应 "minecraft:particle_expire_if_not_in_blocks"。
 * <p>
 * 当粒子不在指定方块内时过期。
 *
 * @param blocks 方块 ID 集合（如 "minecraft:water"）
 */
public record ParticleExpireIfNotInBlocks(Set<String> blocks)
        implements IParticleComponentDefinition, IParticleComponent {

    @Override
    public int order() {
        return 340;
    }

    @Override
    public boolean requireUpdate() {
        return !blocks.isEmpty();
    }

    public static ParticleExpireIfNotInBlocks fromJson(JsonElement value) {
        Set<String> blocks = new LinkedHashSet<>();
        if (value.isJsonArray()) {
            JsonArray arr = value.getAsJsonArray();
            for (JsonElement elem : arr) {
                blocks.add(elem.getAsString());
            }
        }
        return new ParticleExpireIfNotInBlocks(blocks);
    }
}
