package com.tacz.guns.util.block;

import com.tacz.guns.config.common.AmmoConfig;
import com.tacz.guns.util.EntityUtil;
import com.tacz.guns.util.HitboxHelper;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/**
 * M52 / D3-C：26.3 把 {@code Explosion} 改成接口、把「爆炸发生」整体收进
 * {@code ServerExplosion} + {@code Level#explode(...)}，并且 NeoForge 的三个爆炸钩子
 * 都要求 {@code ServerExplosion} 具体类型。因此 TaCZ 不再能继承 {@code Explosion}。
 *
 * <p>这里把原来 {@code ProjectileExplosion#explode()} 里唯一不可替代的部分 ——
 * 「用 15 点 AABB 采样判定实体到爆心的可见度」—— 搬进 {@link ExplosionDamageCalculator}，
 * 由 {@code ServerExplosion} 在算伤害时回调。方块破坏、掉落、火焰、发包、NeoForge 事件
 * 全部交回 vanilla。</p>
 *
 * <p><b>已知降级</b>：vanilla 的击退量与 TaCZ 原来的 {@code power * radius / 500} 公式不同，
 * 这里只用 {@link #getKnockbackMultiplier} 控制「开/关」，量级由 vanilla 决定。</p>
 */
public class GunExplosionDamageCalculator extends ExplosionDamageCalculator {
    private final Entity owner;
    private final float power;
    private final boolean knockback;

    public GunExplosionDamageCalculator(Entity owner, float power, boolean knockback) {
        this.owner = owner;
        this.power = power;
        this.knockback = knockback;
    }

    @Override
    public boolean shouldDamageEntity(Explosion explosion, Entity entity) {
        return !EntityUtil.isBulletDamageIgnored(entity);
    }

    @Override
    public float getKnockbackMultiplier(Entity entity) {
        return this.knockback && AmmoConfig.EXPLOSIVE_AMMO_KNOCK_BACK.get() ? 1.0F : 0.0F;
    }

    @Override
    public float getEntityDamageAmount(Explosion explosion, Entity entity, float exposure) {
        double strength = this.computeStrength(explosion, entity);
        if (strength > 1.0D) {
            return 0.0F;
        }
        // 原 ProjectileExplosion: damage = (1 - strength) * power，与 vanilla 的曲线无关。
        return (float) ((1.0D - strength) * this.power);
    }

    private double computeStrength(Explosion explosion, Entity entity) {
        float radius = explosion.radius();
        Vec3 explosionPos = explosion.center();
        if (!(entity instanceof LivingEntity)) {
            return Math.sqrt(entity.distanceToSqr(explosionPos)) * 2 / radius;
        }

        AABB boundingBox = HitboxHelper.getFixedBoundingBox(entity, this.owner);
        double deltaX = (boundingBox.maxX + boundingBox.minX) / 2;
        double deltaY = (boundingBox.maxY + boundingBox.minY) / 2;
        double deltaZ = (boundingBox.maxZ + boundingBox.minZ) / 2;
        Vec3[] points = new Vec3[15];
        points[0] = new Vec3(boundingBox.minX, boundingBox.minY, boundingBox.minZ);
        points[1] = new Vec3(boundingBox.minX, boundingBox.minY, boundingBox.maxZ);
        points[2] = new Vec3(boundingBox.minX, boundingBox.maxY, boundingBox.minZ);
        points[3] = new Vec3(boundingBox.maxX, boundingBox.minY, boundingBox.minZ);
        points[4] = new Vec3(boundingBox.minX, boundingBox.maxY, boundingBox.maxZ);
        points[5] = new Vec3(boundingBox.maxX, boundingBox.minY, boundingBox.maxZ);
        points[6] = new Vec3(boundingBox.maxX, boundingBox.maxY, boundingBox.minZ);
        points[7] = new Vec3(boundingBox.maxX, boundingBox.maxY, boundingBox.maxZ);
        points[8] = new Vec3(boundingBox.minX, deltaY, deltaZ);
        points[9] = new Vec3(boundingBox.maxX, deltaY, deltaZ);
        points[10] = new Vec3(deltaX, boundingBox.minY, deltaZ);
        points[11] = new Vec3(deltaX, boundingBox.maxY, deltaZ);
        points[12] = new Vec3(deltaX, deltaY, boundingBox.minZ);
        points[13] = new Vec3(deltaX, deltaY, boundingBox.maxZ);
        points[14] = new Vec3(deltaX, deltaY, deltaZ);

        double minDistance = radius;
        Level level = explosion.level();
        for (int i = 0; i < points.length; i++) {
            BlockHitResult result = BlockRayTrace.rayTraceBlocks(level,
                    new ClipContext(explosionPos, points[i], ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE,
                            CollisionContext.empty()));
            if (result.getType() != BlockHitResult.Type.BLOCK) {
                minDistance = Math.min(minDistance, explosionPos.distanceTo(points[i]));
            }
        }
        return minDistance * 2 / radius;
    }
}
