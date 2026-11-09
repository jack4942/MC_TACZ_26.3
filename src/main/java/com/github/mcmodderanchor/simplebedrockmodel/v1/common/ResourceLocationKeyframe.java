/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 * - ResourceLocation -> Identifier
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.common;

import com.maydaymemory.mae.basic.BaseKeyframe;
import net.minecraft.resources.Identifier;

public class ResourceLocationKeyframe extends BaseKeyframe<Identifier> {
    private final Identifier resourceLocation;

    public ResourceLocationKeyframe(float timeS, Identifier resourceLocation) {
        super(timeS);
        this.resourceLocation = resourceLocation;
    }

    @Override
    public Identifier getValue() {
        return resourceLocation;
    }
}
