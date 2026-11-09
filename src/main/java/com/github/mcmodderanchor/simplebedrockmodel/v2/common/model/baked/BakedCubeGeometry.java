/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.baked;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Retained cube geometry associated with one folded runtime attachment bone.
 */
public record BakedCubeGeometry(
        int attachBoneIndex,
        @Nullable LocalCubeBounds bounds,
        BakedCube[] cubes
) {
    public BakedCubeGeometry {
        cubes = Objects.requireNonNull(cubes, "cubes").clone();
        if (cubes.length > 0 && bounds == null) {
            throw new IllegalArgumentException("bounds is required when cubes are present");
        }
    }

    @Override
    public BakedCube[] cubes() {
        return cubes.clone();
    }
}
