package com.tacz.guns.compat.playeranimator;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.resource.GunDisplayInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;

import java.io.File;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

/**
 * M7 compile-time stub.
 *
 * A 26.3 PlayerAnimator build (1.2.9+mc.26.3) DOES exist, but the library was
 * rewritten under com.zigythebird.playeranim*: zero dev.kosmx.playerAnim
 * classes survive. Swapping the coordinate is not enough - the whole compat
 * layer needs a rewrite against the new API. Until then the integration is
 * disabled while keeping every public signature the 3 core callers use.
 *
 * canPlayAnimation() is deliberately kept: it is pure vanilla logic that
 * gates the vanilla third-person animation path, not a PlayerAnimator call.
 *
 * captureModelState takes Object instead of PlayerModel<?> because PlayerModel
 * is a 26.1+ casualty; callers simply pass their model and get a no-op.
 *
 * Original implementation: tag port/m6-layering (or frozen A workspace).
 */
public final class PlayerAnimatorCompat {

    public static final String MOD_ID = "playeranimator";

    public static Identifier LOWER_ANIMATION = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "lower_animation");
    public static Identifier LOOP_UPPER_ANIMATION = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "loop_upper_animation");
    public static Identifier ONCE_UPPER_ANIMATION = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "once_upper_animation");
    public static Identifier ROTATION_ANIMATION = Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "rotation");

    private static final Runnable NO_OP = () -> { };

    private PlayerAnimatorCompat() {
    }

    public static void init() {
    }

    public static boolean loadAnimationFromZip(ZipFile zipFile, String zipPath) {
        return false;
    }

    public static void loadAnimationFromFile(File file) {
    }

    public static void clearAllAnimationCache() {
    }

    public static boolean hasPlayerAnimator3rd(LivingEntity livingEntity, GunDisplayInstance display) {
        return false;
    }

    public static boolean canPlayAnimation(LivingEntity entity) {
        return IGun.getIGunOrNull(entity.getMainHandItem()) != null
                && entity.getPose() != Pose.SLEEPING && !entity.onClimbable()
                && !entity.isSwimming() && entity.getPose() != Pose.FALL_FLYING;
    }

    public static void stopAllAnimation(LivingEntity livingEntity) {
    }

    public static void stopAllAnimation(LivingEntity livingEntity, int fadeTime) {
    }

    public static void playAnimation(LivingEntity livingEntity, GunDisplayInstance display, float limbSwingAmount) {
    }

    public static boolean isInstalled() {
        return false;
    }

    public static Runnable captureModelState(Object model) {
        return NO_OP;
    }

    public static void registerReloadListener(Consumer<PreparableReloadListener> register) {
    }
}
