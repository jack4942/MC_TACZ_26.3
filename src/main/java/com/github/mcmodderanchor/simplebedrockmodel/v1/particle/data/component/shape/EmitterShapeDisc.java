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

public record EmitterShapeDisc(MolangExpression[] offset, MolangExpression radius, PlaneNormal planeNormal,
                                boolean surfaceOnly, @Nullable MolangExpression[] direction,
                                DirectionMode directionMode) implements EmitterShape {
    @Override
    public void applyPosition(ParticleInstance p, MolangContext<?> ctx, Random random) {
        float ox = (float) offset[0].evaluate(ctx);
        float oy = (float) offset[1].evaluate(ctx);
        float oz = (float) offset[2].evaluate(ctx);
        float r = (float) radius.evaluate(ctx);
        float angle = (float) (random.nextFloat() * Math.PI * 2);
        float dist = surfaceOnly ? r : r * (float) Math.sqrt(random.nextFloat());
        float lx = dist * (float) Math.cos(angle);
        float lz = dist * (float) Math.sin(angle);
        switch (planeNormal) {
            case Y -> { p.x = ox + lx; p.y = oy; p.z = oz + lz; }
            case X -> { p.x = ox; p.y = oy + lx; p.z = oz + lz; }
            case Z -> { p.x = ox + lx; p.y = oy + lz; p.z = oz; }
            default -> { p.x = ox + lx; p.y = oy; p.z = oz + lz; }
        }
    }
}
