/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v2.common.model.baked;

public record BakedQuadData(
        float[] positions,
        float[] normals,
        float[] uvs,
        int quadCount
) {
    public static final int POSITION_STRIDE = 12;
    public static final int NORMAL_STRIDE = 3;
    public static final int UV_STRIDE = 8;

    public static final BakedQuadData EMPTY = new BakedQuadData(new float[0], new float[0], new float[0], 0);

    public BakedQuadData {
        positions = positions.clone();
        normals = normals.clone();
        uvs = uvs.clone();
    }
}
