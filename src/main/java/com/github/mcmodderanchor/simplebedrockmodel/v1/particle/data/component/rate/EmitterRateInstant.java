/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.rate;

import com.github.mcmodderanchor.simplebedrockmodel.v1.molang.runtime.MolangContext;
import com.github.mcmodderanchor.simplebedrockmodel.v1.molang.runtime.MolangExpression;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.IEmitterComponent;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleEmitterInstance;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleMolangEnvironment;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import static com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.ParticleJsonUtils.getMolang;

/**
 * 一次性发射。对应 "minecraft:emitter_rate_instant"。
 */
public record EmitterRateInstant(MolangExpression amount) implements RateComponent {

    @Override public int order() { return 530; }
    @Override public boolean requireUpdate() { return true; }

    @Override
    public IEmitterComponent createRuntime() {
        return new Runtime(amount);
    }

    public static EmitterRateInstant fromJson(String key, JsonElement value, ParticleMolangEnvironment molang) {
        JsonObject obj = value.getAsJsonObject();
        return new EmitterRateInstant(molang.compile(getMolang(obj, "num_particles", "10")));
    }

    // ===== Runtime =====

    static final class Runtime implements IEmitterComponent {
        private final MolangExpression amount;
        private boolean hasEmitted;

        Runtime(MolangExpression amount) { this.amount = amount; }

        @Override
        public void apply(ParticleEmitterInstance emitter) {
            this.hasEmitted = false;
        }

        @Override
        public void update(ParticleEmitterInstance emitter) {
            if (hasEmitted || !emitter.isActive()) return;
            MolangContext<?> ctx = emitter.getMolang().getContext();
            int count = (int) amount.evaluate(ctx);
            for (int i = 0; i < count; i++) {
                emitter.spawnParticle();
            }
            hasEmitted = true;
        }
    }
}
