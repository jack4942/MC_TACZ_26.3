package com.tacz.guns.mixin.client;

import com.tacz.guns.client.animation.third.InnerThirdPersonManager;
import com.tacz.guns.client.animation.third.ThirdPersonRenderState;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * M61：26.3 版本地重做第三人称持枪 / 瞄准模型旋转。
 *
 * <p>旧版注入点是 {@code setupAnim(LivingEntity;FFFFF)V}；26.3 改为
 * {@code HumanoidModel<T extends HumanoidRenderState>#setupAnim(T)}，
 * 实体参数与 {@code limbSwingAmount} 都消失。新链路：
 *
 * <pre>
 * LivingEntityRendererMixin#extractRenderState(T,S,float) TAIL
 *     └─ state.setRenderData(ThirdPersonRenderState.ENTITY, entity)
 * HumanoidModel#setupAnim(HumanoidRenderState) TAIL
 *     └─ state.getRenderData(ENTITY) + state.walkAnimationSpeed
 *        └─ InnerThirdPersonManager#setRotationAnglesHead(...)
 * </pre>
 *
 * <p>放在 TAIL 而不是 HEAD：原版 {@code setupAnim} 会重算手臂角度，
 * 只有 TAIL 覆盖才能保持旧版语义（这也是 1.21.1 版的原始注入位置）。
 */
@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin<T extends HumanoidRenderState> {

    @Shadow
    @Final
    public ModelPart head;
    @Shadow
    @Final
    public ModelPart body;
    @Shadow
    @Final
    public ModelPart leftArm;
    @Shadow
    @Final
    public ModelPart rightArm;

    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V",
            at = @At("TAIL"))
    private void tacz$setRotationAnglesHead(T state, CallbackInfo ci) {
        LivingEntity entity = state.getRenderData(ThirdPersonRenderState.ENTITY);
        if (entity != null) {
            // walkAnimationSpeed 即旧版 limbSwingAmount（LivingEntity#walkAnimation.speed）。
            InnerThirdPersonManager.setRotationAnglesHead(entity, rightArm, leftArm, body, head,
                    state.walkAnimationSpeed);
        }
    }
}
