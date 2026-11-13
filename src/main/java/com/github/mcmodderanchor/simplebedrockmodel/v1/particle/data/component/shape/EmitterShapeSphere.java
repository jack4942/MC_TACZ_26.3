/*
 * Inlined from SimpleBedrockModel (MCModderAnchor/SimpleBedrockModel),
 * branch 1.21.1-dev, commit 1f1e59a. Upstream license: LGPL-3.0.
 * Modified for the TaCZ Minecraft 26.3 port; see
 * tacz-migration/out/decisions-3-blockers.md and out/sbm-batches-v2.md.
 */
package com.github.mcmodderanchor.simplebedrockmodel.v1.particle.data.component.shape;

import com.github.mcmodderanchor.simplebedrockmodel.v1.molang.runtime.MolangContext;
import com.github.mcmodderanchor.simplebedrockmodel.v1.molang.runtime.MolangExpression;
import com.github.mcmodderanchor.simplebedrockmodel.v1.particle.runtime.ParticleInstance;
import org.jetbrains.annotations.Nullable;
import java.util.Random;

public record EmitterShapeSphere(MolangExpression[] offset, MolangExpression radius, boolean surfaceOnly,
                                  @Nullable MolangExpression[] direction,
                                  DirectionMode directionMode) implements EmitterShape {
    @Override
    public void applyPosition(ParticleInstance p, MolangContext<?> ctx, Random random) {
        float ox = (float) offset[0].evaluate(ctx);
        float oy = (float) offset[1].evaluate(ctx);
        float oz = (float) offset[2].evaluate(ctx);
        float r = (float) radius.evaluate(ctx);
        float theta = (float) (random.nextFloat() * Math.PI * 2);
        float phi = (float) (Math.acos(2 * random.nextFloat() - 1));
        float dist = surfaceOnly ? r : r * (float) Math.cbrt(random.nextFloat());
        p.x = ox + dist * (float) (Math.sin(phi) * Math.cos(theta));
        p.y = oy + dist * (float) Math.cos(phi);
        p.z = oz + dist * (float) (Math.sin(phi) * Math.sin(theta));
    }
}
