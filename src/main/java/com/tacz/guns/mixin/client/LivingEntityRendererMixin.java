package com.tacz.guns.mixin.client;

import com.tacz.guns.client.animation.third.ThirdPersonRenderState;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.ArmedEntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * M61：在 26.3 的 extract 阶段把 {@link LivingEntity} 挂到 render state 的扩展槽里。
 *
 * <p>1.21.1 时 {@code HumanoidModelMixin} 可以直接从 {@code setupAnim(LivingEntity,...)}
 * 拿到实体；26.3 改成 {@code setupAnim(HumanoidRenderState)}，且
 * {@code RenderLivingEvent.Pre/Post} 也只暴露 state，事件面里拿不到实体。
 * 这是唯一同时具备「有实体」与「早于 setupAnim」两个条件的钩子。
 *
 * <p>注入点用擦除后的完整描述符，避开与桥接方法
 * {@code extractRenderState(Entity,EntityRenderState,float)} 的歧义。
 */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin<T extends LivingEntity, S extends LivingEntityRenderState> {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;"
            + "Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"))
    private void tacz$captureEntityForThirdPerson(T entity, S state, float partialTick, CallbackInfo ci) {
        state.setRenderData(ThirdPersonRenderState.ENTITY, entity);
        // D1-2：ContextKey 数据到 submit 阶段会被清空，额外把实体 id 挂到 ArmedEntityRenderState 上。
        if (state instanceof ArmedEntityRenderState armed) {
            ((com.tacz.guns.client.renderer.other.ThirdPersonLayerAccessor) armed)
                    .tacz$setLayerEntityId(entity.getId());
        }
    }
}
