/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batch1.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.common.resource.pojo;

import com.google.gson.annotations.SerializedName;

public class AnimationBone {
    @SerializedName("position")
    private AnimationKeyframes position;

    @SerializedName("rotation")
    private AnimationKeyframes rotation;

    @SerializedName("scale")
    private AnimationKeyframes scale;

    public AnimationKeyframes getPosition() {
        return position;
    }

    public AnimationKeyframes getRotation() {
        return rotation;
    }

    public AnimationKeyframes getScale() {
        return scale;
    }
}
