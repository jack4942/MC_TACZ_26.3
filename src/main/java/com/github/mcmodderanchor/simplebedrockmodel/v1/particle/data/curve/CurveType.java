/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.curve;

/**
 * 曲线插值类型。
 */
public enum CurveType {
    LINEAR,
    BEZIER,
    CATMULL_ROM,
    BEZIER_CHAIN;

    public static CurveType fromString(String str) {
        return switch (str.toLowerCase()) {
            case "bezier" -> BEZIER;
            case "catmull_rom" -> CATMULL_ROM;
            case "bezier_chain" -> BEZIER_CHAIN;
            default -> LINEAR;
        };
    }
}
