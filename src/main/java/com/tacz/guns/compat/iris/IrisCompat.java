package com.tacz.guns.compat.iris;

import net.minecraft.client.renderer.MultiBufferSource;

/**
 * M7 compile-time stub.
 *
 * Iris has a 26.3 build, but the 26.2 rendering rewrite removed
 * FullyBufferedMultiBufferSource and the batched-entity-rendering internals
 * that IrisCompatInner / UnflushableWrapperAccessor target. The optional
 * integration is disabled until those hooks are re-derived from 26.3 sources.
 *
 * NOTE: MultiBufferSource itself is a 26.2 rendering-rewrite casualty; the
 * remaining errors on these two signatures belong to the VANILLA layer (M8),
 * not to the third-party layer this stub removes.
 *
 * Original implementation: tag port/m6-layering (or frozen A workspace).
 */
public final class IrisCompat {

    private IrisCompat() {
    }

    public static void initCompat() {
    }

    public static MultiBufferSource getHandBufferSource() {
        return null;
    }

    public static boolean isPackInUseQuick() {
        return false;
    }

    public static boolean isRenderShadow() {
        return false;
    }

    public static boolean isUsingRenderPack() {
        return false;
    }

    public static boolean endBatch(MultiBufferSource bufferSource) {
        return false;
    }
}
