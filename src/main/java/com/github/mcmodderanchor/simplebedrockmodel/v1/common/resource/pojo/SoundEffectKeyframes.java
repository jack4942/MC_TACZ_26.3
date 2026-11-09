/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batch1.md.
 * - ResourceLocation -> Identifier
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.common.resource.pojo;

import it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap;
import net.minecraft.resources.Identifier;

public class SoundEffectKeyframes {
    private final Double2ObjectRBTreeMap<Identifier> keyframes;

    public SoundEffectKeyframes(Double2ObjectRBTreeMap<Identifier> keyframes) {
        this.keyframes = keyframes;
    }

    public Double2ObjectRBTreeMap<Identifier> getKeyframes() {
        return keyframes;
    }
}
