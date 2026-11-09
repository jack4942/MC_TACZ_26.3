/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.event;

/**
 * 粒子事件节点接口。
 * <p>
 * 事件节点定义在 {@code particle_effect.events} 中，由生命周期事件组件触发。
 */
public sealed interface IEventNode permits
        ParticleEffectEvent, SoundEffectEvent, EventSequence, EventRandomize, EventLog, MolangExpressionEvent {
}
