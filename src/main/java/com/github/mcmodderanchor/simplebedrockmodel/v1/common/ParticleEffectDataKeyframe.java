/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.common;

import com.github.mcmodderanchor.simplebedrockmodel.v1.common.resource.pojo.ParticleEffectData;
import com.maydaymemory.mae.basic.BaseKeyframe;

public class ParticleEffectDataKeyframe extends BaseKeyframe<ParticleEffectData> {
    private final ParticleEffectData particleEffectData;

    public ParticleEffectDataKeyframe(float timeS, ParticleEffectData particleEffectData) {
        super(timeS);
        this.particleEffectData = particleEffectData;
    }

    @Override
    public ParticleEffectData getValue() {
        return particleEffectData;
    }
}
