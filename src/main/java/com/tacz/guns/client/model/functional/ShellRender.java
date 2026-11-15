package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.client.model.BedrockAmmoModel;
import com.tacz.guns.client.model.BedrockGunModel;
import com.tacz.guns.client.model.IFunctionalRenderer;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.tacz.guns.client.resource.GunDisplayInstance;
import com.tacz.guns.client.resource.index.ClientGunIndex;
import com.tacz.guns.client.resource.pojo.display.gun.ShellEjection;
import com.tacz.guns.compat.iris.IrisCompat;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.util.time.GunTime;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.concurrent.ConcurrentLinkedDeque;

public class ShellRender implements IFunctionalRenderer {
    // 抛壳队列
    private final ConcurrentLinkedDeque<Data> SHELL_QUEUE = new ConcurrentLinkedDeque<>();
    public static boolean isSelf = false;

    /**
     * M73 dev-only：量化「第一人称抛壳门禁」。
     *
     * <p>为什么需要它：{@code submit} 由模型绘制阶段的骨骼遍历调用，而
     * {@code isSelf} 是在提交阶段设置的。若标志位的存活期短于「提交 → 绘制」这段
     * 间隔，门禁会在绘制期读到 {@code false}，抛壳<b>永远不画</b>，而日志里
     * 队列、开火、动画全都正常 —— 只能靠计数区分「没排队」与「排了队但没画」。
     */
    private static int devSubmitCalls;
    private static int devGateBlocked;
    private static int devGatePassed;
    private static int devQueuePeak;
    private static int devShellsDrawn;
    /** M73d dev-only：入队次数，用来区分「根本没排队」与「排了队又被清掉」（queuePeak 恒为 1 的真因）。 */
    private static int devShellsAdded;
    /** M73d dev-only：首个被绘制的弹壳相对枪体的位移，判断它是不是落在画面外。 */
    private static String devFirstOffset = "-";

    public static void devResetCounters() {
        devSubmitCalls = 0;
        devGateBlocked = 0;
        devGatePassed = 0;
        devQueuePeak = 0;
        devShellsDrawn = 0;
        devShellsAdded = 0;
        devFirstOffset = "-";
    }

    public static String devStats() {
        return "shell submit=" + devSubmitCalls + ", blocked=" + devGateBlocked
                + ", passed=" + devGatePassed + ", added=" + devShellsAdded
                + ", queuePeak=" + devQueuePeak
                + ", drawn=" + devShellsDrawn + ", firstOffset=" + devFirstOffset;
    }

    /**
     * M73d dev-only：弹壳放大倍数。用于区分「几何已画但太小 / 被枪体挡住」与
     * 「几何根本没进可见范围」。产品逻辑不读它，默认 1.0。
     */
    private static float devShellScale() {
        try {
            return Float.parseFloat(System.getProperty("tacz.dev.shellScale", "1"));
        } catch (NumberFormatException e) {
            return 1.0F;
        }
    }

    private final BedrockGunModel bedrockGunModel;

    public ShellRender(BedrockGunModel bedrockGunModel) {
        this.bedrockGunModel = bedrockGunModel;
    }

    public void addShell(Vector3f randomVelocity) {
        if (SHELL_QUEUE.size() > 128) {
            SHELL_QUEUE.pollFirst();
        }
        devShellsAdded++;
        double xRandom = Math.random() * randomVelocity.x();
        double yRandom = Math.random() * randomVelocity.y();
        double zRandom = Math.random() * randomVelocity.z();
        Vector3f vector3f = new Vector3f((float) xRandom, (float) yRandom, (float) zRandom);
        SHELL_QUEUE.offerLast(new Data(GunTime.nowMillis(), vector3f));
    }

    private void renderShell(GunDisplayInstance display, GunData gunData, PoseStack poseStack, BedrockGunModel gunModel, BedrockRenderContext context) {
        ShellEjection shellEjection = display.getShellEjection();
        if (shellEjection == null) {
            SHELL_QUEUE.clear();
            return;
        }
        BedrockAmmoModel model = display.getShellModel();
        Identifier location = display.getShellTextureLocation();
        if (model == null || location == null) {
            var ammoIndex = TimelessAPI.getClientAmmoIndex(gunData.getAmmoId()).orElse(null);
            if (ammoIndex == null) {
                return;
            }
            model = ammoIndex.getShellModel();
            location = ammoIndex.getShellTextureLocation();
        }
        if (model == null || location == null) {
            return;
        }
        BedrockAmmoModel shellModel = model;
        Identifier shellTexture = location;
        long lifeTime = (long) (shellEjection.getLivingTime() * 1000);

        checkShellQueue(lifeTime);

        Vector3f initialVelocity = shellEjection.getInitialVelocity();
        Vector3f acceleration = shellEjection.getAcceleration();
        Vector3f angularVelocity = shellEjection.getAngularVelocity();

        // 缓存一下 PoseStack
        for (Data data : SHELL_QUEUE) {
            if (data.normal == null && data.pose == null) {
                data.normal = new Matrix3f(poseStack.last().normal());
                data.pose = new Matrix4f(poseStack.last().pose());
            }
        }

        // 渲染抛壳
        gunModel.delegateRender((poseStack1, delegateContext) ->
                SHELL_QUEUE.forEach(data -> renderSingleShell(delegateContext.transformType(), delegateContext.light(), delegateContext.overlay(),
                        data, initialVelocity, acceleration, angularVelocity, shellModel, shellTexture, delegateContext.collector())));
    }

