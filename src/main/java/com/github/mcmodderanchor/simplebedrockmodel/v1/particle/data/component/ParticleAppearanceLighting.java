/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component;

/**
 * 粒子光照外观组件。对应 "minecraft:particle_appearance_lighting"。
 * <p>
 * 标记组件，无字段。存在时粒子将根据游戏内光照条件着色。
 */
public record ParticleAppearanceLighting()
        implements IParticleComponentDefinition, IParticleComponent {

    private static final ParticleAppearanceLighting INSTANCE = new ParticleAppearanceLighting();

    public static ParticleAppearanceLighting instance() {
        return INSTANCE;
    }
}
