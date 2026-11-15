package com.tacz.guns.client.event;

/**
 * M51 / D6-1 → M69：26.3 把 FOV 计算拆成 {@code calculateFov}（世界）与
 * {@code calculateHudFov}（手部，基准 70°）。
 *
 * <pre>
 * Camera#update
 *   ├─ fov    = calculateFov(...)     → projectionMatrix（世界）
 *   └─ hudFov = calculateHudFov(...)  → hudFov（手部 / HUD 3D）
 * </pre>
 *
 * <p>两者都经过 {@code modifyFovBasedOnDeathOrFluid}，该方法在 patched 26.3 里调用
 * {@code ClientHooks#getFieldOfView} 投送 {@code ViewportEvent.ComputeFov}。
 * 但 26.3 的事件不再暴露 1.21.1 的 {@code usedConfiguredFov()}，所以 M51 由
 * {@code CameraMixin} 在 {@code calculateHudFov} 前后置位，恢复「这一趟是手部 FOV」的区分。
 * M69c 调用栈实证该置位正确（世界 pass false / 手部 pass true）。
 *
 * <p>M69 起倍镜缩放改由 {@code CameraMixin} 的 RETURN 注入完成，不再依赖本标志；
 * 置位保留（无副作用），供 {@code CameraSetupEvent#observeComputeFov} 的诊断日志与
 * 兼容排查使用。M68 §5「事件不投送导致 FOV 断代」的推断已被 M69 推翻，详见
 * {@code out/scope-fov-restore-M69.md}。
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
