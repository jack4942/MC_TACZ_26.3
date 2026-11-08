package com.tacz.guns.compat.controllable;

/**
 * M7 compile-time stub.
 *
 * The real class registers nine ButtonBindings and a client tick handler
 * against com.mrcrayfish.controllable / com.mrcrayfish.framework. Those APIs
 * are not available on 26.3 (no resolved artifact), so everything except the
 * marker type used by BindingContextMixin's instanceof check is dropped.
 * That mixin is excluded from the source set in stub mode and was never
 * enabled in tacz.mixins.json.
 *
 * Original implementation: tag port/m6-layering (or frozen A workspace).
 */
public final class ControllableInner {

    private ControllableInner() {
    }

    /** Marker type retained so a restored BindingContextMixin still compiles. */
    public static class GunKeyConflict {
    }
}
