/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v2.client.mesh.cache;

import java.time.Duration;
import java.util.Objects;

/** 无引用几何的保留时间与 LRU 限额；仍有引用的网格不参与淘汰。 */
public record MeshCachePolicy(Duration idleRetention, int maxIdleEntries, long maxIdleBytes) {
    public static final MeshCachePolicy DEFAULT = new MeshCachePolicy(Duration.ofSeconds(300), 128,
            256L * 1024L * 1024L);

    public MeshCachePolicy {
        Objects.requireNonNull(idleRetention, "idleRetention");
        if (idleRetention.isNegative() || maxIdleEntries < 0 || maxIdleBytes < 0)
            throw new IllegalArgumentException("Negative mesh cache limit");
        idleRetention.toNanos(); // 拒绝无法用单调时钟纳秒值表示的时长。
    }
}
