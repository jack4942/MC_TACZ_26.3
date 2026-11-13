package com.tacz.guns.client.event;

/**
 * M51 / D6-1：26.3 的 {@code ViewportEvent.ComputeFov} 不再暴露 {@code usedConfiguredFov()}，
 * 但事件仍然每帧触发两次：
 *
 * <pre>
 * Camera#setup
 *   ├─ calculateFov(partialTicks)     → modifyFovBasedOnDeathOrFluid → ComputeFov（世界 FOV）
 *   └─ calculateHudFov(partialTicks)  → modifyFovBasedOnDeathOrFluid → ComputeFov（手部/HUD FOV，基准 70°）
 * </pre>
 *
 * 这里由 {@code CameraMixin} 在 {@code calculateHudFov} 前后置位，恢复「这一趟是手部 FOV」的区分，
 * 语义等价于旧版 {@code usedConfiguredFov() == false}。
 */
public final class FovPassState {
    private static boolean hudPass = false;

    private FovPassState() {
    }

    public static void setHudPass(boolean value) {
        hudPass = value;
    }

    public static boolean isHudPass() {
        return hudPass;
    }
}
