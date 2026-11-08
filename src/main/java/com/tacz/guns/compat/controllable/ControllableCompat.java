package com.tacz.guns.compat.controllable;

import com.tacz.guns.api.item.gun.FireMode;
import net.minecraft.world.item.ItemStack;

/**
 * M7 compile-time stub.
 *
 * Controllable 0.26.2 / Framework 0.13.27 exist for 26.3 but their CurseForge
 * fileIds were never resolved, and the binding API was reorganised. The old
 * 1.21.1 jar is no longer on the compile classpath.
 *
 * Original implementation: tag port/m6-layering (or frozen A workspace).
 */
public final class ControllableCompat {

    public static final String MOD_ID = "controllable";

    private ControllableCompat() {
    }

    public static void init() {
    }

    public static void onGunShoot(ItemStack gunItem, FireMode fireMode) {
    }
}
