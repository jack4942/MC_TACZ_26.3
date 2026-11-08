package com.tacz.guns.compat.ar;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

/**
 * M7 compile-time stub.
 *
 * accelerated-rendering has no 26.x build, and the 26.2 rendering rewrite
 * removed the buffer API it hooks into. The entry point is kept as a no-op
 * with the exact public signature used by 6 core files so that the vanilla
 * / NeoForge error surface can be worked independently.
 *
 * Original implementation: tag port/m6-layering (or frozen A workspace).
 * Recovery: port ARCompatImpl / AcceleratedBeamRenderer / BeamRenderContext
 * against the 26.3 two-phase render model, then restore this file.
 */
public final class ARCompat {

    public static final String MOD_ID = "acceleratedrendering";
    public static boolean LOADED = false;

    private static final Runnable NO_OP = () -> { };

    private ARCompat() {
    }

    public static void init() {
        LOADED = false;
    }

    public static boolean shouldAccelerate() {
        return false;
    }

    public static boolean isAccelerated(VertexConsumer vertexConsumer) {
        return false;
    }

    public static void setRenderingLevel() {
    }

    public static void resetRenderingLevel() {
    }

    public static void setRenderLayer(int layer) {
    }

    public static void setRenderBeforeFunction(Runnable runnable) {
    }

    public static void setRenderAfterFunction(Runnable runnable) {
    }

    public static Runnable getRenderBeforeFunction() {
        return NO_OP;
    }

    public static Runnable getRenderAfterFunction() {
        return NO_OP;
    }

    public static void resetRenderLayer() {
    }

    public static void resetRenderBeforeFunction() {
    }

    public static void resetRenderAfterFunction() {
    }

    public static void disableAcceleration() {
    }

    public static void resetAcceleration() {
    }

    /** Kept for BeamRenderer; must not trigger class loading of a legacy impl. */
    public static void renderLaser(
            VertexConsumer extension,
            float z,
            float width,
            boolean fadeOut,
            PoseStack poseStack,
            int color
    ) {
    }
}
