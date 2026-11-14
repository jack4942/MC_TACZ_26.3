package com.tacz.guns.client.animation.third;

import com.tacz.guns.GunMod;
import net.minecraft.resources.Identifier;
import net.minecraft.util.context.ContextKey;
import net.minecraft.world.entity.LivingEntity;

/**
 * M61：26.3 的 {@code HumanoidModel#setupAnim} 只接收 {@code HumanoidRenderState}，
 * 不再有 {@code LivingEntity} 参数；{@code RenderLivingEvent} 也只剩 render state。
 *
 * <p>NeoForge 为此在 {@code BaseRenderState} 上提供了 {@code ContextKey} 扩展槽
 * （{@code setRenderData/getRenderData}）。这里声明一个 key，在
 * {@code LivingEntityRenderer#extractRenderState} 阶段把实体引用写入 state，
 * 在 {@code HumanoidModel#setupAnim} 阶段取回，从而让
 * {@link InnerThirdPersonManager} 原有的第三人称持枪 / 瞄准动画逻辑无需改成
 * 「纯 state 驱动」就能继续工作。
 *
 * <p>生命周期：state 对象每帧被复用，{@code resetRenderData()} 会在 extract 阶段清空；
 * 本 key 在 {@code extractRenderState} 的 TAIL 写入，因此同帧内一定有效，
 * 不会跨帧残留（即便残留，entity 也只作为只读引用使用）。
 */
public final class ThirdPersonRenderState {

    /** 当前 render state 对应的活体实体；仅客户端渲染线程使用。 */
    public static final ContextKey<LivingEntity> ENTITY = new ContextKey<>(
            Identifier.fromNamespaceAndPath(GunMod.MOD_ID, "third_person_entity"));

    private ThirdPersonRenderState() {
    }
}
