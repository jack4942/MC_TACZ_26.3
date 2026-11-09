/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.baked;

import org.joml.Matrix4f;

public record QueryTransform(
        String name,
        int attachBoneIndex,
        Matrix4f localTransform
) {
    public QueryTransform {
        localTransform = new Matrix4f(localTransform);
    }
}