    private void renderSingleShell(ItemDisplayContext transformType1, int light, int overlay, Data data, Vector3f initialVelocity, Vector3f acceleration, Vector3f angularVelocity, BedrockAmmoModel model, Identifier location, SubmitNodeCollector collector) {
        // 再检查一次
        if (data.epoch != GunTime.epoch() || data.normal == null && data.pose == null) {
            return;
        }
        devShellsDrawn++;
        // 先初始化到缓存位置和朝向
        PoseStack poseStack2 = new PoseStack();
        poseStack2.last().normal().mul(data.normal);
        poseStack2.last().pose().mul(data.pose);

        // 获取存留时间和各种参数
        long remindTime = GunTime.nowMillis() - data.timeStamp;
        double time = remindTime / 1000.0;
        Vector3f randomOffset = data.randomOffset;

        // 位移，满足标准的匀变速直线运动
        double x = (initialVelocity.x() + randomOffset.x()) * time + 0.5 * acceleration.x() * time * time;
        double y = (initialVelocity.y() + randomOffset.y()) * time + 0.5 * acceleration.y() * time * time;
        double z = (initialVelocity.z() + randomOffset.z()) * time + 0.5 * acceleration.z() * time * time;
        if ("-".equals(devFirstOffset)) {
            devFirstOffset = String.format("t=%.3fs, gun-space offset=(%.2f, %.2f, %.2f)", time, -x, -y, z);
        }
        poseStack2.translate(-x, -y, z);

        // 旋转
        double xw = time * angularVelocity.x();
        double yw = time * angularVelocity.y();
        double zw = time * angularVelocity.z();
        poseStack2.rotate(Axis.XN.rotationDegrees((float) xw));
        poseStack2.rotate(Axis.YN.rotationDegrees((float) yw));
        poseStack2.rotate(Axis.ZP.rotationDegrees((float) zw));
        poseStack2.translate(0, -1.5, 0);

        float shellScale = devShellScale();
        if (shellScale != 1.0F) {
            poseStack2.scale(shellScale, shellScale, shellScale);
        }
        model.submit(poseStack2, transformType1, RenderTypes.entityCutout(location), light, overlay, collector);
    }

    private void checkShellQueue(long lifeTime) {
        if (!SHELL_QUEUE.isEmpty()) {
            Data data = SHELL_QUEUE.peekFirst();
            if (data.epoch != GunTime.epoch() || (GunTime.nowMillis() - data.timeStamp) > lifeTime) {
                SHELL_QUEUE.pollFirst();
                checkShellQueue(lifeTime);
            }
        }
    }

    @Override
    public void submit(PoseStack poseStack, BedrockRenderContext context) {
        devSubmitCalls++;
        if (IrisCompat.isRenderShadow()) {
            return;
        }
        if (!isSelf) {
            devGateBlocked++;
            return;
        }
        devGatePassed++;
        if (!SHELL_QUEUE.isEmpty()) {
            devQueuePeak = Math.max(devQueuePeak, SHELL_QUEUE.size());
        }
        ItemStack currentGunItem = bedrockGunModel.getCurrentGunItem();
        IGun iGun = IGun.getIGunOrNull(currentGunItem);
        if (iGun == null) {
            return;
        }
        GunData gunData = TimelessAPI.getClientGunIndex(iGun.getGunId(currentGunItem)).map(ClientGunIndex::getGunData).orElse(null);
        if (gunData == null) {
            return;
        }
        TimelessAPI.getGunDisplay(currentGunItem).ifPresent(display -> {
            this.renderShell(display, gunData, poseStack, bedrockGunModel, context);
        });

    }

    public static class Data {
        public final long timeStamp;
        public final long epoch;
        public final Vector3f randomOffset;

        public Matrix3f normal = null;
        public Matrix4f pose = null;

        public Data(long timeStamp, Vector3f randomOffset) {
            this.timeStamp = timeStamp;
            this.epoch = GunTime.epoch();
            this.randomOffset = randomOffset;
        }
    }
}
