/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.event;

import java.util.List;

/**
 * 加权随机事件节点。按权重随机选择一个子事件执行。
 *
 * @param entries 加权事件条目列表
 */
public record EventRandomize(List<WeightedEntry> entries) implements IEventNode {

    /**
     * 加权事件条目。
     *
     * @param weight 权重
     * @param node   事件节点
     */
    public record WeightedEntry(float weight, IEventNode node) {}
}
