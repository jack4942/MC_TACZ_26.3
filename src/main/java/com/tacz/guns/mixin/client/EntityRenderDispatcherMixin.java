package com.tacz.guns.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.renderer.scope.ThermalCapture;
import com.tacz.guns.client.renderer.scope.ThermalStateAccessor;
import com.tacz.guns.util.ThermalImagingHelper;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M102：真·实体热成像的渲染截留（26.3 版，取代 1.21.1 失效的 MultiBufferSource 包装）。
 *
 * <p>extract 阶段拿到真实 Entity 判热源并写进 renderState 扩展字段；submit 阶段把
 * {@code renderer.submit} 的 collector 换成 {@link ThermalCapture#wrap} 的 tee 包装，
 * 热源几何额外投进独立 storage。
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class EntityRenderDispatcherMixin {

    @Inject(method = "extractEntity", at = @At("RETURN"))
    private <E extends Entity> void tacz$markHeatSource(E entity, float partialTicks,
                                                        CallbackInfoReturnable<EntityRenderState> cir) {
        EntityRenderState state = cir.getReturnValue();
        if (state instanceof ThermalStateAccessor accessor) {
            boolean heat = ThermalImagingHelper.isHeatSource(entity) && !entity.isInvisible();
            accessor.tacz$setHeatSource(heat);
        }
    }

    @WrapOperation(
            method = "submit",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderer;submit(Lnet/minecraft/client/renderer/entity/state/EntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V")
    )
    private <S extends EntityRenderState> void tacz$captureThermalGeometry(
            EntityRenderer<?, ? super S> renderer, S renderState, PoseStack poseStack,
            SubmitNodeCollector collector, CameraRenderState camera, Operation<Void> original) {
        boolean heat = renderState instanceof ThermalStateAccessor accessor && accessor.tacz$isHeatSource();
        original.call(renderer, renderState, poseStack, ThermalCapture.wrap(collector, heat), camera);
    }
}
