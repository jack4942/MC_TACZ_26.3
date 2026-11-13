package com.tacz.guns.mixin.client;

import com.tacz.guns.client.event.FovPassState;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M51 / D6-1：26.3 把 FOV 计算拆成 {@code calculateFov}（世界）与
 * {@code calculateHudFov}（手部，基准 70°）两个私有方法，二者都会经
 * {@code modifyFovBasedOnDeathOrFluid} 触发 {@code ViewportEvent.ComputeFov}，
 * 但事件本身不再携带「这是哪一趟」的标识。
 *
 * <p>本 mixin 在 {@code calculateHudFov} 前后置位 {@link FovPassState}，
 * 让 {@code CameraSetupEvent} 能恢复旧版 {@code usedConfiguredFov()} 的语义。
 * 在 {@code calculateFov} 头部额外清位，保证异常路径不会把标志泄漏到世界 FOV 那一趟。</p>
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    @Inject(method = "calculateFov", at = @At("HEAD"))
    private void tacz$beginWorldFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        FovPassState.setHudPass(false);
    }

    @Inject(method = "calculateHudFov", at = @At("HEAD"))
    private void tacz$beginHudFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        FovPassState.setHudPass(true);
    }

    @Inject(method = "calculateHudFov", at = @At("RETURN"))
    private void tacz$endHudFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        FovPassState.setHudPass(false);
    }
}
