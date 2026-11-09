/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 * - accelerated-rendering cache downgraded to Map<Object,Object> (M7 stub)
 */
package com.github.mcmodderanchor.simplebedrockmodel.v2.client.compat.acceleratedrendering;

import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;

import java.util.Map;

public final class AcceleratedBedrockGeometryCache {
    final Map<Object, Object> quadMeshes = new Object2ObjectOpenHashMap<>();
    final Map<Object, Object> triangleMeshes = new Object2ObjectOpenHashMap<>();
}
