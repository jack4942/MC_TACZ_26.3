package com.tacz.guns.util;

import com.tacz.guns.compat.sable.SableCompat;
import com.tacz.guns.config.common.AmmoConfig;
import com.tacz.guns.util.block.GunExplosionDamageCalculator;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * M52 / D3-C：26.3 的
 * {@code Level#explode(source, damageSource, damageCalculator, x, y, z, r, fire, interaction)}
 * 内部已经完成「构造 ServerExplosion → EventHooks.onExplosionStart 可取消 → explode() →
 * 逐玩家发 ClientboundExplodePacket」，所以 TaCZ 只需要提供伤害计算器。
 *
 * <p>旧实现里的 {@code finalizeExplosion} / {@code clearToBlow} / 手动发包 / {@code getPacketBlocks}
 * 全部删除；{@code ClientboundExplodePacket} 在 26.3 已不带方块坐标列表（只有 blockCount）。</p>
 *
 * <p><b>已知降级</b>：发包距离由 vanilla 的 64 格（4096 平方）决定，
 * 不再读取 {@code EXPLOSIVE_AMMO_VISIBLE_DISTANCE}。</p>
 */
public class ExplodeUtil {
    public static void createExplosion(Entity owner, Entity exploder, float damage, float radius, boolean knockback, boolean destroy, Vec3 hitPos) {
        // 半径无效时跳过爆炸，避免伤害和击退计算出现 NaN
        if (!Float.isFinite(radius) || radius <= 0) {
            return;
        }
        // 客户端不执行
        if (!(exploder.level() instanceof ServerLevel level)) {
            return;
        }
        Vec3 worldHitPos = SableCompat.toWorldPosition(level, hitPos);
        // 依据配置文件读取方块破坏方式：destroy 走 BLOCK（含 gamerule 掉落衰减），否则走 NONE
        Level.ExplosionInteraction interaction = destroy
                ? Level.ExplosionInteraction.BLOCK
                : Level.ExplosionInteraction.NONE;
        GunExplosionDamageCalculator calculator = new GunExplosionDamageCalculator(owner, damage, knockback);
        level.explode(exploder, Explosion.getDefaultDamageSource(level, exploder), calculator,
                worldHitPos.x(), worldHitPos.y(), worldHitPos.z(), radius,
                AmmoConfig.EXPLOSIVE_AMMO_FIRE.get(), interaction);
    }
}
