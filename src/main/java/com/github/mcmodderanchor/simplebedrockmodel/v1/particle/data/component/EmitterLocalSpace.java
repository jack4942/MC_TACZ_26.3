/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component;

import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleEmitterInstance;
import com.google.gson.JsonObject;

import static com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.ParticleJsonUtils.getBoolean;

/**
 * 发射器局部空间组件。对应 "minecraft:emitter_local_space"。
 */
public record EmitterLocalSpace(boolean position, boolean rotation, boolean velocity)
        implements IEmitterComponentDefinition, IEmitterComponent {

    @Override
    public int order() {
        return 400;
    }

    @Override
    public void apply(ParticleEmitterInstance emitter) {
        emitter.setLocalSpaceFlags(position, position && rotation, velocity);
    }

    public static EmitterLocalSpace fromJson(JsonObject obj) {
        return new EmitterLocalSpace(
                getBoolean(obj, "position", false),
                getBoolean(obj, "rotation", false),
                getBoolean(obj, "velocity", false));
    }
}
