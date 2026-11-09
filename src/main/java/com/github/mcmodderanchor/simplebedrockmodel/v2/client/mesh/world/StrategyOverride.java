/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v2.client.mesh.world;

/** 客户端配置中的策略选择；AUTO 使用渲染组默认值。 */
public enum StrategyOverride {
    AUTO, INSTANCE, SECTION;

    public WorldMeshStrategy strategy() {
        return this == AUTO ? null : WorldMeshStrategy.valueOf(name());
    }
}
