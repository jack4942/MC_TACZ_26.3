/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component;

import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleInstance;

/**
 * 粒子运行时组件接口。每个 particle 持有独立实例，可持有运行时状态。
 * <p>
 * 定义层请使用 {@link IParticleComponentDefinition}。
 */
public interface IParticleComponent extends IComponent {
    /**
     * 粒子 spawn 时调用一次。
     */
    default void apply(ParticleInstance particle) {}

    /**
     * 粒子每 tick 调用。
     */
    default void update(ParticleInstance particle) {}
}
