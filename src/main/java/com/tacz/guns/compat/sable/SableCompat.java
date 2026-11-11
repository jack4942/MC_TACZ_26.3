package com.tacz.guns.compat.sable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

import java.util.Set;

/**
 * M7 compile-time stub.
 *
 * Sable / sable-companion has no 26.x build and the companion-common artifact
 * is unreachable on every configured repository. The entry point is kept as
 * a pure-vanilla no-op so the 8 core files that use it stay unchanged.
 *
 * clip() returns null rather than calling level.clip(): it is only reached
 * behind isEnabled(), which is now always false. explosionTrace()'s third
 * parameter is widened to Object so the stub does not drag
 * ExplosionDamageCalculator (26.x reshuffled) onto the compile classpath.
 *
 * Original implementation: tag port/m6-layering (or frozen A workspace).
 */
public final class SableCompat {

    private SableCompat() {
    }

    public static boolean isEnabled() {
        return false;
    }

    public static BlockHitResult clip(Level level, ClipContext context) {
        return null;
    }

    public static Vec3 toWorldPosition(Level level, Vec3 position) {
        return position;
    }

    public static Vec3 toLocalPosition(Level level, BlockPos blockPos, Vec3 position) {
        return position;
    }

    public static Vec3 worldNormal(Level level, BlockPos blockPos, Direction direction) {
        return Vec3.atLowerCornerOf(direction.getUnitVec3i());
    }

    public static BulletHoleAttachment attachBulletHole(Level level, BlockPos pos, Vec3 position) {
        return null;
    }

    public static ExplosionTrace explosionTrace(Level level, Vec3 position, Object calculator,
                                                 boolean knockback) {
        return null;
    }

    public interface BulletHoleAttachment {
        Vec3 localPosition();

        Vec3 worldPosition();

        BulletHolePose renderPose(Direction direction, float partialTick);

        boolean isRemoved();
    }

    public record BulletHolePose(Vec3 position, Quaternionf rotation) {
    }

    public interface ExplosionTrace {
        float sample(Object explosion, Vec3 rayPosition, float strength, Set<BlockPos> toBlow);
    }
}
