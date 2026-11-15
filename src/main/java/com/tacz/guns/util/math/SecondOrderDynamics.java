package com.tacz.guns.util.math;

import com.tacz.guns.util.time.GunTime;
import net.minecraft.client.Minecraft;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

public class SecondOrderDynamics {
    /**
     * M73：后坐力二阶动力学解算线程改为守护线程（理由同
     * {@code LocalPlayerDataHolder.SCHEDULED_EXECUTOR_SERVICE}）：26.3 的
     * {@code Minecraft#stop()} 不调 {@code System.exit}，非守护线程会让 JVM
     * 关不掉。下面静态块会预先拉起 15 条线程，一旦这个类被加载就是 15 条常驻线程。
     */
    public static final ScheduledExecutorService executorService = Executors.newScheduledThreadPool(15,
            runnable -> {
                Thread thread = new Thread(runnable, "TaCZ-2nd-order");
                thread.setDaemon(true);
                return thread;
            });

    static {
        for (int i = 0; i < 15; i++) {
            executorService.execute(() -> {
            });
        }
    }

    private final float k1;
    private final float k2;
    private final float k3;

    private float py;
    private float pyd;
    private float px;

    private float target;

    private boolean stop = false;

    /**
     * @param f  Natural frequency
     * @param z  Damping coefficient
     * @param r  Initial velocity
     * @param x0 Initial position
     */
    public SecondOrderDynamics(float f, float z, float r, float x0) {
        k1 = (float) (z / (Math.PI * f));
        k2 = (float) (1 / ((2 * Math.PI * f) * (2 * Math.PI * f)));
        k3 = (float) (r * z / (2 * Math.PI * f));

        py = px = x0;
        pyd = 0;

        target = x0;

        executorService.execute(this::update);
    }

    /**
     * @return processed y value
     */
    public float update(float x) {
        target = x;
        return get();
    }

    public float get() {
        // 修正罕见的 NAN 错误
        if (Float.isNaN(py)) {
            py = 0;
        }
        if (Float.isNaN(pyd)) {
            pyd = 0;
        }
        return py + 0.05f * pyd;
    }

    public void stop() {
        this.stop = true;
    }

    private void update() {
        while (!stop) {
            if (Minecraft.getInstance() == null || GunTime.shouldTick()) {
                // 修正罕见的 NAN 错误
                if (Float.isNaN(py)) {
                    py = 0;
                }
                if (Float.isNaN(pyd)) {
                    pyd = 0;
                }

                float t = 0.05f;
                float xd = (target - px) / t;
                float y = py + t * pyd;

                pyd = pyd + t * (px + k3 * xd - py - k1 * pyd) / k2;
                px = target;
                py = y;
            }

            try {
                Thread.sleep(6);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
