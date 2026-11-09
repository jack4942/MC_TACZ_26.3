/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.tree;

import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

public sealed interface ICube permits CubeBox, CubePerFace {
    float x();

    float y();

    float z();

    float width();

    float height();

    float depth();

    float inflate();

    float @Nullable [] pivot();

    @Nullable Quaternionf rotation();

    default boolean hasRotation() {
        return pivot() != null && rotation() != null;
    }
}
