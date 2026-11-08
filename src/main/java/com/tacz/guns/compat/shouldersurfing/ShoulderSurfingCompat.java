package com.tacz.guns.compat.shouldersurfing;

/**
 * M7 compile-time stub.
 *
 * Shoulder Surfing Reloaded 26.3-5.3.0 exists, but Perspective and
 * IShoulderSurfingRegistrar (used by ShoulderSurfingCompatInner / Plugin)
 * were dropped, and CameraSetupEvent's IShoulderSurfingCamera path is
 * disabled in M7. Restore the integration when the 26.3 camera API is mapped.
 *
 * Original implementation: tag port/m6-layering (or frozen A workspace).
 */
public final class ShoulderSurfingCompat {

    public static final String MOD_ID = "shouldersurfing";

    private ShoulderSurfingCompat() {
    }

    public static void init() {
    }

    public static boolean showCrosshair() {
        return false;
    }

    public static boolean isInstalled() {
        return false;
    }
}
