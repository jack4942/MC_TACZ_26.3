package com.tacz.guns.mixin.client;

import com.tacz.guns.GunMod;
import com.tacz.guns.client.event.CameraSetupEvent;
import com.tacz.guns.client.event.FovPassState;
import net.minecraft.client.Camera;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * M51 / D6-1 → M69：26.3 的 FOV 完全在 {@link Camera} 内部计算：
 *
 * <pre>
 * Camera#update(DeltaTracker)
 *   ├─ fov    = calculateFov(partialTicks)     → setupPerspective → projection
 *   │                                          → CameraRenderState#projectionMatrix（世界）
 *   └─ hudFov = calculateHudFov(partialTicks) → CameraRenderState#hudFov（手部 / HUD 3D）
 * </pre>
 *
 * <p><b>M69 更正</b>：26.3 的 patched {@code Camera#modifyFovBasedOnDeathOrFluid}
 * 仍会调用 {@code ClientHooks#getFieldOfView(GameRenderer, Camera, partialTick, fov)}，
 * 后者 post {@code ViewportEvent.ComputeFov} 并把 {@code event.getFOV()} 作为返回值。
 * 实机调用栈（{@code out/runclient-M69c.log}）证明事件每帧投送 2 次，
 * 且 {@link FovPassState} 的 {@code hudPass} 分别为 {@code false} / {@code true}，
 * 与 1.21.1 语义一致 —— <b>事件通道一直是有效的</b>。M68 §5 判断「FOV 断代」是误判：
 * 它比较的两张图 lens on/off 都是 ADS，FOV 本来就相同，该对照无法判断放大。
 *
 * <p>M69 把倍镜缩放从「事件订阅 + 跨文件 {@link FovPassState} 置位」迁到这两个方法的
 * RETURN 注入。<b>这是通道重构，不是修 bug</b>，理由是：① 去掉 mixin 置位与订阅之间的
 * 脆弱耦合；② 旧订阅用 {@code event.setFOV()} 会<b>覆盖</b>其它 mod 对同一事件的修改，
 * 新通道以 {@code cir.getReturnValue()}（已含事件结果）为 base 做<b>叠加</b>；
 * ③ 直接对应 26.3 render-state 数据流，便于后续 A4 / 热成像扩展。
 *
 * <p>两个注入都标 {@code cancellable = true}（否则 {@code setReturnValue} 会抛
 * {@code CancellationException: The call ... is not cancellable}，M69a 实机踩过）；
 * 并带单帧异常降级 —— FOV 是每帧高频路径，资源索引早期未就绪时只牺牲一帧缩放，
 * 不中断渲染帧。{@link FovPassState} 的置位保留（无副作用），供诊断与兼容使用。
 */
@Mixin(Camera.class)
public abstract class CameraMixin {
    private static int taczFovDiagCount;
    private static int taczFovErrorCount;

    @Inject(method = "calculateFov", at = @At("HEAD"))
    private void tacz$beginWorldFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        FovPassState.setHudPass(false);
    }

    /** 世界 FOV：倍镜放大真正生效的地方。 */
    @Inject(method = "calculateFov", at = @At("RETURN"), cancellable = true)
    private void tacz$applyWorldFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        Camera camera = (Camera) (Object) this;
        float base = cir.getReturnValue();
        float result;
        try {
            result = CameraSetupEvent.computeWorldFov(camera.entity(), base, partialTicks);
        } catch (Throwable t) {
            logFovError("world", t);
            return; // 保留原返回值，只牺牲这一帧的缩放
        }
        cir.setReturnValue(result);
        if (Boolean.getBoolean("tacz.dev.scopeSelfTest")
                && taczFovDiagCount++ % 20 == 0 && taczFovDiagCount <= 401) {
            GunMod.LOGGER.info("[M69] Camera#calculateFov: base={} -> {}, partialTick={}, ComputeFov posts={}",
                    base, result, partialTicks, CameraSetupEvent.computeFovDispatchCount());
        }
    }

    @Inject(method = "calculateHudFov", at = @At("HEAD"))
    private void tacz$beginHudFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        FovPassState.setHudPass(true);
    }

    /** 手部 / HUD FOV：第一人称枪模型的透视，基准 70°。 */
    @Inject(method = "calculateHudFov", at = @At("RETURN"), cancellable = true)
    private void tacz$endHudFov(float partialTicks, CallbackInfoReturnable<Float> cir) {
        FovPassState.setHudPass(false);
        Camera camera = (Camera) (Object) this;
        float base = cir.getReturnValue();
        try {
            cir.setReturnValue(CameraSetupEvent.computeHudFov(camera.entity(), base, partialTicks));
        } catch (Throwable t) {
            logFovError("hud", t);
        }
    }

    private static void logFovError(String pass, Throwable t) {
        if (taczFovErrorCount++ < 3) {
            GunMod.LOGGER.error("[M69] {} FOV computation failed, keeping vanilla FOV for this frame", pass, t);
        }
    }
}
