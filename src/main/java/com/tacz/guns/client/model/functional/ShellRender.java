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
     * <p>为什么需要它：{@code submit} 由模型提交阶段调用，而 {@code isSelf} 是在提交阶段
     * 设置的。若标志位的存活期短于「提交 → 绘制」这段间隔，门禁会在绘制期读到 {@code false}，
     * 抛壳<b>永远不画</b>，而日志里队列、开火、动画全都正常 —— 只能靠计数区分
     * 「没排队」与「排了队但没画」。
     */
    private static int devSubmitCalls;
    private static int devGateBlocked;
    private static int devGatePassed;
    private static int devQueuePeak;
    private static int devShellsDrawn;
    /** M74 dev-only：入队次数，用来区分「根本没排队」与「排了队又被清掉」。 */
    private static int devShellsAdded;
    /** M74 dev-only：Lua 侧 popShellFrom 被调用次数（定位「开火数 > 入队数」的损失点）。 */
    public static int devPopCalls;
    /** M74 dev-only：popShellFrom 里拿不到抛壳窗 ShellRender 的次数。 */
    public static int devPopNullModel;

    public static void devResetCounters() {
        devSubmitCalls = 0;
        devGateBlocked = 0;
        devGatePassed = 0;
        devQueuePeak = 0;
        devShellsDrawn = 0;
        devShellsAdded = 0;
        devPopCalls = 0;
        devPopNullModel = 0;
    }

    public static String devStats() {
        return "shell submit=" + devSubmitCalls + ", blocked=" + devGateBlocked
                + ", passed=" + devGatePassed + ", added=" + devShellsAdded
                + ", queuePeak=" + devQueuePeak + ", drawn=" + devShellsDrawn
                + ", popCalls=" + devPopCalls + ", popNull=" + devPopNullModel;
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

    private void renderShell(GunDisplayInstance display, GunData gunData, PoseStack poseStack, BedrockRenderContext context) {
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

        // 缓存一下 PoseStack（提交期快照：此时栈里还没有帧末的视图变换）
        for (Data data : SHELL_QUEUE) {
            if (data.normal == null && data.pose == null) {
                data.normal = new Matrix3f(poseStack.last().normal());
                data.pose = new Matrix4f(poseStack.last().pose());
            }
        }

        // 26.3：在**提交期**直接把弹壳排进同一个收集器。
        // 迁移前的写法是在这里登记 delegateRender，等下一次 submit 才执行 ——
        // 收集器此时已经换成了另一个 pass 的 storage，位姿又是上一帧的快照，
        // 几何提交成功但落在画外（M74a 实测：提交期 storage 与绘制期 storage 不是同一实例）。
        SHELL_QUEUE.forEach(data -> renderSingleShell(context, data, initialVelocity, acceleration,
                angularVelocity, shellModel, shellTexture));
    }

    private void renderSingleShell(BedrockRenderContext context, Data data, Vector3f initialVelocity,
                                   Vector3f acceleration, Vector3f angularVelocity,
                                   BedrockAmmoModel model, Identifier location) {
        // 再检查一次
        if (data.epoch != GunTime.epoch() || data.normal == null && data.pose == null) {
            return;
        }
        devShellsDrawn++;
        ItemDisplayContext transformType = context.transformType();
        int light = context.light();
        int overlay = context.overlay();

        // 先初始化到缓存位置和朝向
        PoseStack poseStack = new PoseStack();
        poseStack.last().normal().mul(data.normal);
        poseStack.last().pose().mul(data.pose);

        // 获取存留时间和各种参数
        long remindTime = GunTime.nowMillis() - data.timeStamp;
        double time = remindTime / 1000.0;
        Vector3f randomOffset = data.randomOffset;

        // 位移，满足标准的匀变速直线运动
        double x = (initialVelocity.x() + randomOffset.x()) * time + 0.5 * acceleration.x() * time * time;
        double y = (initialVelocity.y() + randomOffset.y()) * time + 0.5 * acceleration.y() * time * time;
        double z = (initialVelocity.z() + randomOffset.z()) * time + 0.5 * acceleration.z() * time * time;
        // 这里的位移是**枪体局部方块空间**的原值，不要除以 16：
        // 骨骼 pivot 与顶点在 BedrockPart / BedrockCubePerFace 里都已经除过 16，
        // 抛壳参数 initial_velocity=[5,2,1] / acceleration=[0,-10,0] 用的就是这个空间。
        // 1.20.1 与 1.21.1 两份参考实现同样是 translate(-x, -y, z)，从未缩放。
        poseStack.translate(-x, -y, z);

        // 旋转
        double xw = time * angularVelocity.x();
        double yw = time * angularVelocity.y();
        double zw = time * angularVelocity.z();
        poseStack.rotate(Axis.XN.rotationDegrees((float) xw));
        poseStack.rotate(Axis.YN.rotationDegrees((float) yw));
        poseStack.rotate(Axis.ZP.rotationDegrees((float) zw));
        // 弹壳模型的根骨 pivot 是 (0, 24, 0)（1.5 格），这句把它抵消掉，
        // 让弹壳落在抛壳口而不是上方 1.5 格。任何缩放都必须排在它之前 ——
        // 排在后面会把抵消不掉的 pivot 一起放大（放大 10 倍 = 扔到画外十几格）。
        poseStack.translate(0, -1.5, 0);

        RenderType shellType = RenderTypes.entityCutout(location);
        model.submit(poseStack, transformType, shellType, light, overlay, context.collector());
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
            this.renderShell(display, gunData, poseStack, context);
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
