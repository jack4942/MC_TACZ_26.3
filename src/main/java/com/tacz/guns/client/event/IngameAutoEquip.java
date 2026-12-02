package com.tacz.guns.client.event;

import com.tacz.guns.GunMod;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.client.gameplay.LocalPlayerDataHolder;
import com.tacz.guns.client.gui.GunSmithTableScreen;
import com.tacz.guns.client.input.AimKey;
import com.tacz.guns.client.input.ReloadKey;
import com.tacz.guns.client.input.ShootKey;
import com.tacz.guns.client.model.functional.MuzzleFlashRender;
import com.tacz.guns.client.model.functional.ShellRender;
import com.tacz.guns.client.renderer.item.AnimateGeoItemRenderer;
import com.tacz.guns.client.renderer.item.GunItemRendererWrapper;
import com.tacz.guns.client.renderer.item.ItemAnimationRendererRegistry;
import com.tacz.guns.client.renderer.other.HumanoidOffhandRender;
import com.tacz.guns.client.renderer.scope.ScopePass;
import com.tacz.guns.resource.pojo.data.block.TabConfig;
import com.tacz.guns.inventory.GunSmithTableMenu;
import com.tacz.guns.util.time.GunTime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.advancements.AdvancementsScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;

import java.io.File;

/**
 * M63/M65 dev-only：进世界后自动装备一把「带瞄具的枪」，并按阶段截图，
 * 让「视觉复核」从人工目视变成可复现的产物。
 *
 * <p>为什么需要它：{@link ScopePass#record} 只在
 * {@code hasScope && scopePosPath != null && transformType.firstPerson()} 时发生，
 * 所以「没有枪 / 没有镜 / 不是第一人称」三者任一不满足，队列就永远是空的。
 *
 * <p><b>默认完全关闭</b>：复用 {@code -Dtacz.dev.scopeSelfTest=true}
 * （由 {@code runClient -PtaczQuickPlayWorld=<id>} 注入）。不带该参数的常规冒烟与生产
 * 行为不变。
 *
 * <p>装备路径刻意走<b>单人世界的内嵌服务端</b>（{@code IntegratedServer#execute} →
 * {@code ServerPlayer#getInventory}）：直接改 {@code LocalPlayer} 的背包会被服务端下一次
 * 同步覆盖，而走服务端是正常的、可同步的路径，也不需要依赖 {@code /give} 的组件 SNBT 语法。
 *
 * <p>M65 阶段机（每阶段结束请求一张截图，截图统一在 {@link RenderFrameEvent.Post} 执行，
 * 保证主渲染目标已经画完）：
 * <ol>
 *   <li>{@code m70-1-hip}：第一人称持装镜枪、未开镜；{@code m70-3-nohand} 关一臂对照；</li>
 *   <li>{@code aim(true)} 后 {@code m70-2-ads}：开镜状态（真正触发 ADS 路径）；</li>
 *   <li>stage 4（M70）同一机位四张对照：{@code m70-4-ads-lens}（FOV 开 + 镜片开）、
 *       {@code m70-5-ads-nolens}（FOV 开 + 镜片关）、{@code m70-6-ads-nofov}
 *       （FOV 关 + 镜片开，等价 M68 基线）、{@code m70-7-ads-legacy}
 *       （只切回迁移前的动画清理时序，复现竖直手臂）；</li>
 *   <li>{@code aim(false)} 复位；</li>
 *   <li>stage 5（M73）：按住开火，{@code m73-1-fire} / {@code m73-2-fire}，
 *       并打印抛壳 / 枪口火光的门禁计数；</li>
 *   <li>stage 5b（M74）：同一段连发，截图紧贴第一发之后（{@code m74-5-fire-shell} /
 *       {@code m74-6-fire-shell}）—— 弹壳初速 5 格/秒、只活 1 秒，晚一点采样就已经飞出画面；</li>
 *   <li>stage 57（M75）：把同一把枪用 {@code setFireMode(AUTO)} 重装一次，按住 16 tick，
 *       打印 {@code doShoot / fired / popCalls / added} —— 验证「发射数 N → 抛壳 N 次 → 入队 2N」；</li>
 *   <li>stage 59/60（M76/M77）：不开火、手动喂 {@code onShoot(stack)}，同 tick 入队与截图，
 *       一开一关 A/B 验证 renew 枪焰粒子（{@code -PtaczFpParticleOnly=true} 可跳过前序开火），
 *       {@code -PtaczSmokeOnly=true} 则关枪焰、放大枪烟验证世界粒子投递。</li>
 *   <li>stage 6（M73）：只把标志位复位时序切回迁移前（{@code tacz.dev.legacyFpFlags}），
 *       同一连发脚本再跑一遍，{@code m73-3-fire-legacy} / {@code m73-4-fire-legacy}，
 *       同一次运行的因果对照。</li>
 * </ol>
 */
@EventBusSubscriber(value = Dist.CLIENT, modid = GunMod.MOD_ID)
public final class IngameAutoEquip {

    private static final String PROPERTY = "tacz.dev.scopeSelfTest";
    private static final boolean ENABLED = Boolean.getBoolean(PROPERTY);
    // M63d 实测：glock_17 只允许 #tacz:pistol_sight，ACOG（type=scope）会被 allowAttachment
    // 拒绝，于是 hasScope=false、永远不 record。ak47 允许 #tacz:scope_scope，该 tag 含 ACOG。
    private static final Identifier GUN_ID = Identifier.fromNamespaceAndPath("tacz", "ak47");
    private static final Identifier SCOPE_ID = Identifier.fromNamespaceAndPath("tacz", "scope_acog_ta31");
    /** M100: 热成像验证时换装 reap_ir（THERMAL_WHITE_HOT，AK47 的 scope_scope tag 含它）。 */
    private static final Identifier THERMAL_SCOPE_ID = Identifier.fromNamespaceAndPath("tacz", "scope_reap_ir");
    /** 进世界后先等若干 tick，避免在区块 / 资源还没稳定时操作背包。 */
    private static final int EQUIP_DELAY_TICKS = 60;
    /** 装备后等第一人称模型稳定再截「持枪」图。 */
    private static final int HIP_SETTLE_TICKS = 40;
    /** 开镜后等 ADS 过渡（FOV / 姿态插值）完成再截「开镜」图。 */
    private static final int ADS_SETTLE_TICKS = 50;
    private static final int AIM_DELAY_TICKS = 5;

    private static boolean equipped;
    private static boolean scopeReported;
    private static boolean diagPrinted;
    /** M71 dev：tab 图标惰性解析自检只打一次。 */
    private static boolean tabIconReported;
    /** M74 dev：时间只钉一次正午。 */
    private static boolean timePinned;
    /** M102 dev：热源实体夹具只生成一次。 */
    private static boolean thermalFixtureSpawned;
    /** M103 dev：keep 探针用的空槽索引（-1 = 未找到）。 */
    private static int keepEmptySlot = -1;
    /** M104 dev：工作台预览夹具的准备/开屏阶段标志。 */
    private static boolean previewPrepared;
    private static boolean previewOpened;
    private static boolean advPrepared;
    private static boolean advOpened;
    private static int ticks;
    /** 0=未装备，1=持枪，2=关臂对照，3=开镜，4=镜片/FOV 对照，5=开火，55=抛壳像素门禁，57=全自动连发对照，6=开火（旧标志位时序对照）。 */
    private static int stage;
    private static int stageTicks;
    private static String pendingShot;
    /** M157 dev：收瞄 / 换弹时的镜片退场连拍状态。 */
    private static final float[] EXIT_PROBE_PROGRESS = {0.78F, 0.52F, 0.26F};
    private static boolean exitProbeReleased;
    private static int exitProbeShotIndex = -1;
    private static int exitProbeLastShotTick = -1;
    private static int exitProbeReloadAimTick = -1;
    private static boolean exitProbeReloadShot;
    /**
     * M152 dev：逐帧连拍计数。`pendingShot` 一帧只消费一次，抓不到枪口火光
     * （雪暴粒子只有几十毫秒）与飞行中的弹壳，所以另开一条按渲染帧推进的通道。
     */
    private static int frameBurstLeft;
    private static int frameBurstIndex;
    private static String frameBurstTag;
    /** M123：走路速率探针的上一次采样（walkDist / animPos / 坐标 / tick）。 */
    private static float devWalkPrevWd;
    private static float devWalkPrevPos;
    private static double devWalkPrevX;
    private static double devWalkPrevZ;
    private static int devWalkPrevTick = -1;
    /** M122 dev：位姿拍摄前的 FOV，拍完复原。 */
    private static int devPoseFovBackup = 70;
    /** M101 dev：资源重载验证的异步句柄与完成 tick（-1 未完成）。 */
    private static java.util.concurrent.CompletableFuture<Void> m101ReloadFuture;
    private static int m101ReloadDoneTick = -1;
    /** M101 dev：重载后 stateLock 解除、重新 ADS 发出的 tick（-1 未发出）。 */
    private static int m101AimSentTick = -1;
    /**
     * M149 dev：同一进程内扫手部 FOV 的标定台阶。跨进程两次启动的场景对不齐
     * （整帧差约 10 灰度），枪体差分会淹在背景噪声里，所以只能一个进程里连拍。
     */
    private static final int[] DEV_FOV_SWEEP = {70, 60, 55, 50, 45, 40, 35, 30};
    /** 每个台阶的停留 tick：二阶平滑器要收敛，5 tick 不够。 */
    private static final int DEV_FOV_STEP_TICKS = 24;
    /**
     * M150 dev：俯仰阶梯。第一人称枪体的位姿里有一组随视角走的项
     * （{@code rotate(XP, xRot*-0.1)}、{@code tanh(xRot/25)*25}、{@code rootNode.offsetY} 等），
     * 只在一处固定俯仰下量差异，分不清「基准平移不同」与「俯仰系数不同」。
     * 这里把 pitch 逐档压下，每档都留一张有枪帧 + 同帧背景板。
     */
    private static final float[] DEV_POSE_PITCH = {0.0F, -20.0F, -40.0F, -60.0F};
    /** 每档停留 tick：要等 setXRot 生效 + 平滑器收敛。 */
    private static final int DEV_POSE_STEP_TICKS = 20;

    private IngameAutoEquip() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (!equipped) {
            if (minecraft.player == null || minecraft.level == null) {
                return;
            }
            if (++ticks < EQUIP_DELAY_TICKS) {
                return;
            }
            equipped = true;
            equip(minecraft);
            stage = 1;
            stageTicks = 0;
            return;
        }

        // M89：诊断模式下的「保活」。之前标定阶段拍到 You Died，整批截图作废 ——
        // 角色一旦进入死亡状态，setHealth 清不掉死亡界面，只能 respawn。
        if (Boolean.getBoolean("tacz.dev.keepAlive") && minecraft.player != null) {
            if (minecraft.player.isDeadOrDying()) {
                minecraft.player.respawn();
                GunMod.LOGGER.info("[M89] player was dead -> respawned");
            } else if (minecraft.player.getHealth() < minecraft.player.getMaxHealth()) {
                minecraft.player.setHealth(minecraft.player.getMaxHealth());
            }
        }
        stageTicks++;
        // M103 dev：只验证第三人称「副手枪 / 快捷栏枪」层，跳过全部第一人称脚本。
        if (stage == 72) {
            tickOffhandLayer(minecraft);
            return;
        }
        // M103 dev：验证收枪 keep —— 切到空槽后旧枪应继续播完切出动画。
        if (stage == 73) {
            tickKeepProbe(minecraft);
            return;
        }
        // M104 dev：工作台 3D 旋转预览 —— 预览框里应是绕 Y 轴自转的枪模，而不是平面图标。
        if (stage == 74) {
            tickWorkbenchPreview(minecraft);
            return;
        }
        // M117 dev：Z 键改装界面 + 相机滚转探针。
        if (stage == 81) {
            tickRefitProbe(minecraft);
            return;
        }
        // M118 dev：走路 / 跑步抖动对照探针。
        if (stage == 82) {
            tickWalkProbe(minecraft);
            return;
        }
        // M119 dev：三个工作台方块的放置 / 破坏 / 掉落计数探针。
        if (stage == 83) {
            tickTableProbe(minecraft);
            return;
        }
        // M120 dev：第三人称挂枪层开关 A/B + 装附件后第一人称枪体消失。
        if (stage == 84) {
            tickTpScopeProbe(minecraft);
            return;
        }
        // M122 dev：挂枪位姿候选拍摄。
        if (stage == 85) {
            tickHotbarPoseProbe(minecraft);
            return;
        }
        // M126 dev：核实 Z 改装界面左上角的枪械属性图面板到底显示什么数值。
        if (stage == 86) {
            tickRefitPropsProbe(minecraft);
            return;
        }
        // M127 dev：手持枪右键无准星 + 子弹→枪 切换后枪体消失。
        if (stage == 87) {
            tickGunInHandProbe(minecraft);
            return;
        }
        // M149 dev：同一进程内扫手部 FOV（枪体尺寸标定）。
        if (stage == 88) {
            tickFovSweep(minecraft);
            return;
        }
        // M150 dev：同一进程内扫俯仰角（枪体位姿归因）。
        if (stage == 89) {
            tickPoseLadder(minecraft);
            return;
        }
        // M152 dev：开火瞬间的逐帧连拍（枪口火光 / 弹壳）。
        if (stage == 91) {
            tickFireProbe(minecraft);
            return;
        }
        // M113 dev：云/stencil A/B —— 固定机位抬头看天，截图验证云是否被地形遮挡。
        if (stage == 80) {
            tickCloudProbe(minecraft);
            return;
        }
        // M106 dev：进度（advancement）迁移 —— 打开进度界面并停在 tacz 页签。
        if (stage == 75) {
            tickAdvancementScreen(minecraft);
            return;
        }
        if (stage == 1) {
            // M113 dev：进世界后直达云探针 stage。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.cloudProbe")) {
                stage = 80;
                stageTicks = 0;
                return;
            }
            // M76 dev：只跑第一人称粒子 A/B —— 在任何开火后坐发生之前直达 stage 59，
            // 保证两帧截图机位完全一致（用 -PtaczFpParticleOnly=true 启用）。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.userBugDiag")) {
                stage = 62;
                stageTicks = 0;
                return;
            }
            // M117 dev：Z 键改装界面 / 相机滚转探针，装备后立即进入。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.refitProbe")) {
                stage = 81;
                stageTicks = 0;
                return;
            }
            // M118 dev：走路 / 跑步抖动对照探针。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.walkProbe")) {
                stage = 82;
                stageTicks = 0;
                return;
            }
            // M119 dev：工作台掉落探针。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.tableProbe")) {
                stage = 83;
                stageTicks = 0;
                return;
            }
            // M120 dev：第三人称挂枪层开关 + 装附件后第一人称枪体消失。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.tpScopeProbe")) {
                stage = 84;
                stageTicks = 0;
                return;
            }
            // M122 dev：第三人称挂枪位姿候选拍摄（5 组预设）。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.hotbarPoseProbe")) {
                stage = 85;
                stageTicks = 0;
                return;
            }
            // M126 dev：改装界面左上角属性图面板取证。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.refitPropsProbe")) {
                stage = 86;
                stageTicks = 0;
                return;
            }
            // M127 dev：手持枪 / 切枪后的第一人称渲染与准星。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.gunInHandProbe")) {
                stage = 87;
                stageTicks = 0;
                return;
            }
            // M149 dev：手部 FOV 扫描标定，装枪后立即进入。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.fovSweep")) {
                stage = 88;
                stageTicks = 0;
                return;
            }
            // M150 dev：俯仰阶梯 + 背景板，分离「基准平移」与「俯仰系数」。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.poseLadder")) {
                stage = 89;
                stageTicks = 0;
                return;
            }
            // M152 dev：开火逐帧连拍（火光 / 弹壳），装枪后立即进入。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.fireProbe")) {
                stage = 91;
                stageTicks = 0;
                return;
            }
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.fpParticleOnly")) {
                stage = 59;
                stageTicks = 0;
                return;
            }
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.offhandLayer")) {
                stage = 72;
                stageTicks = 0;
                return;
            }
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.keepProbe")) {
                stage = 73;
                stageTicks = 0;
                return;
            }
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.advancementScreen")) {
                advPrepared = false;
                advOpened = false;
                stage = 75;
                stageTicks = 0;
                return;
            }
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.workbenchPreview")) {
                previewPrepared = false;
                previewOpened = false;
                stage = 74;
                stageTicks = 0;
                return;
            }
            // M157 dev：镜片退场（收瞄虹膜 + 换弹淡出）连拍。
            if (stageTicks == 1 && Boolean.getBoolean("tacz.dev.scopeExitProbe")) {
                exitProbeReleased = false;
                exitProbeShotIndex = -1;
                exitProbeLastShotTick = -1;
                exitProbeReloadAimTick = -1;
                exitProbeReloadShot = false;
                stage = 92;
                stageTicks = 0;
                return;
            }
            // M74 dev：每轮把时间钉回正午。世界时间会随每次运行推进，夜里看不到 7cm 的弹壳。
            if (!timePinned && minecraft.getSingleplayerServer() != null && minecraft.player != null) {
                timePinned = true;
                minecraft.getSingleplayerServer().getCommands()
                        .performPrefixedCommand(minecraft.getSingleplayerServer().createCommandSourceStack(), "time set noon");
                GunMod.LOGGER.info("[M74] world time pinned to noon");
            }
            // M102 dev：在玩家视线前方生成一只静止的牛作为热源实体，验证热成像轮廓。
            if (Boolean.getBoolean("tacz.dev.thermalFixture") && !thermalFixtureSpawned
                    && minecraft.getSingleplayerServer() != null && minecraft.player != null) {
                thermalFixtureSpawned = true;
                spawnThermalFixture(minecraft);
            }
            if (!diagPrinted && minecraft.player != null && minecraft.level != null) {
                diagPrinted = true;
                ItemStack main = minecraft.player.getMainHandItem();
                IGun iGun = IGun.getIGunOrNull(main);
                Object scope = iGun == null ? "n/a"
                        : iGun.getAttachment(minecraft.level.registryAccess(), main, AttachmentType.SCOPE);
                GunMod.LOGGER.info("[M63] diag: main={}, isGun={}, camera={}, scope={}",
                        BuiltInRegistries.ITEM.getKey(main.getItem()), iGun != null,
                        minecraft.options.getCameraType(), scope);
            }
            // M71 dev：确认 26.3 组件格式 icon 在组件绑定后确实能惰性解析成非空
            // ItemStack，而不只是「解析期不报错、GUI 里却是空图标」。
            if (!tabIconReported) {
                tabIconReported = true;
                int total = 0;
                int resolved = 0;
                for (var entry : TimelessAPI.getAllCommonBlockIndex()) {
                    for (var tab : entry.getValue().getData().getTabs()) {
                        total++;
                        if (!tab.icon().isEmpty()) {
                            resolved++;
                        }
                    }
                }
                GunMod.LOGGER.info("[M71] tab icons resolved: {}/{} (lazy ItemStack.CODEC)", resolved, total);
                GunMod.LOGGER.info("[M72] legacy tab icons normalized: {}", TabConfig.legacyIconConversions());
            }
            if (!scopeReported) {
                int segments = ScopePass.lastExecutedSegments();
                if (segments > 0) {
                    scopeReported = true;
                    GunMod.LOGGER.info("[M63] real first-person scope segment replayed: {} segment(s)", segments);
                }
            }
            if (stageTicks >= HIP_SETTLE_TICKS) {
                pendingShot = "m70-1-hip";
                GunMod.LOGGER.info("[M65] requesting hip screenshot");
                probe(minecraft, "hip");
                stage = 2;
                stageTicks = 0;
            }
        } else if (stage == 2) {
            // M66 对照：先关掉真实左臂渲染，确认「柱状手臂」的来源，再恢复。
            if (stageTicks == 1) {
                System.setProperty("tacz.dev.noHandRender", "true");
            } else if (stageTicks == 21) {
                pendingShot = "m70-3-nohand";
                GunMod.LOGGER.info("[M66] requesting no-hand screenshot");
            } else if (stageTicks == 26) {
                System.clearProperty("tacz.dev.noHandRender");
                stage = 3;
                stageTicks = 0;
            }
        } else if (stage == 92) {
            // M157 dev：镜片退场时序连拍 —— 满进度 1 张、松手后按进度 3 张、换弹中 1 张。
            // 用来验证「镜孔半径随开镜进度收缩」与「换弹时镜内画面淡出」是否真的生效。
            if (stageTicks <= AIM_DELAY_TICKS) {
                AimKey.setControllerAimDown(true);
                if (minecraft.player != null && !IClientPlayerGunOperator
                        .fromLocalPlayer(minecraft.player).isAim()) {
                    aim(minecraft, true);
                }
            }
            if (stageTicks == ADS_SETTLE_TICKS) {
                pendingShot = "m157-a-adsfull";
                GunMod.LOGGER.info("[M157] shot a: full ADS, progress={}, isAim={}",
                        exitProbeProgress(), exitProbeAiming());
            } else if (stageTicks == ADS_SETTLE_TICKS + 2) {
                exitProbeReleased = true;
                exitProbeShotIndex = 0;
                exitProbeLastShotTick = stageTicks;
                aim(minecraft, false);
                GunMod.LOGGER.info("[M157] aim released, progress={}", exitProbeProgress());
            }
            if (exitProbeReleased && exitProbeShotIndex >= 0 && exitProbeShotIndex < EXIT_PROBE_PROGRESS.length) {
                float progress = exitProbeProgress();
                if (progress <= EXIT_PROBE_PROGRESS[exitProbeShotIndex]
                        && stageTicks - exitProbeLastShotTick >= 2) {
                    pendingShot = "m157-b-exit" + (exitProbeShotIndex + 1);
                    exitProbeLastShotTick = stageTicks;
                    GunMod.LOGGER.info("[M157] shot b{}: progress={}", exitProbeShotIndex + 1, progress);
                    exitProbeShotIndex++;
                }
            } else if (exitProbeReleased && exitProbeShotIndex >= EXIT_PROBE_PROGRESS.length) {
                if (exitProbeReloadAimTick < 0) {
                    exitProbeReloadAimTick = stageTicks;
                    aim(minecraft, true);
                    GunMod.LOGGER.info("[M157] re-ADS for reload shot, progress={}", exitProbeProgress());
                } else if (!exitProbeReloadShot && stageTicks >= exitProbeReloadAimTick + 20) {
                    exitProbeReloadShot = true;
                    exitProbeLastShotTick = stageTicks;
                    GunMod.LOGGER.info("[M157] reload pressed={}, progress={}, isAim={}",
                            ReloadKey.onReloadPress(), exitProbeProgress(), exitProbeAiming());
                } else if (exitProbeReloadShot && stageTicks == exitProbeLastShotTick + 3) {
                    pendingShot = "m157-c-reload";
                    GunMod.LOGGER.info("[M157] shot c: reloading, progress={}, isAim={}",
                            exitProbeProgress(), exitProbeAiming());
                }
            }
        } else if (stage == 3) {
            // M141: HOLD_TO_AIM 下 AimKey 每个 ClientTickEvent.Post 都会按「右键/手柄是否按住」
            // 同步 aim 状态；controllerAimDown 偶发被输入层清掉，于是 stage 3 的 aim(true)
            // 在下一 tick 就回滚成腰射，截图拿到的是腰射机位（日志特征：
            // aim diag after(true): isAim=true 之后紧跟 aim tick: isAim=false）。
            // 在 ADS 等待期每 tick 重新按住并补一次 aim，只作用于 dev 探针，不改产品逻辑。
            if (stageTicks >= AIM_DELAY_TICKS && minecraft.player != null) {
                AimKey.setControllerAimDown(true);
                var adsOperator = IClientPlayerGunOperator.fromLocalPlayer(minecraft.player);
                if (!adsOperator.isAim()) {
                    adsOperator.aim(true);
                }
            }
            // M67: 每 10 tick 采一次瞄准状态机分量，定位 isAim 被二次清空的位置。
            if (stageTicks % 10 == 0 && minecraft.player != null) {
                LocalPlayerDataHolder data =
                        IClientPlayerGunOperator.fromLocalPlayer(minecraft.player).getDataHolder();
                GunMod.LOGGER.info("[M67] aim tick: isAim={}, progress={}, now={}, drawTs={}, "
                                + "stateLock={}, timedLock={}",
                        data.clientIsAiming, data.clientAimingProgress,
                        GunTime.nowMillis(), data.clientDrawTimestamp,
                        data.clientStateLock, data.isTimedStateLocked());
            }
            if (stageTicks == AIM_DELAY_TICKS) {
                probe(minecraft, "before-aim");
                aim(minecraft, true);
            }
            if (stageTicks >= AIM_DELAY_TICKS + ADS_SETTLE_TICKS) {
                pendingShot = "m70-2-ads";
                GunMod.LOGGER.info("[M65] requesting ads screenshot");
                probe(minecraft, "ads");
                stage = 4;
                stageTicks = 0;
            }
        } else if (stage == 4) {
            // M101: 资源重载缓存 bug 验证。ADS 镜片稳定后截图 → 触发完整资源重载 →
            // 轮询完成 → 重新 ADS → 再截图，证明重载后镜片合成仍正常、旧 AtlasManager
            // 引用被 close 释放并重建。与 thermalScope 分支互斥，各自独立 dev 开关。
            if (Boolean.getBoolean("tacz.dev.reloadScope")) {
                if (stageTicks == 2) {
                    pendingShot = "m101-reload-before";
                    GunMod.LOGGER.info("[M101] requesting before-reload lens screenshot");
                } else if (stageTicks == 8) {
                    m101ReloadFuture = minecraft.reloadResourcePacks();
                    GunMod.LOGGER.info("[M101] resource reload requested (reloadResourcePacks)");
                } else if (m101ReloadDoneTick < 0 && m101ReloadFuture != null && m101ReloadFuture.isDone()) {
                    m101ReloadDoneTick = stageTicks;
                    m101ReloadFuture.join();
                    GunMod.LOGGER.info("[M101] resource reload finished at tick {}", stageTicks);
                    // 不在这里 aim：资源重载会把枪械状态机重新上锁（stateLock=true），
                    // 此刻 aim 会在下一 tick 被清掉。等状态锁自然解除后再走真实 ADS。
                } else if (m101ReloadDoneTick > 0 && m101AimSentTick < 0 && minecraft.player != null) {
                    // 轮询等 stateLock 解除；重载后 draw 动画需要若干 tick 才走完。
                    LocalPlayerDataHolder dh = IClientPlayerGunOperator
                            .fromLocalPlayer(minecraft.player).getDataHolder();
                    if (!dh.clientStateLock && !dh.isTimedStateLocked()) {
                        aim(minecraft, true);
                        m101AimSentTick = stageTicks;
                        GunMod.LOGGER.info("[M101] stateLock cleared at tick {}, re-ADS sent", stageTicks);
                    }
                } else if (m101ReloadDoneTick > 0 && m101AimSentTick < 0
                        && stageTicks >= m101ReloadDoneTick + 200) {
                    // 超时兜底：stateLock 若因异常一直不解除，不能让 dev harness 卡死。
                    GunMod.LOGGER.warn("[M101] stateLock never cleared after reload; skipping after-reload ADS");
                    aim(minecraft, false);
                    stage = 5;
                    stageTicks = 0;
                } else if (m101AimSentTick > 0 && stageTicks == m101AimSentTick + AIM_DELAY_TICKS) {
                    probe(minecraft, "after-reload-aim");
                } else if (m101AimSentTick > 0
                        && stageTicks == m101AimSentTick + AIM_DELAY_TICKS + ADS_SETTLE_TICKS) {
                    pendingShot = "m101-reload-after";
                    GunMod.LOGGER.info("[M101] requesting after-reload lens screenshot");
                } else if (m101AimSentTick > 0
                        && stageTicks >= m101AimSentTick + AIM_DELAY_TICKS + ADS_SETTLE_TICKS + 12) {
                    probe(minecraft, "after-reload-done");
                    aim(minecraft, false);
                    stage = 5;
                    stageTicks = 0;
                    GunMod.LOGGER.info("[M101] reload verification sequence finished");
                }
                return;
            }
            // M68: ADS 已走真实路径生效，forceLens 兜底彻底移除；镜片由生产门禁
            // ScopeLensComposite#isAim() 自动激活。
            // M69: 同一机位截三张，分离「镜片遮罩」与「倍镜 FOV 放大」两个效果：
            //   4 = FOV 开 + lens 开（终态）；5 = FOV 开 + lens 关；6 = FOV 关 + lens 开。
            // M70: 再加第 7 张 —— 维持同一 ADS 机位，只把动画清理时序切回迁移前的
            // 「提交完立刻清」，复现竖直柱状手臂，作为本次修复的因果对照。
            // M100: thermalScope 夹具下，在镜片激活期间依次切 VisionMode 3/4/5 截图，
            // 再关镜片截一张光学对照，验证三种热成像调色板真实生效。
            if (Boolean.getBoolean("tacz.dev.thermalScope")) {
                if (stageTicks == 2) {
                    System.setProperty("tacz.dev.forceVisionMode", "3");
                    pendingShot = "m100-thermal-white-hot";
                    GunMod.LOGGER.info("[M100] requesting THERMAL_WHITE_HOT screenshot");
                } else if (stageTicks == 10) {
                    System.setProperty("tacz.dev.forceVisionMode", "4");
                    pendingShot = "m100-thermal-black-hot";
                    GunMod.LOGGER.info("[M100] requesting THERMAL_BLACK_HOT screenshot");
                } else if (stageTicks == 18) {
                    System.setProperty("tacz.dev.forceVisionMode", "5");
                    pendingShot = "m100-thermal-ironbow";
                    GunMod.LOGGER.info("[M100] requesting THERMAL_IRONBOW screenshot");
                } else if (stageTicks == 26) {
                    System.setProperty("tacz.dev.noLens", "true");
                    pendingShot = "m100-thermal-nolens";
                    GunMod.LOGGER.info("[M100] requesting thermal-off optical control screenshot");
                } else if (stageTicks == 34) {
                    System.clearProperty("tacz.dev.noLens");
                    System.clearProperty("tacz.dev.forceVisionMode");
                    aim(minecraft, false);
                } else if (stageTicks >= 60) {
                    probe(minecraft, "after-unaim");
                    stage = 5;
                    stageTicks = 0;
                    GunMod.LOGGER.info("[M100] thermal screenshot sequence finished");
                }
                return;
            }
            if (stageTicks == 2) {
                pendingShot = "m70-4-ads-lens";
                GunMod.LOGGER.info("[M70] requesting lens-on + fov-on screenshot (real ADS path, fixed cleanup)");
            } else if (stageTicks == 10 && Boolean.getBoolean("tacz.dev.rangefinderFixture")) {
                System.clearProperty("tacz.dev.noRangefinder");
                pendingShot = "m81-rangefinder-on";
                GunMod.LOGGER.info("[M81] requesting impact-prediction screenshot (on)");
            } else if (stageTicks == 11 && Boolean.getBoolean("tacz.dev.rangefinderFixture")) {
                System.setProperty("tacz.dev.noRangefinder", "true");
                pendingShot = "m81-rangefinder-off";
                GunMod.LOGGER.info("[M81] requesting impact-prediction screenshot (off)");
            } else if (stageTicks == 12) {
                GunMod.LOGGER.info("[M81] {}", com.tacz.guns.client.model.functional.RangefinderImpactPredictionRender.devStats());
                com.tacz.guns.client.model.functional.RangefinderImpactPredictionRender.devSubmits = 0;
                com.tacz.guns.client.model.functional.RangefinderImpactPredictionRender.devRendered = 0;
                System.clearProperty("tacz.dev.noRangefinder");
            } else if (stageTicks == 8) {
                System.setProperty("tacz.dev.noLens", "true");
            } else if (stageTicks == 28) {
                pendingShot = "m70-5-ads-nolens";
                GunMod.LOGGER.info("[M70] requesting lens-off + fov-on screenshot");
            } else if (stageTicks == 34) {
                System.clearProperty("tacz.dev.noLens");
                // 关掉 FOV 缩放，留 28 tick 让 WORLD_FOV_DYNAMICS / 场景重画稳定。
                System.setProperty("tacz.dev.noFov", "true");
            } else if (stageTicks == 62) {
                pendingShot = "m70-6-ads-nofov";
                GunMod.LOGGER.info("[M70] requesting lens-on + fov-off screenshot (M68 baseline)");
            } else if (stageTicks == 68) {
                System.clearProperty("tacz.dev.noLens");
                System.clearProperty("tacz.dev.noFov");
                // 保持 ADS，不复位瞄准；只切回旧的动画清理时序。
                System.setProperty("tacz.dev.legacyCleanup", "true");
                GunMod.LOGGER.info("[M70] enabling tacz.dev.legacyCleanup for same-view control");
            } else if (stageTicks == 98) {
                pendingShot = "m70-7-ads-legacy";
                GunMod.LOGGER.info("[M70] requesting same-view screenshot with legacy cleanup timing");
            } else if (stageTicks == 104) {
                System.clearProperty("tacz.dev.legacyCleanup");
                aim(minecraft, false);
            } else if (stageTicks >= 144) {
                probe(minecraft, "after-unaim");
                stage = 5;
                stageTicks = 0;
                GunMod.LOGGER.info("[M65] auto-screenshot sequence finished");
            }
        } else if (stage == 5) {
            // M73：开火序列，量化「第一人称抛壳 / 枪口火光」的门禁。
            // 走与 AimKey 同一套 controller 输入（ShootKey#shootControllerTick），
            // 不伪造按钮状态、不放宽产品逻辑。
            if (stageTicks == 1) {
                ShellRender.devResetCounters();
                MuzzleFlashRender.devResetCounters();
                ShootKey.shootControllerTick(true);
                GunMod.LOGGER.info("[M73] holding fire for a burst");
            } else if (stageTicks == 3) {
                pendingShot = "m73-1-fire";
                GunMod.LOGGER.info("[M73] requesting fire screenshot #1");
            } else if (stageTicks == 10) {
                pendingShot = "m73-2-fire";
                GunMod.LOGGER.info("[M73] requesting fire screenshot #2");
            } else if (stageTicks == 36) {
                ShootKey.shootControllerTick(false);
            } else if (stageTicks == 20) {
                GunMod.LOGGER.info("[M73] fixed burst: {}", ShellRender.devStats());
                GunMod.LOGGER.info("[M73] fixed burst: {}", MuzzleFlashRender.devStats());
                stage = 55;
                stageTicks = 0;
            }
        } else if (stage == 55) {
            // M74：抛壳像素门禁。弹壳初速 5 格/秒、只活 1 秒，截图必须紧贴第一发之后，
            // 否则它已经飞出画面（采样点落在 t≈1s 时位移约 5 格）。
            // 这里每个 tick 都按住开火（stage 5 只在第 1 tick 按一次，只出 2 发），
            // 才能把「入队数 vs 实际发数」放到同一个量级上比对。
            if (stageTicks == 1) {
                ShellRender.devResetCounters();
                MuzzleFlashRender.devResetCounters();
                com.tacz.guns.client.gameplay.LocalPlayerShoot.devResetShootCounters();
                GunMod.LOGGER.info("[M74] holding fire for the shell burst");
            }
            if (stageTicks >= 1 && stageTicks <= 16) {
                ShootKey.shootControllerTick(true);
            }
            if (stageTicks == 3) {
                pendingShot = "m74-5-fire-shell";
                GunMod.LOGGER.info("[M74] requesting shell screenshot #1");
            } else if (stageTicks == 4) {
                pendingShot = "m74-6-fire-shell";
                GunMod.LOGGER.info("[M74] requesting shell screenshot #2");
            } else if (stageTicks == 17) {
                ShootKey.shootControllerTick(false);
            } else if (stageTicks == 20) {
                GunMod.LOGGER.info("[M74] shell burst: {}", ShellRender.devStats());
                GunMod.LOGGER.info("[M74] shell burst: {}", MuzzleFlashRender.devStats());
                GunMod.LOGGER.info("[M75] shot chain: {}", com.tacz.guns.client.gameplay.LocalPlayerShoot.devShootStats());
                stage = 57;
                stageTicks = 0;
            }
        } else if (stage == 57) {
            // M75：`added=2` 的定性实验。上一段（stage 55）证明整轮只打出 **1 发** ——
            // `ShootKey#autoShoot` 里 `canContinuouslyShoot = fireMode == AUTO || isBurstAuto`，
            // 默认的 ak47 是 SEMI，"按住不放" 只会触发一次，于是 `popShellFrom` 只被调用 1 次、
            // `added=2`（枪体 + LOD 各一颗）。
            // 这里把同一把枪用 `setFireMode(AUTO)` 重装一次，其余（机位、连发脚本、计数）不变，
            // 用来验证「发射数 N → popCalls N → added 2N」这条链是不是严格线性。
            if (stageTicks == 1) {
                equip(minecraft, FireMode.AUTO);
                GunMod.LOGGER.info("[M75] re-equipped ak47 as FULL_AUTO");
            } else if (stageTicks == 6) {
                ShellRender.devResetCounters();
                MuzzleFlashRender.devResetCounters();
                com.tacz.guns.client.gameplay.LocalPlayerShoot.devResetShootCounters();
                GunMod.LOGGER.info("[M75] full-auto burst start");
            }
            if (stageTicks >= 6 && stageTicks <= 22) {
                ShootKey.shootControllerTick(true);
            }
            if (stageTicks == 8) {
                pendingShot = "m75-1-fire-auto";
                GunMod.LOGGER.info("[M75] requesting full-auto screenshot #1");
            } else if (stageTicks == 14) {
                pendingShot = "m75-2-fire-auto";
                GunMod.LOGGER.info("[M75] requesting full-auto screenshot #2");
            } else if (stageTicks == 23) {
                ShootKey.shootControllerTick(false);
            } else if (stageTicks == 26) {
                GunMod.LOGGER.info("[M75] full-auto shell burst: {}", ShellRender.devStats());
                GunMod.LOGGER.info("[M75] full-auto flash burst: {}", MuzzleFlashRender.devStats());
                GunMod.LOGGER.info("[M75] full-auto shot chain: {}",
                        com.tacz.guns.client.gameplay.LocalPlayerShoot.devShootStats());
                stage = 58;
                stageTicks = 0;
            }
        } else if (stage == 58) {
            // M75/M153：四边形枪口火光（现在是所有枪包的默认路径，见 MuzzleFlash#rendersQuadFlash）。
            // 判据：**不开火**（开火后坐会把相机甩到天上、枪口出画），只每 tick 手动喂 `onShoot()`
            // 维持 50ms 时间窗，机位完全静止；相邻两帧一开一关求差即可孤立出火光本身。
            if (stageTicks == 1) {
                MuzzleFlashRender.devResetCounters();
                GunMod.LOGGER.info("[M75] quad muzzle flash probe on ak47, x15, no firing");
            }
            if (stageTicks >= 3 && stageTicks <= 16) {
                // 不开火，只刷新时间戳；机位与枪械动画都保持静止。
                MuzzleFlashRender.onShoot();
            }
            if (stageTicks == 6) {
                pendingShot = "m75-5-flash-x15-on";
                GunMod.LOGGER.info("[M75] requesting legacy flash screenshot (on)");
            } else if (stageTicks == 7) {
                // 只有一个 suppress 开关能真正关掉火光，用来取「无火光」基线帧。
                System.setProperty("tacz.dev.suppressMuzzleFlash", "true");
                pendingShot = "m75-6-flash-x15-off";
                GunMod.LOGGER.info("[M75] requesting legacy flash screenshot (off baseline)");
            } else if (stageTicks == 8) {
                System.clearProperty("tacz.dev.suppressMuzzleFlash");
                pendingShot = "m75-7-flash-x15-on2";
                GunMod.LOGGER.info("[M75] requesting legacy flash screenshot (on again)");
            } else if (stageTicks == 20) {
                GunMod.LOGGER.info("[M75] legacy flash static test: {}", MuzzleFlashRender.devStats());
                System.clearProperty("tacz.dev.suppressMuzzleFlash");
                stage = 59;
                stageTicks = 0;
            }
        } else if (stage == 62) {
            // M87–M89：用户报的三个问题（R 换弹 / 镜头左倾 / F5 第三人称无动作）诊断 + 第三人称标定。
            // tick 计划：1 布防 / 2 备弹 / 3-16 标定 / 21-30 后坐力 / 35-37 换弹 / 40-50 渲染探针 / 55 收尾
            if (stageTicks == 1) {
                equip(minecraft, FireMode.AUTO);
                System.setProperty("tacz.dev.inputDiag", "true");
                com.tacz.guns.client.event.CameraSetupEvent.devRecoilCallsTotal = 0;
                com.tacz.guns.client.event.CameraSetupEvent.devRecoilApplied = 0;
                com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadEnter = 0;
                com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadNoGun = 0;
                com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadNoData = 0;
                com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadInventoryAmmo = 0;
                com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadLocked = 0;
                com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadShootRecent = 0;
                com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadNoAmmo = 0;
                com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadOk = 0;
                GunMod.LOGGER.info("[M87] diag armed (calib={})", Boolean.getBoolean("tacz.dev.tpGunCalib"));
            } else if (stageTicks == 2) {
                var server = minecraft.getSingleplayerServer();
                if (server != null) {
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (sp == null) return;
                        for (int i = 0; i < 3; i++) {
                            ItemStack ammo = new ItemStack(com.tacz.guns.init.ModItems.AMMO.get(), 64);
                            if (ammo.getItem() instanceof com.tacz.guns.api.item.IAmmo iAmmo) {
                                iAmmo.setAmmoId(ammo, net.minecraft.resources.Identifier.fromNamespaceAndPath("tacz", "762x39"));
                            }
                            sp.getInventory().add(ammo);
                        }
                        sp.inventoryMenu.broadcastChanges();
                        GunMod.LOGGER.info("[M87] ammo granted");
                    });
                }
            } else if (Boolean.getBoolean("tacz.dev.tpGunCalib") && stageTicks >= 3 && stageTicks <= 16) {
                // M89：标定必须排在开火之前 —— 上一版排在开火后，角色已死亡，拍到的全是 You Died。
                if (stageTicks == 3) {
                    minecraft.player.setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND,
                            new ItemStack(net.minecraft.world.item.Items.STICK));
                    GunMod.LOGGER.info("[M89] offhand stick: {}", minecraft.player.getOffhandItem());
                } else if (stageTicks == 4) {
                    minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
                    GunMod.LOGGER.info("[M89] calib camera -> {}, hp={}",
                            minecraft.options.getCameraType(), minecraft.player.getHealth());
                } else if (stageTicks >= 5 && stageTicks <= 14) {
                    int i = (stageTicks - 5) / 2;
                    String[] offs = {"0,0,0", "0,0.5,0", "0,-0.5,0", "0.5,0,0.5", "-0.5,0,-0.5"};
                    if ((stageTicks - 5) % 2 == 0) {
                        System.setProperty("tacz.dev.tpGunOffset", offs[i]);
                        System.setProperty("tacz.dev.tpGunBoost", "3");
                    } else {
                        pendingShot = "m89-calib-" + i;
                        GunMod.LOGGER.info("[M89] calib {} offset={}", i, offs[i]);
                    }
                } else if (stageTicks == 16) {
                    minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                    System.clearProperty("tacz.dev.tpGunOffset");
                    System.clearProperty("tacz.dev.tpGunBoost");
                    pendingShot = "m89-calib-back";
                    GunMod.LOGGER.info("[M89] back view after calib sweep");
                }
            } else if (stageTicks >= 21 && stageTicks <= 30) {
                ShootKey.shootControllerTick(true);
            } else if (stageTicks == 31) {
                ShootKey.shootControllerTick(false);
                GunMod.LOGGER.info("[M87] recoil: callsPerFrame={}, total={}, applied={}",
                        com.tacz.guns.client.event.CameraSetupEvent.devRecoilCallsLastFrame,
                        com.tacz.guns.client.event.CameraSetupEvent.devRecoilCallsTotal,
                        com.tacz.guns.client.event.CameraSetupEvent.devRecoilApplied);
                GunMod.LOGGER.info("[M87] yRot now={} (baseline 180.0, drift={})",
                        minecraft.player.getYRot(), minecraft.player.getYRot() - 180.0F);
            } else if (stageTicks == 35) {
                com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
                        .fromLocalPlayer(minecraft.player).reload();
            } else if (stageTicks == 37) {
                GunMod.LOGGER.info("[M87] lockBlock={}, clientStateLock={}",
                        com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
                                .fromLocalPlayer(minecraft.player).getDataHolder().devLockBlock,
                        com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator
                                .fromLocalPlayer(minecraft.player).getDataHolder().clientStateLock);
                GunMod.LOGGER.info("[M87] reload: enter={}, noGun={}, noData={}, invAmmo={}, locked={}, "
                                + "shootRecent={}, noAmmo={}, ok={}, last={}",
                        com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadEnter,
                        com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadNoGun,
                        com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadNoData,
                        com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadInventoryAmmo,
                        com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadLocked,
                        com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadShootRecent,
                        com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadNoAmmo,
                        com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadOk,
                        com.tacz.guns.client.gameplay.LocalPlayerReload.devReloadLastReason);
            } else if (stageTicks == 40) {
                minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                GunMod.LOGGER.info("[M87] switched to third person: {}", minecraft.options.getCameraType());
            } else if (stageTicks == 41) {
                System.clearProperty("tacz.dev.tpGunSkip");
                if (Boolean.getBoolean("tacz.dev.tpGunLift")) {
                    // M89：背后视角 + 把枪抬高 2 格，判定 1 倍缩放下枪到底有没有画出来。
                    System.setProperty("tacz.dev.tpGunOffset", "0,2,0");
                }
                pendingShot = Boolean.getBoolean("tacz.dev.tpGunCube") ? "m90-cube" : "m89-lift-on";
                GunMod.LOGGER.info("[M89] tp A/B: gun on, offset={}", System.getProperty("tacz.dev.tpGunOffset"));
            } else if (stageTicks == 42) {
                System.setProperty("tacz.dev.tpGunSkip", "true");
                pendingShot = "m89-lift-off";
                GunMod.LOGGER.info("[M89] tp A/B: gun off");
            } else if (stageTicks == 43) {
                System.clearProperty("tacz.dev.tpGunSkip");
                System.clearProperty("tacz.dev.tpGunOffset");
                // M93：第三人称开火动画诊断 —— 抬枪露出 + 连发 + 逐帧截图。
                // 对照组：默认(LOD 模型, lod=true) vs -PtaczTpNoLod(高模)。
                if (Boolean.getBoolean("tacz.dev.tpFireDiag")) {
                    System.setProperty("tacz.dev.tpGunOffset", "0,1.5,0");
                    GunMod.LOGGER.info("[M93] tpFireDiag armed: lodDisabled={}",
                            Boolean.getBoolean("tacz.dev.tpNoLod"));
                }
            } else if (Boolean.getBoolean("tacz.dev.tpFireDiag") && stageTicks >= 44 && stageTicks <= 47) {
                if (stageTicks == 44) {
                    com.tacz.guns.client.gameplay.LocalPlayerShoot.devResetShootCounters();
                    ShootKey.shootControllerTick(true);
                    pendingShot = "m93-tp-fire-44";
                    GunMod.LOGGER.info("[M93] tp fire start @44");
                } else if (stageTicks == 45) {
                    pendingShot = "m93-tp-fire-45";
                } else if (stageTicks == 46) {
                    pendingShot = "m93-tp-fire-46";
                } else if (stageTicks == 47) {
                    ShootKey.shootControllerTick(false);
                    pendingShot = "m93-tp-fire-47";
                    GunMod.LOGGER.info("[M93] tp fire stop @47 stats={}",
                            com.tacz.guns.client.gameplay.LocalPlayerShoot.devShootStats());
                }
            } else if (stageTicks == 50) {
                GunMod.LOGGER.info("[M89] playerPos=({},{},{}), camPos={}",
                        minecraft.player.getX(), minecraft.player.getY(), minecraft.player.getZ(),
                        minecraft.gameRenderer.mainCamera().position());
                GunMod.LOGGER.info("[M91] vertex samples: {}",
                        com.tacz.guns.client.model.bedrock.VertexProbe.SAMPLES);
                GunMod.LOGGER.info("[M89] tp draw samples: {}",
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devSamples);
                GunMod.LOGGER.info("[M89] geometry: submit={}, drawCallbacks={} (fp={}, tp={})",
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devSubmitCalls,
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawCallbacks,
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawFirstPerson,
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawThirdPerson);
                GunMod.LOGGER.info("[M88] wrapper: calls={}, tpModel={}, tpSlotTex={}, displayMissing={}",
                        com.tacz.guns.client.renderer.item.GunItemRendererWrapper.devWrapperCalls,
                        com.tacz.guns.client.renderer.item.GunItemRendererWrapper.devWrapperTpModel,
                        com.tacz.guns.client.renderer.item.GunItemRendererWrapper.devWrapperTpSlotTex,
                        com.tacz.guns.client.renderer.item.GunItemRendererWrapper.devWrapperDisplayMissing);
                GunMod.LOGGER.info("[M88] item model: update={} (tp={}, last={}), submit={} (tp={}), registryNull={}",
                        com.tacz.guns.client.renderer.item.TaczBedrockItemModel.devUpdateTotal,
                        com.tacz.guns.client.renderer.item.TaczBedrockItemModel.devUpdateThirdPerson,
                        com.tacz.guns.client.renderer.item.TaczBedrockItemModel.devLastUpdateCtx,
                        com.tacz.guns.client.renderer.item.TaczBedrockItemModel.devSubmitTotal,
                        com.tacz.guns.client.renderer.item.TaczBedrockItemModel.devSubmitThirdPerson,
                        com.tacz.guns.client.renderer.item.TaczBedrockItemModel.devRegistryNull);
            } else if (stageTicks == 55) {
                minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                System.clearProperty("tacz.dev.inputDiag");
                System.clearProperty("tacz.dev.tpGunOffset");
                System.clearProperty("tacz.dev.tpGunBoost");
                System.clearProperty("tacz.dev.tpGunSkip");
                stage = 59;
                stageTicks = 0;
            }
            // M93: 停火后逐 tick 对比同步 cooldown 与本地真实间隔，定位 R 换弹状态锁残值来源。
            if (Boolean.getBoolean("tacz.dev.inputDiag") && stageTicks >= 31 && stageTicks <= 48) {
                var dh = IClientPlayerGunOperator.fromLocalPlayer(minecraft.player).getDataHolder();
                long syn = com.tacz.guns.api.entity.IGunOperator.fromLivingEntity(minecraft.player).getSynShootCoolDown();
                GunMod.LOGGER.info("[M93] dt={}t syn={} localElapsed={} clientBaseTs={} shootTs={} lock={} block={}",
                        stageTicks - 31, syn,
                        GunTime.nowMillis() - dh.clientShootTimestamp,
                        dh.clientBaseTimestamp, dh.clientShootTimestamp,
                        dh.clientStateLock, dh.devLockBlock);
            }
        } else if (stage == 59) {
            // M76：renew 枪械的第一人称枪焰粒子。同样**不开火**，每 tick 手动调用
            // `MuzzleParticleManager.onShoot(stack)` 入队开火粒子请求 —— 机位与枪械动画全静止，
            // 相邻帧 A/B 只差「画不画粒子」。计数 `quads` 区分「没生成粒子」与「生成但没画」。
            if (stageTicks == 1) {
                System.clearProperty("tacz.dev.noFpParticles");
                System.clearProperty("tacz.dev.noTextShow");
                if (Boolean.getBoolean("tacz.dev.ammoBoxModels")) placeAmmoBoxes(minecraft, true);
                if (Boolean.getBoolean("tacz.dev.pegboardTint")) placePegboard(minecraft, true);
                if (Boolean.getBoolean("tacz.dev.fpSmokeOnly")) {
                    System.setProperty("tacz.dev.fpFlashScale", "0");
                    System.setProperty("tacz.dev.fpSmokeScale", "8");
                } else {
                    System.setProperty("tacz.dev.fpFlashScale", System.getProperty("tacz.dev.probeFlashScale", "12"));
                }
                minecraft.player.setXRot(0.0F);
                minecraft.player.setYRot(180.0F);
                com.tacz.guns.client.particle.MuzzleParticleManager.resetParticles();
                com.tacz.guns.client.event.FirstPersonParticleTicker.devTicks = 0;
                GunMod.LOGGER.info("[M76] FP particles ON, static camera");
            }
            // M79 基线：在任何粒子入队之前，静态机位拍一张「手 + 配件」对照图，
            // 用于比较功能渲染器从绘制期委托改成提交期提交前后的像素差异。
            if (stageTicks == 20) {
                pendingShot = Boolean.getBoolean("tacz.dev.ammoBoxModels") ? "m83-ammo-on"
                        : Boolean.getBoolean("tacz.dev.pegboardTint") ? "m82-tint-on" : "m80-text-on";
                com.tacz.guns.client.model.BedrockAnimatedModel.devSubmitPhaseCalls = 0;
                com.tacz.guns.client.model.functional.TextShowRender.devSubmits = 0;
                com.tacz.guns.client.model.functional.TextShowRender.devTexts = 0;
                com.tacz.guns.client.model.functional.TextShowRender.devSubmitted = 0;
                GunMod.LOGGER.info("[M79] requesting hands/attachments baseline screenshot");
            } else if (stageTicks == 21) {
                GunMod.LOGGER.info("[M80] submitPhase={}, textShow submit={} text={} submitted={} last='{}'",
                        com.tacz.guns.client.model.BedrockAnimatedModel.devSubmitPhaseCalls,
                        com.tacz.guns.client.model.functional.TextShowRender.devSubmits,
                        com.tacz.guns.client.model.functional.TextShowRender.devTexts,
                        com.tacz.guns.client.model.functional.TextShowRender.devSubmitted,
                        com.tacz.guns.client.model.functional.TextShowRender.devLastText);
            }
            // 枪焰粒子只活 0.02 秒（一帧）：入队与截图必须发生在**同一 tick**，晚一帧就扑空。
            if (stageTicks == 26 || stageTicks == 31 || stageTicks == 36) {
                com.tacz.guns.client.particle.MuzzleParticleManager.onShoot(minecraft.player.getMainHandItem());
                pendingShot = Boolean.getBoolean("tacz.dev.fpSmokeOnly")
                        ? "m77-1-smoke-on" : "m76-1-fp-flash-on";
                GunMod.LOGGER.info("[M76] requesting FP-flash screenshot (on) @{}", stageTicks);
            } else if (stageTicks == 45) {
                GunMod.LOGGER.info("[M76] FP particles on: {}",
                        com.tacz.guns.client.particle.MuzzleParticleManager.devParticleStats());
                stage = 60;
                stageTicks = 0;
            }
        } else if (stage == 60) {
            // M76 对照：同一机位、同一入队脚本，只把第一人称粒子层整体关掉。
            if (stageTicks == 1) {
                System.setProperty("tacz.dev.noFpParticles", "true");
                System.setProperty("tacz.dev.noTextShow", "true");
                if (Boolean.getBoolean("tacz.dev.ammoBoxModels")) placeAmmoBoxes(minecraft, false);
                if (Boolean.getBoolean("tacz.dev.pegboardTint")) placePegboard(minecraft, false);
                if (Boolean.getBoolean("tacz.dev.fpSmokeOnly")) {
                    System.setProperty("tacz.dev.fpFlashScale", "0");
                    System.setProperty("tacz.dev.fpSmokeScale", "8");
                } else {
                    System.setProperty("tacz.dev.fpFlashScale", System.getProperty("tacz.dev.probeFlashScale", "12"));
                }
                minecraft.player.setXRot(0.0F);
                minecraft.player.setYRot(180.0F);
                com.tacz.guns.client.particle.MuzzleParticleManager.resetParticles();
                com.tacz.guns.client.event.FirstPersonParticleTicker.devTicks = 0;
                GunMod.LOGGER.info("[M76] FP particles OFF, static camera");
            }
            if (stageTicks == 20) {
                pendingShot = Boolean.getBoolean("tacz.dev.ammoBoxModels") ? "m83-ammo-off"
                        : Boolean.getBoolean("tacz.dev.pegboardTint") ? "m82-tint-off" : "m80-text-off";
                GunMod.LOGGER.info("[M80] requesting text-off screenshot");
            }
            if (stageTicks == 26 || stageTicks == 31 || stageTicks == 36) {
                com.tacz.guns.client.particle.MuzzleParticleManager.onShoot(minecraft.player.getMainHandItem());
                pendingShot = Boolean.getBoolean("tacz.dev.fpSmokeOnly")
                        ? "m77-2-smoke-off" : "m76-2-fp-flash-off";
                GunMod.LOGGER.info("[M76] requesting FP-flash screenshot (off) @{}", stageTicks);
            } else if (stageTicks == 45) {
                GunMod.LOGGER.info("[M76] FP particles off: {}",
                        com.tacz.guns.client.particle.MuzzleParticleManager.devParticleStats());
                System.clearProperty("tacz.dev.noFpParticles");
                System.clearProperty("tacz.dev.noTextShow");
                System.clearProperty("tacz.dev.fpFlashScale");
                System.clearProperty("tacz.dev.fpSmokeScale");
                stage = 6;
                stageTicks = 0;
            }
        } else if (stage == 6) {
            // M73 同一次运行的因果对照：只把标志位复位时序切回迁移前的「提交末尾复位」，
            // 其余（同一把枪、同一机位、同一连发脚本）全部不变。
            if (stageTicks == 1) {
                System.setProperty("tacz.dev.legacyFpFlags", "true");
                ShellRender.devResetCounters();
                MuzzleFlashRender.devResetCounters();
                ShootKey.shootControllerTick(true);
                GunMod.LOGGER.info("[M73] legacy flags on, holding fire for a burst");
            } else if (stageTicks == 3) {
                pendingShot = "m73-3-fire-legacy";
                GunMod.LOGGER.info("[M73] requesting legacy-flag fire screenshot #1");
            } else if (stageTicks == 10) {
                pendingShot = "m73-4-fire-legacy";
                GunMod.LOGGER.info("[M73] requesting legacy-flag fire screenshot #2");
            } else if (stageTicks == 16) {
                ShootKey.shootControllerTick(false);
            } else if (stageTicks == 20) {
                GunMod.LOGGER.info("[M73] legacy burst: {}", ShellRender.devStats());
                GunMod.LOGGER.info("[M73] legacy burst: {}", MuzzleFlashRender.devStats());
                System.clearProperty("tacz.dev.legacyFpFlags");
            } else if (stageTicks >= 26) {
                GunMod.LOGGER.info("[M65] fire sequence finished");
                // M67: dev 无人值守冒烟走正常关服路径（Minecraft#stop 只置 running=false，
                // 主循环下一轮收尾并保存世界），Gradle 以 BUILD SUCCESSFUL 结束。
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    GunMod.LOGGER.info("[M67] auto-exit after screenshot sequence");
                    minecraft.stop();
                }
            }
        }
    }

    /**
     * M66 dev：区分「相机类型被切成第三人称」与「相机位置被挪走」。
     * 前者只能由 {@code Options#setCameraType} 造成，后者说明是别的东西在改相机姿态。
     */
    private static void probe(Minecraft minecraft, String label) {
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.gameRenderer == null) {
            return;
        }
        GunMod.LOGGER.info("[M66] probe {}: cameraType={}, cameraEntity={}, camPos={}, eyePos={}",
                label, minecraft.options.getCameraType(), minecraft.getCameraEntity(),
                minecraft.gameRenderer.mainCamera().position(), player.getEyePosition());
        if ("ads".equals(label)) {
            IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(player);
            GunMod.LOGGER.info("[M67] ads state: isAim={}, aimingProgress={}",
                    operator.isAim(), operator.getClientAimingProgress(0.0f));
        }
    }

    /** 截图必须等一帧画完：{@code RenderFrameEvent.Post} 时主渲染目标仍有效。 */
    @SubscribeEvent
    public static void onFramePost(RenderFrameEvent.Post event) {
        if (!ENABLED) {
            return;
        }
        // M152：逐帧连拍优先。枪口火光只活几十毫秒，靠 tick 级 pendingShot 抓不到
        // 起始帧与熄火帧，也就无法判断「火光是不是比子弹晚」。
        if (frameBurstLeft > 0 && frameBurstTag != null) {
            String name = frameBurstTag + frameBurstIndex;
            frameBurstIndex++;
            frameBurstLeft--;
            grabFrame(name);
            return;
        }
        if (pendingShot == null) {
            return;
        }
        String name = pendingShot;
        pendingShot = null;
        grabFrame(name);
    }

    /** M152 dev：连拍启动。frames 指渲染帧数（60fps 下 24 帧 ≈ 0.4s）。 */
    public static void startFrameBurst(String tag, int frames) {
        frameBurstTag = tag;
        frameBurstIndex = 0;
        frameBurstLeft = frames;
    }

    private static void grabFrame(String name) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameRenderer == null) {
            return;
        }
        try {
            // 26.3: grab(File dir, String name, ...) 的 dir 必须是 gameDirectory，
            // 内部会再拼 "screenshots"；name 非 null 时直接作为文件名（需自带 .png）。
            // 传 screenshots 目录或目标文件都会被再拼一层（M65a 实测踩过）。
            File out = new File(new File(minecraft.gameDirectory, Screenshot.SCREENSHOT_DIR), name + ".png");
            Screenshot.grab(minecraft.gameDirectory, name + ".png",
                    minecraft.gameRenderer.mainRenderTarget(), 1, component ->
                            GunMod.LOGGER.info("[M65] screenshot saved: {} ({})", out.getName(), component.getString()));
        } catch (Throwable t) {
            GunMod.LOGGER.error("[M65] screenshot failed", t);
        }
    }

    /**
     * M149 dev：在一个进程里把手部 FOV 从 70 逐级压到 30，每级停 24 tick 等二阶平滑器收敛后截一张。
     * 场景（位置/朝向/时间/背景）全程不变，于是这组图可以直接反解「1.20.1 那一帧等价于多少 FOV」。
     */
    private static void tickFovSweep(Minecraft minecraft) {
        if (minecraft.player == null) {
            return;
        }
        // 机位钉死：悬空 + 抬头 70°，整屏只剩天空。枪体是深色，衬在均匀亮天空上才能用
        // 单一亮度阈值切出来（隧道/地形的暗部会把阈值分割彻底搞坏，M148 已踩过）。
        LocalPlayer sweepPlayer = minecraft.player;
        if (stageTicks == 1) {
            sweepPlayer.setNoGravity(true);
            sweepPlayer.setYRot(0.0F);
            sweepPlayer.setXRot(-70.0F);
            sweepPlayer.setPos(sweepPlayer.getX(), 120.0D, sweepPlayer.getZ());
            // 注意：不要用 Hud#toggle 关 HUD —— 26.3 把第一人称手部也门控在 isHudHidden 上，
            // 一关 HUD 连枪和手臂一起消失（M149 实测）。HUD 区域改在量测时按窗口裁掉。
        }
        sweepPlayer.setDeltaMovement(0.0D, 0.0D, 0.0D);
        sweepPlayer.setPos(sweepPlayer.getX(), 120.0D, sweepPlayer.getZ());
        int elapsed = stageTicks - HIP_SETTLE_TICKS;
        if (elapsed < 0) {
            return;
        }
        int step = elapsed / DEV_FOV_STEP_TICKS;
        int phase = elapsed % DEV_FOV_STEP_TICKS;
        if (step >= DEV_FOV_SWEEP.length) {
            System.clearProperty("tacz.dev.modelFov");
            GunMod.LOGGER.info("[M149] fov sweep finished");
            if (Boolean.getBoolean("tacz.dev.autoExit")) {
                minecraft.stop();
            }
            return;
        }
        int fov = DEV_FOV_SWEEP[step];
        if (phase == 1) {
            System.setProperty("tacz.dev.modelFov", Integer.toString(fov));
        } else if (phase == DEV_FOV_STEP_TICKS - 8) {
            GunMod.LOGGER.info("[M149] capture fov={} smoothed={}", fov,
                    CameraSetupEvent.ITEM_MODEL_FOV_DYNAMICS.get());
            pendingShot = "m149-fov-" + fov;
        } else if (phase == DEV_FOV_STEP_TICKS - 5) {
            // 紧接着拍同一帧的无枪背景板：枪体轮廓 = 有枪帧 - 背景板。
            System.setProperty("tacz.dev.hideGun", "true");
        } else if (phase == DEV_FOV_STEP_TICKS - 3) {
            pendingShot = "m149-plate-" + fov;
        } else if (phase == DEV_FOV_STEP_TICKS - 1) {
            System.clearProperty("tacz.dev.hideGun");
        }
    }

    /**
     * M152 dev：开火瞬间的逐帧连拍。
     *
     * <p>要回答两个只能靠帧序列回答的问题：
     * <ul>
     *   <li><b>枪口火光是不是比子弹晚</b>：火光只活几十毫秒，tick 级截图（50ms 一格）
     *       只能证明「这一格有/没有」，无法判断起始帧；这里按<b>渲染帧</b>连拍，
     *       起拍点就在按下开火的同一 tick，于是「第几帧出现火光」可以直接读出来。</li>
     *   <li><b>弹壳往哪一侧飞</b>：弹壳初速 5 格/秒、寿命 1 秒，连拍覆盖前 0.4 秒，
     *       足够看清它在屏幕上相对枪身往左还是往右，以及出膛口的位置。</li>
     * </ul>
     *
     * <p>机位沿用进入本阶段时的姿态（本探针不动相机），只按住开火。
     */
    private static void tickFireProbe(Minecraft minecraft) {
        if (minecraft.player == null) {
            return;
        }
        if (stageTicks == 1) {
            equip(minecraft, FireMode.AUTO);
            ShellRender.devResetCounters();
            MuzzleFlashRender.devResetCounters();
            GunMod.LOGGER.info("[M152] fire probe armed, fps={}", minecraft.getFps());
        } else if (stageTicks == 24) {
            // 先等拔枪动画走完（M152 实测第 6 帧枪还在拔，弹药 060 未变），否则连拍
            // 拍到的是抬枪过程，既看不到火光也看不到弹壳。
            ShootKey.shootControllerTick(true);
            startFrameBurst("m152-fp-", 24);
            GunMod.LOGGER.info("[M152] held fire + 24-frame burst started");
        } else if (stageTicks >= 24 && stageTicks <= 52) {
            ShootKey.shootControllerTick(true);
        } else if (stageTicks == 56) {
            ShootKey.shootControllerTick(false);
            GunMod.LOGGER.info("[M152] shell: {}", ShellRender.devStats());
            GunMod.LOGGER.info("[M152] flash quad: {}", MuzzleFlashRender.devStats());
            GunMod.LOGGER.info("[M152] particles: {}",
                    com.tacz.guns.client.particle.MuzzleParticleManager.devParticleStats());
            if (Boolean.getBoolean("tacz.dev.autoExit")) {
                GunMod.LOGGER.info("[M152] auto-exit");
                minecraft.stop();
            }
            stage = 92;
        }
    }

    /**
     * M150 dev：俯仰阶梯。同一个进程、同一个机位，把 pitch 从 0 逐档压到 -60，
     * 每档出一张「有枪帧」和一张同 tick 的「无枪背景板」（{@code tacz.dev.hideGun}）。
     *
     * <p>用途是把 M149 的 IoU 0.37 拆成两个可加的分量：
     * <ul>
     *   <li>若各档差异都是同一个平移（斜率 ≈ 0），差异来自进入渲染时的基准矩阵
     *       —— 即 1.20.1 {@code ItemInHandRenderer} 的 {@code translate(±0.56, -1.12, -0.72)}
     *       与端口 {@code applyVanillaItemArmTransform} 的差别；</li>
     *   <li>若差异随 pitch 单调增大，差异来自 {@code renderFirstPerson} 里那组随视角走的项。</li>
     * </ul>
     *
     * <p>高度固定在 Y=120：pitch=0 时下半屏是远景地形，差分仍能拿到干净轮廓；
     * 同时避免站在洞里被墙面暗部污染阈值（M148 踩过）。
     */
    private static void tickPoseLadder(Minecraft minecraft) {
        if (minecraft.player == null) {
            return;
        }
        LocalPlayer ladderPlayer = minecraft.player;
        if (stageTicks == 1) {
            ladderPlayer.setNoGravity(true);
            ladderPlayer.setYRot(0.0F);
            ladderPlayer.setXRot(DEV_POSE_PITCH[0]);
            GunMod.LOGGER.info("[M150] pose ladder arm=({},{},{}) pitch={}",
                    System.getProperty("tacz.dev.armX", "0"),
                    System.getProperty("tacz.dev.armY", "0"),
                    System.getProperty("tacz.dev.armZ", "-0.72"),
                    java.util.Arrays.toString(DEV_POSE_PITCH));
        }
        ladderPlayer.setDeltaMovement(0.0D, 0.0D, 0.0D);
        ladderPlayer.setPos(ladderPlayer.getX(), 120.0D, ladderPlayer.getZ());
        int elapsed = stageTicks - HIP_SETTLE_TICKS;
        if (elapsed < 0) {
            return;
        }
        int step = elapsed / DEV_POSE_STEP_TICKS;
        int phase = elapsed % DEV_POSE_STEP_TICKS;
        if (step >= DEV_POSE_PITCH.length) {
            GunMod.LOGGER.info("[M150] pose ladder finished");
            System.clearProperty("tacz.dev.hideGun");
            if (Boolean.getBoolean("tacz.dev.autoExit")) {
                minecraft.stop();
            }
            return;
        }
        int pitch = (int) DEV_POSE_PITCH[step];
        ladderPlayer.setXRot((float) pitch);
        String tag = "m150-p" + Math.abs(pitch);
        if (phase == 8) {
            GunMod.LOGGER.info("[M150] capture pitch={} yaw={}", pitch, ladderPlayer.getYRot());
            pendingShot = tag;
        } else if (phase == 11) {
            System.setProperty("tacz.dev.hideGun", "true");
        } else if (phase == 14) {
            pendingShot = tag + "-plate";
        } else if (phase == 16) {
            System.clearProperty("tacz.dev.hideGun");
        }
    }

    /** M157 dev：当前开镜进度，供退场连拍判断何时取下一张。 */
    private static float exitProbeProgress() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player == null ? 0.0F
                : IClientPlayerGunOperator.fromLocalPlayer(mc.player).getClientAimingProgress(1.0F);
    }

    private static boolean exitProbeAiming() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && IClientPlayerGunOperator.fromLocalPlayer(mc.player).isAim();
    }

    private static void aim(Minecraft minecraft, boolean aiming) {        if (!(minecraft.player instanceof LocalPlayer localPlayer)) {            return;
        }
        try {
            IClientPlayerGunOperator operator = IClientPlayerGunOperator.fromLocalPlayer(localPlayer);
            LocalPlayerDataHolder data = operator.getDataHolder();
            // M67: 26.3 下 aim(true) 之后 isAim() 仍为 false，用状态锁字段定位是哪一层挡住。
            GunMod.LOGGER.info("[M67] aim diag before({}): isAim={}, stateLock={}, timedLock={}, "
                            + "reloadStarting={}, bolting={}, drawTs={}",
                    aiming, operator.isAim(), data.clientStateLock, data.isTimedStateLocked(),
                    data.clientReloadStarting, data.isBolting, data.clientDrawTimestamp);
            // M68 根因：HOLD_TO_AIM 默认 true，AimKey#onAimHoldingPreInput 每个
            // ClientTickEvent.Post 都把「右键没按住」同步成 aim(false)。dev 脚本只调
            // aim(true) 必然在下一 tick 被覆盖（调用栈实锤见 out/real-ads-restore-M68.md）。
            // controllerAimDown 是 AimKey 为手柄预留的按住输入，设置后走的是完整真实路径，
            // 不需要放宽任何产品逻辑，也不需要 forceLens 这类渲染层兜底。
            AimKey.setControllerAimDown(aiming);
            operator.aim(aiming);
            GunMod.LOGGER.info("[M67] aim diag after({}): isAim={}, progress={}",
                    aiming, operator.isAim(), operator.getClientAimingProgress(0.0f));
            GunMod.LOGGER.info("[M65] aim({}) sent", aiming);
        } catch (Throwable t) {
            GunMod.LOGGER.error("[M65] aim({}) failed", aiming, t);
        }
    }

    /** M83 dev：在热栏放铁/金/钻/创造/染色弹药箱，验证 range_dispatch + tint。 */
    private static void placeAmmoBoxes(Minecraft minecraft, boolean populated) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
            if (player == null) return;
            int base = (player.getInventory().getSelectedSlot() + 1) % 9;
            for (int i = 0; i < 5; i++) {
                ItemStack box = populated
                        ? new ItemStack(com.tacz.guns.init.ModItems.AMMO_BOX.get())
                        : ItemStack.EMPTY;
                if (populated) {
                    com.tacz.guns.api.item.IAmmoBox api = box.getItem() instanceof com.tacz.guns.api.item.IAmmoBox boxApi ? boxApi : null;
                    if (api != null) {
                        if (i == 1 || i == 2) {
                            api.setAmmoId(box, net.minecraft.resources.Identifier.fromNamespaceAndPath("tacz", "probe_ammo"));
                            api.setAmmoCount(box, 30);
                        }
                        if (i == 1) box = api.setAmmoLevel(box, 1);
                        if (i == 2) box = api.setAmmoLevel(box, 2);
                        if (i == 3) box = api.setCreative(box, true);
                        if (i == 4) {
                            box.set(net.minecraft.core.component.DataComponents.DYED_COLOR,
                                    new net.minecraft.world.item.component.DyedItemColor(0xFF20D0A0));
                        }
                    }
                }
                player.getInventory().setItem((base + i) % 9, box);
            }
            player.inventoryMenu.broadcastChanges();
            GunMod.LOGGER.info("[M83] ammo box fixture populated={}", populated);
        });
    }

    /** M82 dev：在相邻热栏槽放一个染色 / 未染色挂板，验证物品图标 tint。 */
    private static void placePegboard(Minecraft minecraft, boolean dyed) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
            if (player == null) return;
            ItemStack board = new ItemStack(com.tacz.guns.init.ModItems.GUN_PEGBOARD.get());
            if (dyed) {
                com.tacz.guns.item.GunPegboardItem.setColor(board, 0xFF30D0FF);
            }
            int slot = (player.getInventory().getSelectedSlot() + 1) % 9;
            player.getInventory().setItem(slot, board);
            player.inventoryMenu.broadcastChanges();
            GunMod.LOGGER.info("[M82] pegboard in hotbar slot {}: dyed={}", slot, dyed);
        });
    }

    /**
     * M102 dev：在玩家视线前方约 5 格生成一只静止的牛（LivingEntity=热源）作为热成像载体。
     * 走服务端命令通道，不碰产品逻辑。
     */
    private static void spawnThermalFixture(Minecraft minecraft) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null || minecraft.player == null) {
            return;
        }
        net.minecraft.world.phys.Vec3 look = minecraft.player.getLookAngle();
        net.minecraft.world.phys.Vec3 eye = minecraft.player.getEyePosition();
        // 放在视线正前方 12 格：倍镜会放大，太近会让牛占满整个镜孔无法辨认轮廓。
        double x = eye.x + look.x * 12.0;
        double y = eye.y + look.y * 12.0;
        double z = eye.z + look.z * 12.0;
        String cmd = String.format(java.util.Locale.ROOT,
                "summon minecraft:cow %.2f %.2f %.2f {NoAI:1b,Invulnerable:1b,Silent:1b}", x, y, z);
        server.execute(() -> server.getCommands().performPrefixedCommand(
                server.createCommandSourceStack(), cmd));
        GunMod.LOGGER.info("[M102] thermal fixture summoned: {}", cmd);
    }

    /**
     * M103 dev：D1-2 第三人称「副手枪 / 快捷栏枪」层的可复现夹具。
     *
     * <p>副手与快捷栏展示由枪包 {@code display/guns/*.json} 的 {@code offhand_show} /
     * {@code hotbar_show} 驱动：默认包里 ak47 定义了 {@code hotbar_show["0"]}，
     * glock_17 有默认 {@code offhand_show}。因此这里刻意放三把不同的枪：
     * <ul>
     *   <li>快捷栏 0：ak47（命中 {@code hotbar_show["0"]}）</li>
     *   <li>快捷栏 1：m4a1（选中，主手）</li>
     *   <li>副手：glock_17（命中 {@code offhand_show}）</li>
     * </ul>
     * 背面 / 正面各拍一张，肉眼即可判断「贴身上的枪」是否真的画出来了。
     */
    private static void tickOffhandLayer(Minecraft minecraft) {
        if (minecraft.player == null) {
            return;
        }
        switch (stageTicks) {
            case 1 -> {
                IntegratedServer server = minecraft.getSingleplayerServer();
                if (server != null) {
                    server.execute(() -> {
                        ServerPlayer player = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (player == null) {
                            return;
                        }
                        HolderLookup.Provider provider = server.registryAccess();
                        player.getInventory().setItem(0, buildGun(provider, "ak47"));
                        player.getInventory().setItem(1, buildGun(provider, "m4a1"));
                        player.getInventory().setSelectedSlot(1);
                        player.setItemInHand(InteractionHand.OFF_HAND, buildGun(provider, "glock_17"));
                        player.inventoryMenu.broadcastChanges();
                        GunMod.LOGGER.info("[M103] fixture stacks: slot0={}, main={}, offhand={}",
                                player.getInventory().getItem(0), player.getMainHandItem(), player.getOffhandItem());
                    });
                }
                minecraft.player.setYRot(180.0F);
                minecraft.player.setXRot(0.0F);
                minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                GunMod.LOGGER.info("[M103] camera -> THIRD_PERSON_BACK");
            }
            case 8 -> {
                pendingShot = "m103-offhand-back";
                GunMod.LOGGER.info("[M103] requesting third-person back screenshot");
            }
            case 10 -> minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            case 12 -> pendingShot = "m103-offhand-front";
            case 14 -> minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            case 22 -> {
                GunMod.LOGGER.info("[M103] offhand layer: calls={}, offhandDrawn={}, hotbarDrawn={}",
                        HumanoidOffhandRender.devLayerCalls,
                        HumanoidOffhandRender.devOffhandDrawn,
                        HumanoidOffhandRender.devHotbarDrawn);
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    GunMod.LOGGER.info("[M103] auto-exit after offhand-layer screenshots");
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /**
     * M103 dev：D1-3 收枪 keep 的可复现夹具。
     *
     * <p>ak47 的 {@code put_away_time = 0.57s}（约 11 tick）。脚本在第 6 tick 把选中槽切到空的
     * 第 2 格，随后 7/9/11/13 连拍：旧枪应当从「正常持枪」逐步过渡到「收起」，而不是立刻消失；
     * 第 20 tick 必须已经是空手。
     */
    private static void tickKeepProbe(Minecraft minecraft) {
        if (minecraft.player == null) {
            return;
        }
        LocalPlayer player = minecraft.player;
        switch (stageTicks) {
            case 1 -> {
                // 探针不依赖「有空槽」：服务端把第 8 格换成木棍，切过去即触发非枪物品的切出路径。
                IntegratedServer server = minecraft.getSingleplayerServer();
                if (server != null) {
                    server.execute(() -> {
                        ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (sp != null) {
                            sp.getInventory().setItem(8, new ItemStack(net.minecraft.world.item.Items.STICK));
                            sp.inventoryMenu.broadcastChanges();
                        }
                    });
                }
                keepEmptySlot = 8;
                player.setYRot(180.0F);
                player.setXRot(0.0F);
                minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                GunMod.LOGGER.info("[M103] keep probe armed: selected={}, targetSlot={}, hand={}",
                        player.getInventory().getSelectedSlot(), keepEmptySlot, player.getMainHandItem());
            }
            case 5 -> pendingShot = "m103-keep-before";
            case 6 -> {
                player.getInventory().setSelectedSlot(keepEmptySlot);
                GunMod.LOGGER.info("[M103] switched to slot {} (stick)", keepEmptySlot);
            }
            case 7, 9, 11, 13 -> {
                AnimateGeoItemRenderer<?, ?> renderer = currentGunRenderer();
                GunMod.LOGGER.info("[M103] keep tick {}: deferred={}, window={}",
                        stageTicks,
                        renderer != null && renderer.isDeferredExiting(),
                        com.tacz.guns.client.renderer.item.KeptGunRender.isActive());
                pendingShot = "m103-keep-" + stageTicks;
            }
            case 20 -> {
                pendingShot = "m103-keep-after";
                GunMod.LOGGER.info("[M103] keep after: window={}, hand={}",
                        com.tacz.guns.client.renderer.item.KeptGunRender.isActive(),
                        player.getMainHandItem());
            }
            case 28 -> {
                GunMod.LOGGER.info("[M103] keep probe finished");
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /**
     * M113 dev：云/stencil A/B 探针。固定机位、固定俯仰角，拍两张：
     * 一张贴地看远处（地形应遮挡地平线附近的云），一张抬头看天。
     * 配合 {@code -Dtacz.dev.noStencil=true} 跑第二轮，对比云是否穿帮。
     */
    private static void tickCloudProbe(Minecraft minecraft) {
        if (minecraft.player == null) {
            return;
        }
        if (stageTicks == 1) {
            // 强制晴天：阴雨天的云铺满整片天空，无法判断云与地形的遮挡边界。
            // 26.3 起天气状态在服务端 WeatherData SavedData 里，客户端只读。
            var server = minecraft.getSingleplayerServer();
            if (server != null && minecraft.player != null) {
                var serverLevel = server.getLevel(minecraft.player.level().dimension());
                if (serverLevel != null) {
                    var weather = serverLevel.getWeatherData();
                    weather.setRaining(false);
                    weather.setThundering(false);
                    weather.setClearWeatherTime(999999);
                }
            }
            minecraft.player.setXRot(-8.0F);  // 略抬头：地平线 + 远山 + 高空云同框
            minecraft.player.setYRot(180.0F);
            GunMod.LOGGER.info("[M113] cloud probe: stencil={}, clear weather, horizon camera set",
                    Boolean.getBoolean("tacz.dev.noStencil") ? "OFF" : "ON");
        }
        switch (stageTicks) {
            case 60 -> pendingShot = Boolean.getBoolean("tacz.dev.noStencil")
                    ? "m113-cloud-low-nostencil" : "m113-cloud-low-stencil";
            case 75 -> minecraft.player.setXRot(-40.0F);  // 抬头看天
            case 110 -> pendingShot = Boolean.getBoolean("tacz.dev.noStencil")
                    ? "m113-cloud-sky-nostencil" : "m113-cloud-sky-stencil";
            case 130 -> {
                GunMod.LOGGER.info("[M113] cloud probe finished");
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /**
     * M104 dev：工作台 3D 预览夹具。
     *
     * <p>默认枪包<b>没有任何 {@code gun_smith_table} 配方</b>，{@code selectedRecipe} 恒为 null，
     * 正常路径根本走不到预览分支。所以这里直接开一个客户端侧的工作台界面，并用
     * {@code GunSmithTableScreen.setDevPreviewStack} 指定预览物品；配方/背包数据不参与，
     * 只验证「预览框里是不是一把会转的 3D 枪」。
     *
     * <p>8 秒一圈 ⇒ 45°/秒，所以第 25 tick（≈1.25s，56°）与第 45 tick（≈2.25s，101°）
     * 两张图的枪口朝向应有明显差异；若两张完全一致，说明 PiP 纹理被缓存住了。
     */
    private static void tickWorkbenchPreview(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            return;
        }
        if (!previewPrepared) {
            // 这个世界存了一批掠夺者，进世界一两秒就能把角色打死；一旦死亡，
            // Minecraft#tick 每帧都会把 DeathScreen 顶回屏幕上（M89 的标定截图也栽在这）。
            if (player.isDeadOrDying()) {
                if (stageTicks % 5 == 1) {
                    player.respawn();
                    GunMod.LOGGER.info("[M104] player is dead, requesting respawn (tick {})", stageTicks);
                }
                return;
            }
            previewPrepared = true;
            IntegratedServer server = minecraft.getSingleplayerServer();
            if (server != null) {
                server.execute(() -> {
                    server.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL, true);
                    ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                    if (sp != null) {
                        boolean creative = sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                        sp.setHealth(sp.getMaxHealth());
                        GunMod.LOGGER.info("[M104] prepare: creative={}, difficulty=peaceful", creative);
                    }
                });
            }
            return;
        }
        if (!previewOpened) {
            previewOpened = true;
            ItemStack gun = buildGun(minecraft.level.registryAccess(), "ak47");
            GunSmithTableScreen.setDevPreviewStack(gun);
            // M115：空手对照 —— 清掉主手，验证「无明细」是否只是手持筛选。
            if (Boolean.getBoolean("tacz.dev.emptyHand")) {
                player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                GunMod.LOGGER.info("[M115] main hand cleared for empty-hand workbench control");
            }
            // 默认枪包没有 gun_smith_table 配方，正常路径走不到预览分支，这里直接开界面。
            GunSmithTableMenu menu = new GunSmithTableMenu(0, player.getInventory(),
                    Identifier.fromNamespaceAndPath("tacz", "gun_smith_table"));
            minecraft.gui.setScreen(new GunSmithTableScreen(menu, player.getInventory(),
                    Component.translatable("block.tacz.gun_smith_table")));
            GunMod.LOGGER.info("[M104] preview screen opened, stack={}", gun);
            return;
        }
        if (player.isDeadOrDying()) {
            return;
        }
        switch (stageTicks) {
            case 25 -> pendingShot = "m104-preview-yaw0";
            case 45 -> pendingShot = "m104-preview-yaw90";
            case 70 -> {
                minecraft.gui.setScreen(null);
                GunSmithTableScreen.setDevPreviewStack(null);
                GunMod.LOGGER.info("[M104] preview screen closed");
            }
            case 78 -> {
                GunMod.LOGGER.info("[M104] preview fixture finished");
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /**
     * M106 dev：进度界面夹具。
     *
     * <p>26.3 的 Advancement 是注册表元素，目录只认单数 {@code data/<ns>/advancement/**}；
     * 枪包的 23 个进度原来放在复数目录里，客户端「进度」界面里根本看不到 tacz 页签。
     * 这里做三件事：把 tacz 全部进度授给本地玩家（让整棵树都可见）、把页签切到
     * {@code tacz:root}、截图 —— 图标用的是 {@code custom_data} 组件，物化失败会直接显示空图标。</p>
     */
    private static void tickAdvancementScreen(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null || minecraft.getConnection() == null) {
            return;
        }
        if (!advPrepared) {
            if (player.isDeadOrDying()) {
                if (stageTicks % 5 == 1) {
                    player.respawn();
                    GunMod.LOGGER.info("[M106] player is dead, requesting respawn (tick {})", stageTicks);
                }
                return;
            }
            advPrepared = true;
            IntegratedServer server = minecraft.getSingleplayerServer();
            if (server != null) {
                server.execute(() -> {
                    server.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL, true);
                    var source = server.createCommandSourceStack();
                    for (String id : TACZ_ADVANCEMENTS) {
                        // 26.3 的 performPrefixedCommand 不返回执行结果，逐条发出去即可；
                        // 是否真的授到由下面的客户端 progress() 计数验证。
                        server.getCommands().performPrefixedCommand(source,
                                "advancement grant @a only tacz:" + id);
                    }
                    GunMod.LOGGER.info("[M106] requested {} tacz advancement grant(s)", TACZ_ADVANCEMENTS.length);
                });
            }
            return;
        }
        if (!advOpened) {
            advOpened = true;
            var advancements = minecraft.getConnection().getAdvancements();
            int tacz = 0;
            for (var holder : advancements.progress().keySet()) {
                if (holder.id().toString().startsWith("tacz:")) {
                    tacz++;
                }
            }
            var root = advancements.get(Identifier.fromNamespaceAndPath("tacz", "root"));
            GunMod.LOGGER.info("[M106] client advancements: known={} tacz={} taczRoot={}",
                    advancements.progress().size(), tacz, root != null);
            if (root == null) {
                GunMod.LOGGER.warn("[M106] tacz:root 没同步到客户端，进度页签不会有内容");
            }
            // 页签选择存在 ClientAdvancements 上。开屏前设一次只是记到字段里；界面
            // init() 里 setListener 时 tabs 还没建好，会被回落成第一个原版页签，
            // 所以开屏后必须再设一次 —— 这时 listener 已挂，才会真正切过去。
            advancements.setSelectedTab(root, false);
            minecraft.gui.setScreen(new AdvancementsScreen(advancements));
            advancements.setSelectedTab(root, false);
            int roots = 0;
            for (var node : advancements.tree().roots()) {
                roots++;
            }
            GunMod.LOGGER.info("[M106] advancements screen opened: tabs(roots)={} selected={}",
                    roots, root == null ? "<null>" : root.id());
            return;
        }
        if (player.isDeadOrDying()) {
            return;
        }
        switch (stageTicks) {
            case 30 -> pendingShot = "m106-advancements-tacz";
            case 45 -> {
                minecraft.gui.setScreen(null);
                GunMod.LOGGER.info("[M106] advancements screen closed");
            }
            case 55 -> {
                GunMod.LOGGER.info("[M106] advancement fixture finished");
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /** 枪包默认进度全集（与 data/tacz/advancement 下 23 个文件一一对应）。 */
    private static final String[] TACZ_ADVANCEMENTS = {
            "root", "gun_smith_table", "ammo_workbench", "attachment_workbench",
            "craft_first_gun", "craft_first_attachment", "times_changed",
            "ammo_reserve", "bigger_ammo_reserve", "arms_exhibition",
            "display_case_place_gun", "faith_into_chamber", "pegboard_place_gun",
            "range_time", "target_hit", "full_assault", "gunship",
            "wings_of_theve", "dodge_this", "invisible", "hunt_showdown",
            "sniper_showdown", "timeless_zero"
    };

    /**
     * M117 dev：Z 键改装界面（{@code GunRefitScreen}）+ 开火后画面滚转的联合探针。
     *
     * <p>要回答四个问题，全部靠日志而不是肉眼：
     * <ol>
     *   <li>{@code cameraAnimationObject.rotationQuaternion} 的模长是否随开火持续增长
     *       —— 若增长，说明「开火后画面越来越斜」是四元数累积（ blends 走 compose 语义、
     *       而 1.20.1 里每帧由 {@code BeforeRenderHandEvent} 消费后清零，26.3 该事件
     *       <b>从未被投送</b>，清理点因此永久缺失）。</li>
     *   <li>第一人称 {@code renderFirstPerson} 每帧调用几次 —— 2 次即「同一把枪画两遍」，
     *       对应用户截图里第一人称枪模重影 / 第三人称「多一块贴图」。</li>
     *   <li>开关改装界面前后 {@code RefitTransform} 的插值状态，以及关闭后枪体是否还在提交
     *       —— 对应用户「配置完枪模型和贴图都不见了但还能射击」。</li>
     *   <li>每帧 {@code openProgress / transformProgress} 是否真的回落到 0。</li>
     * </ol>
     */
    private static void tickRefitProbe(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null || minecraft.level == null) {
            return;
        }
        switch (stageTicks) {
            case 1 -> {
                IntegratedServer server = minecraft.getSingleplayerServer();
                if (server != null) {
                    server.execute(() -> {
                        server.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL, true);
                        ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (sp != null) {
                            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                            sp.setHealth(sp.getMaxHealth());
                        }
                    });
                }
                minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                player.setYRot(180.0F);
                player.setXRot(0.0F);
                System.setProperty("tacz.dev.inputDiag", "true");
                GunItemRendererWrapper.devFpCallsLastFrame = 0;
                GunMod.LOGGER.info("[M117] refit probe armed, handCamAnim={}",
                        !Boolean.getBoolean("tacz.dev.noHandCamAnim"));
            }
            case 2 -> resetCameraAnim(player);
            case 8 -> logRefitState(minecraft, "baseline");
            case 10 -> pendingShot = "m117-1-hip";
            case 14 -> logRefitState(minecraft, "hip");
            // 开火：40 tick 连发。若相机四元数累积，这段时间里 roll 会一路变大。
            // 第一段用 -PtaczNoHandCamAnim=true 跑（关闭 M117 修复），作为反证组。
            case 20 -> {
                com.tacz.guns.client.input.ShootKey.shootControllerTick(true);
                GunMod.LOGGER.info("[M117] fire burst start (handCamAnim={})",
                        !Boolean.getBoolean("tacz.dev.noHandCamAnim"));
            }
            case 21, 22, 23, 24, 25, 26, 27, 28, 29,
                 31, 32, 33, 34, 35, 36, 37, 38, 39,
                 41, 42, 43, 44,
                 46, 47, 48, 49, 50, 51, 52, 53, 54, 55, 56, 57, 58, 59 ->
                    com.tacz.guns.client.input.ShootKey.shootControllerTick(true);
            case 30, 45 -> logRefitState(minecraft, "firing+" + (stageTicks - 20) + "t");
            case 60 -> {
                com.tacz.guns.client.input.ShootKey.shootControllerTick(false);
                GunMod.LOGGER.info("[M117] fire burst stop");
                logRefitState(minecraft, "fire-stop");
            }
            case 62 -> pendingShot = "m117-2-after-fire";
            // 反证组拍完后，运行时打开修复，复跑同一段连发，确认滚转被吃回去。
            case 66 -> {
                System.clearProperty("tacz.dev.noHandCamAnim");
                resetCameraAnim(player);
                GunMod.LOGGER.info("[M117] handCamAnim re-enabled at runtime, quat cleared");
            }
            case 70 -> com.tacz.guns.client.input.ShootKey.shootControllerTick(true);
            case 71, 72, 73, 74, 75, 76, 77, 78, 79, 80, 81, 82, 83, 84, 85, 86, 87, 88, 89, 90,
                 91, 92, 93, 94, 95, 96, 97, 98, 99 -> com.tacz.guns.client.input.ShootKey.shootControllerTick(true);
            case 100 -> {
                com.tacz.guns.client.input.ShootKey.shootControllerTick(false);
                logRefitState(minecraft, "fire-stop-fixed");
            }
            case 105 -> pendingShot = "m117-3-after-fire-fixed";
            // 改装界面：重置模型提交/绘制计数，20 tick 后按帧数归一，判定是
            // 「提交两次」（模型被画两遍）还是「提交一次、绘制两次」（通道重复）。
            case 115 -> {
                com.tacz.guns.client.model.bedrock.BedrockRenderContext.devSubmitCalls = 0;
                com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawCallbacks = 0;
                com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawFirstPerson = 0;
                com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawThirdPerson = 0;
                devProbeFrames = 0;
                minecraft.gui.setScreen(new com.tacz.guns.client.gui.GunRefitScreen());
                GunMod.LOGGER.info("[M117] refit screen opened (screen={})",
                        minecraft.gui.screen() == null ? "null" : minecraft.gui.screen().getClass().getSimpleName());
            }
            case 120, 130 -> logRefitState(minecraft, "refit-open+" + (stageTicks - 115) + "t");
            case 135 -> {
                GunMod.LOGGER.info("[M117] refit 20t: frames={}, submit={}, draw={}, drawFp={}, drawTp={} "
                                + "=> per frame submit={}, draw={}",
                        devProbeFrames,
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devSubmitCalls,
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawCallbacks,
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawFirstPerson,
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawThirdPerson,
                        devProbeFrames == 0 ? -1f : (float) com.tacz.guns.client.model.bedrock.BedrockRenderContext.devSubmitCalls / devProbeFrames,
                        devProbeFrames == 0 ? -1f : (float) com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawCallbacks / devProbeFrames);
                pendingShot = "m117-4-refit-open";
            }
            case 140 -> {
                boolean changed = com.tacz.guns.client.animation.screen.RefitTransform
                        .changeRefitScreenView(com.tacz.guns.api.item.attachment.AttachmentType.MUZZLE);
                if (minecraft.gui.screen() instanceof com.tacz.guns.client.gui.GunRefitScreen screen) {
                    screen.init();
                }
                GunMod.LOGGER.info("[M117] refit view -> MUZZLE, changed={}", changed);
            }
            case 150, 160 -> logRefitState(minecraft, "refit-slot+" + (stageTicks - 140) + "t");
            case 170 -> pendingShot = "m117-5-refit-slot";
            case 175 -> {
                // 走真实关闭路径：onClose() 会补发一次 ClientMessageLaserColor。
                if (minecraft.gui.screen() instanceof com.tacz.guns.client.gui.GunRefitScreen screen) {
                    screen.onClose();
                } else {
                    minecraft.gui.setScreen(null);
                }
                GunMod.LOGGER.info("[M117] refit screen closed");
            }
            case 185, 200 -> logRefitState(minecraft, "closed+" + (stageTicks - 175) + "t");
            case 190 -> pendingShot = "m117-6-closed";
            // 第三人称：验证「多一块贴图 / 碎片」是否与手持层重复提交有关。
            case 205 -> {
                minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                com.tacz.guns.client.model.bedrock.BedrockRenderContext.devSubmitCalls = 0;
                com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawCallbacks = 0;
                devProbeFrames = 0;
                GunMod.LOGGER.info("[M117] camera -> THIRD_PERSON_BACK");
            }
            case 235 -> {
                GunMod.LOGGER.info("[M117] tp 30t: frames={}, submit={}, draw={} => per frame submit={}, draw={}",
                        devProbeFrames,
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devSubmitCalls,
                        com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawCallbacks,
                        devProbeFrames == 0 ? -1f : (float) com.tacz.guns.client.model.bedrock.BedrockRenderContext.devSubmitCalls / devProbeFrames,
                        devProbeFrames == 0 ? -1f : (float) com.tacz.guns.client.model.bedrock.BedrockRenderContext.devDrawCallbacks / devProbeFrames);
                GunMod.LOGGER.info("[M117] tp samples: {}", com.tacz.guns.client.model.bedrock.BedrockRenderContext.devSamples);
                pendingShot = "m117-7-tp-back";
            }
            case 245 -> minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            case 265 -> pendingShot = "m117-8-tp-front";
            case 275 -> {
                minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                GunMod.LOGGER.info("[M117] refit probe finished");
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /** M117：本段探针累计的渲染帧数（与 tick 数不同，用来把提交次数归一成「每帧」）。 */
    private static int devProbeFrames;

    /**
     * M118 dev：走路 / 跑步抖动对照探针。
     *
     * <p><b>要判定什么</b>：用户报告「走路或跑步时枪体鬼畜抖动」。M116 已经能从
     * {@code latest.log} 里抓到 root 骨骼偏移的单帧跳变（用户 2026-11-22 那次运行留下 50 行），
     * 但那种日志无法区分两件性质完全不同的事：
     * <ol>
     *   <li><b>正常</b>：每帧 {@code cleanAnimationTransform()} 先清零，动画再写入，
     *       最后摇摆 {@code +=} 一次 —— 偏移恒等于「本帧增量」，抖动只是行走动画本身；</li>
     *   <li><b>异常</b>：清零没生效，偏移跨帧累加 —— 偏移会远超单帧增量（|add| ≤ 0.052），
     *       这才是看得见的「鬼畜」。</li>
     * </ol>
     * 因此本探针打开 {@code tacz.dev.walkDiagDump} 逐帧打印
     * {@code before / add / after}，并用 {@code KeyMapping#setDown} 让角色真的走起来再跑起来，
     * 全程不动鼠标（视角固定，把「鼠标造成的摇摆」这一项压掉）。
     *
     * <p>判读方式：若每帧 {@code |before| ≈ 0} 且 {@code |after| == |add|}，则累加不存在，
     * 问题在动画本身；若 {@code before} 逐帧变大，则确认累加，回到 {@code cleanAnimationTransform}
     * 的调用时机上找原因。
     */
    private static void tickWalkProbe(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        switch (stageTicks) {
            case 1 -> {
                IntegratedServer server = minecraft.getSingleplayerServer();
                if (server != null) {
                    server.execute(() -> {
                        server.setDifficulty(net.minecraft.world.Difficulty.PEACEFUL, true);
                        ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (sp != null) {
                            sp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
                            sp.setHealth(sp.getMaxHealth());
                            // 前两轮实证：dev 世界（m62ingame）地形是整片山体，朝正南走会直接撞墙
                            // （walkPos 全程 0.00、速度 0），探针等于没走。这里先沿前进方向
                            // 「清空 + 铺地 + 传送」开出一条 11×4×70 的直通道，保证能真的走满 2 秒。
                            // 命令源默认在世界出生点，`~` 会算错位置，必须用玩家坐标。
                            net.minecraft.core.BlockPos bp = sp.blockPosition();
                            int x0 = bp.getX() - 5, x1 = bp.getX() + 5;
                            int y0 = bp.getY(), z0 = bp.getZ() - 8, z1 = bp.getZ() + 62;
                            String clear = String.format(java.util.Locale.ROOT,
                                    "fill %d %d %d %d %d %d minecraft:air", x0, y0, z0, x1, y0 + 3, z1);
                            String floor = String.format(java.util.Locale.ROOT,
                                    "fill %d %d %d %d %d %d minecraft:stone", x0, y0 - 1, z0, x1, y0 - 1, z1);
                            var source = server.createCommandSourceStack();
                            server.getCommands().performPrefixedCommand(source, clear);
                            server.getCommands().performPrefixedCommand(source, floor);
                            // 传送到通道起点、朝正南（+Z）：前面有 68 格空地，走/跑都不会撞墙。
                            sp.teleportTo(bp.getX() + 0.5, y0, bp.getZ() - 6.5);
                            sp.setDeltaMovement(0, 0, 0);
                            GunMod.LOGGER.info("[M118] corridor built around {}, clear={} floor={}", bp, clear, floor);
                        }
                    });
                }
                minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                // 无人值守跑客户端时窗口是失焦的：默认 pauseOnLostFocus 会把单人游戏暂停，
                // tick 一停就既不走也不跑（walkPos 冻结、sprint 恒 false）。必须关掉。
                minecraft.options.pauseOnLostFocus = false;
                player.setXRot(0.0F);
                // 朝正南走，前面 sendCommand 铺的石板足够 30 格。
                player.setYRot(0.0F);
                System.setProperty("tacz.dev.walkDiag", "true");
                System.setProperty("tacz.dev.walkDiagDump", "true");
                GunItemRendererWrapper.resetWalkDiag();
                GunMod.LOGGER.info("[M118] walk probe armed: stand still (baseline)");
            }
            // 1~20：站立基线（应当 offset ≈ 0，证明「清零 + 动画」在静止时确实是 0）。
            case 20 -> {
                GunItemRendererWrapper.resetWalkDiag();
                player.setYRot(0.0F);
                player.setXRot(0.0F);
                logWalkRate(player, "walk baseline");
                GunMod.LOGGER.info("[M118] start WALK (keyUp down, 40 ticks) at {}", player.position());
                minecraft.options.keyUp.setDown(true);
            }
            case 30 -> logWalkRate(player, "walk +10t");
            case 50 -> logWalkRate(player, "walk +30t");
            case 60 -> {
                GunMod.LOGGER.info("[M118] start SPRINT (keyUp + keySprint, 40 ticks) at {} sprint={}",
                        player.position(), player.isSprinting());
                minecraft.options.keySprint.setDown(true);
                GunItemRendererWrapper.resetWalkDiag();
                logWalkRate(player, "sprint baseline");
            }
            case 90 -> logWalkRate(player, "sprint +30t");
            case 100 -> {
                minecraft.options.keyUp.setDown(false);
                minecraft.options.keySprint.setDown(false);
                System.clearProperty("tacz.dev.walkDiagDump");
                pendingShot = "m118-walk-after";
                GunMod.LOGGER.info("[M118] stop at {}, walkPos={}, probe finished",
                        player.position(), player.walkAnimation.position());
            }
            case 120 -> {
                System.clearProperty("tacz.dev.walkDiag");
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /**
     * M123：打印「修复后的行走距离」与「walkAnimation.position」对实际位移的斜率。
     *
     * <p>1.20.1 的 {@code walkDist} 每 tick 增加 {@code 位移 * 0.6}；26.3 的
     * {@code walkAnimation.position} 每 tick 增加 {@code min(位移 * 4, 1)}。
     * 枪包 lua 把 walkDist 直接当动画相位（{@code (walkDist % 2) / 2}），
     * 所以这两个量混用会让走路/奔跑的枪身摆动快 6.7 倍。
     * 期望日志：walkDist/位移 ≈ 0.60，animPos/位移 ≈ 4.0，ratio 应稳定在 6.6~6.7。
     */
    private static void logWalkRate(LocalPlayer player, String label) {
        float wd = -player.avatarState().getBackwardsInterpolatedWalkDistance(0.0F);
        float pos = player.walkAnimation.position();
        double x = player.getX(), z = player.getZ();
        if (devWalkPrevTick >= 0) {
            int dt = stageTicks - devWalkPrevTick;
            double dist = Math.sqrt((x - devWalkPrevX) * (x - devWalkPrevX) + (z - devWalkPrevZ) * (z - devWalkPrevZ));
            float dWd = wd - devWalkPrevWd;
            float dPos = pos - devWalkPrevPos;
            GunMod.LOGGER.info("[M123] {}: ticks={} dist={} | dWalkDist={} dAnimPos={} | perBlock wd={} pos={} | ratio(pos/wd)={}",
                    label, dt, fmt3(dist), fmt3(dWd), fmt3(dPos),
                    fmt3(dist > 1.0E-4 ? dWd / dist : 0.0),
                    fmt3(dist > 1.0E-4 ? dPos / dist : 0.0),
                    fmt3(dWd > 1.0E-4 ? dPos / dWd : 0.0));
        }
        devWalkPrevWd = wd;
        devWalkPrevPos = pos;
        devWalkPrevX = x;
        devWalkPrevZ = z;
        devWalkPrevTick = stageTicks;
    }

    private static String fmt3(double value) {
        return String.format(java.util.Locale.ROOT, "%.3f", value);
    }

    // ===== M119：工作台（workbench_a/b/c）放置 → 破坏 → 掉落计数探针 =====
    // 目的：用户报告「3 个方块敲掉只掉 2 个物品」。这里用与服务端一致的放置/破坏路径
    // （Block#getStateForPlacement + setPlacedBy / ServerPlayerGameMode#destroyBlock）
    // 逐个样本统计物品落地的真实数量，把「方块数」和「物品数」分开量。
    private static void tickTableProbe(Minecraft minecraft) {
        if (stageTicks != 1) {
            if (stageTicks == 60 && Boolean.getBoolean("tacz.dev.autoExit")) {
                minecraft.stop();
            }
            return;
        }
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            return;
        }
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
            if (sp == null) {
                return;
            }
            // 生存模式：创造模式 preventsBlockDrops() 直接跳过掉落，测不出东西。
            sp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            sp.setHealth(sp.getMaxHealth());
            net.minecraft.core.BlockPos base = sp.blockPosition();
            var src = server.createCommandSourceStack();
            String clear = String.format(java.util.Locale.ROOT,
                    "fill %d %d %d %d %d %d minecraft:air",
                    base.getX() - 14, base.getY(), base.getZ() + 2,
                    base.getX() + 14, base.getY() + 5, base.getZ() + 26);
            String floor = String.format(java.util.Locale.ROOT,
                    "fill %d %d %d %d %d %d minecraft:stone",
                    base.getX() - 14, base.getY() - 1, base.getZ() + 2,
                    base.getX() + 14, base.getY() - 1, base.getZ() + 26);
            server.getCommands().performPrefixedCommand(src.withSuppressedOutput(), clear);
            server.getCommands().performPrefixedCommand(src.withSuppressedOutput(), floor);
            GunMod.LOGGER.info("[M119] probe start: base={} clear={} floor={}", base, clear, floor);

            net.minecraft.server.level.ServerLevel level = sp.level();
            net.minecraft.world.level.block.Block a = com.tacz.guns.init.ModBlocks.WORKBENCH_111.get();
            net.minecraft.world.level.block.Block b = com.tacz.guns.init.ModBlocks.WORKBENCH_211.get();
            net.minecraft.world.level.block.Block c = com.tacz.guns.init.ModBlocks.WORKBENCH_121.get();

            // 1) 三个 workbench_a 并排，逐个破坏 —— 纯 1x1x1 路径（最容易看出 3->2 的地方）。
            for (int i = 0; i < 3; i++) {
                net.minecraft.core.BlockPos pos = base.offset(-6 + i * 3, 0, 6);
                if (!probePlace(level, pos, a, sp)) {
                    GunMod.LOGGER.warn("[M119] A#{} placement failed at {}", i, pos);
                    continue;
                }
                int n = probeBreakAndCount(level, pos, sp, base, "A#" + i);
                GunMod.LOGGER.info("[M119] A#{} at {} -> drops={} (expected 1)", i, pos, n);
            }

            // 2) workbench_b（2x1x1，foot/head）：分别敲 foot 与 head。
            for (int i = 0; i < 2; i++) {
                net.minecraft.core.BlockPos pos = base.offset(-8, 0, 12 + i * 4);
                if (!probePlace(level, pos, b, sp)) {
                    GunMod.LOGGER.warn("[M119] B#{} placement failed at {}", i, pos);
                    continue;
                }
                net.minecraft.world.level.block.state.BlockState st = level.getBlockState(pos);
                net.minecraft.core.BlockPos headPos = pos.relative(
                        st.getValue(com.tacz.guns.block.GunSmithTableBlockB.FACING));
                GunMod.LOGGER.info("[M119] B#{} foot={} state={} head={} headState={}",
                        i, pos, st, headPos, level.getBlockState(headPos));
                net.minecraft.core.BlockPos target = (i == 0) ? pos : headPos;
                int n = probeBreakAndCount(level, target, sp, base, "B#" + i + (i == 0 ? "-foot" : "-head"));
                GunMod.LOGGER.info("[M119] B#{} broke {} -> drops={}", i, (i == 0 ? "foot" : "head"), n);
                GunMod.LOGGER.info("[M119] B#{} after: foot={} head={}",
                        i, level.getBlockState(pos), level.getBlockState(headPos));
                if (level.getBlockState(pos).getBlock() == b) {
                    level.removeBlock(pos, false);
                }
                if (level.getBlockState(headPos).getBlock() == b) {
                    level.removeBlock(headPos, false);
                }
            }

            // 3) workbench_c（1x2x1，lower/upper）：分别敲 lower 与 upper。
            for (int i = 0; i < 2; i++) {
                net.minecraft.core.BlockPos pos = base.offset(0, 0, 12 + i * 4);
                if (!probePlace(level, pos, c, sp)) {
                    GunMod.LOGGER.warn("[M119] C#{} placement failed at {}", i, pos);
                    continue;
                }
                net.minecraft.core.BlockPos upper = pos.above();
                GunMod.LOGGER.info("[M119] C#{} lower={} state={} upper={} upperState={}",
                        i, pos, level.getBlockState(pos), upper, level.getBlockState(upper));
                net.minecraft.core.BlockPos target = (i == 0) ? pos : upper;
                int n = probeBreakAndCount(level, target, sp, base, "C#" + i + (i == 0 ? "-lower" : "-upper"));
                GunMod.LOGGER.info("[M119] C#{} broke {} -> drops={}", i, (i == 0 ? "lower" : "upper"), n);
                GunMod.LOGGER.info("[M119] C#{} after: lower={} upper={}",
                        i, level.getBlockState(pos), level.getBlockState(upper));
                if (level.getBlockState(pos).getBlock() == c) {
                    level.removeBlock(pos, false);
                }
                if (level.getBlockState(upper).getBlock() == c) {
                    level.removeBlock(upper, false);
                }
            }
            GunMod.LOGGER.info("[M119] probe finished");
        });
    }

    /**
     * M120 dev：两个待定问题的复现夹具。
     *
     * <p><b>A 段</b>（第三人称挂枪层）：槽 0 = ak47、槽 1 = m4a1 且选中、副手 = glock_17，
     * 正是 {@code hotbar_show["0"]} + {@code offhand_show} 同时命中的组合。
     * 先 {@code DisableThirdPersonOffhandAndHotbarGunRender=false} 拍背面/正面，
     * 再运行期改成 {@code true} 拍同一机位，一眼看出「多出来的那把手枪」属于哪一层。
     *
     * <p><b>B 段</b>（装附件后第一人称枪体消失）：主手 ak47，先拍无附件基线，
     * 再装握把（非瞄具，对照组）、再换装 ACOG 瞄具，装完 6 帧与 20 帧各拍一张。
     * 之所以要两张：{@code BedrockGunModel#submit} 在「有瞄具 + 第一人称」时把枪体
     * 转进 {@code ScopePass} 模板序列延后回放，若该序列回放失败或模板值残留，
     * 枪体就会「提交了但没画出来」——时间差可以区分「一次也没画」与「画了几帧后消失」。
     */
    private static void tickTpScopeProbe(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        IntegratedServer server = minecraft.getSingleplayerServer();
        switch (stageTicks) {
            case 1 -> {
                if (server != null) {
                    server.execute(() -> {
                        ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (sp == null) {
                            return;
                        }
                        HolderLookup.Provider provider = server.registryAccess();
                        sp.getInventory().setItem(0, buildGun(provider, "ak47"));
                        sp.getInventory().setItem(1, buildGun(provider, "m4a1"));
                        sp.getInventory().setSelectedSlot(1);
                        sp.setItemInHand(InteractionHand.OFF_HAND, buildGun(provider, "glock_17"));
                        sp.inventoryMenu.broadcastChanges();
                    });
                }
                player.setYRot(180.0F);
                player.setXRot(0.0F);
                com.tacz.guns.config.client.RenderConfig
                        .DISABLE_THIRD_PERSON_OFFHAND_AND_HOTBAR_GUN_RENDER.set(false);
                minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                resetLayerCounters();
                devProbeFrames = 0;
                GunMod.LOGGER.info("[M120] A-armed: layerDisabled={}, camera=THIRD_PERSON_BACK",
                        com.tacz.guns.config.client.RenderConfig
                                .DISABLE_THIRD_PERSON_OFFHAND_AND_HOTBAR_GUN_RENDER.get());
            }
            case 8 -> pendingShot = "m120-tp-back-layerON";
            case 14 -> {
                logLayerState("TP back, layer ON");
                minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
                resetLayerCounters();
                devProbeFrames = 0;
            }
            case 20 -> pendingShot = "m120-tp-front-layerON";
            case 26 -> {
                logLayerState("TP front, layer ON");
                com.tacz.guns.config.client.RenderConfig
                        .DISABLE_THIRD_PERSON_OFFHAND_AND_HOTBAR_GUN_RENDER.set(true);
                resetLayerCounters();
                devProbeFrames = 0;
                GunMod.LOGGER.info("[M120] layer switched OFF: layerDisabled={}",
                        com.tacz.guns.config.client.RenderConfig
                                .DISABLE_THIRD_PERSON_OFFHAND_AND_HOTBAR_GUN_RENDER.get());
            }
            case 32 -> pendingShot = "m120-tp-front-layerOFF";
            case 38 -> {
                logLayerState("TP front, layer OFF");
                minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                resetLayerCounters();
                devProbeFrames = 0;
            }
            case 44 -> pendingShot = "m120-tp-back-layerOFF";
            case 50 -> {
                logLayerState("TP back, layer OFF");
                // B 段：回到第一人称，主手换成 ak47。
                minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                if (server != null) {
                    server.execute(() -> {
                        ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (sp == null) {
                            return;
                        }
                        sp.getInventory().setSelectedSlot(0);
                        sp.inventoryMenu.broadcastChanges();
                        GunMod.LOGGER.info("[M120] main hand -> {}", sp.getMainHandItem());
                    });
                }
                GunItemRendererWrapper.devFpCallsThisFrame = 0;
                GunItemRendererWrapper.devFpCallsLastFrame = 0;
                com.tacz.guns.client.model.BedrockGunModel.devScopeBranch = 0;
            }
            case 58 -> pendingShot = "m120-fp-noscope";
            case 62 -> logGunState("FP no attachment");
            case 66 -> m120Attachment(server, "grip_cobra", null);
            case 72 -> pendingShot = "m120-fp-grip";
            case 76 -> logGunState("FP grip installed");
            case 80 -> m120Attachment(server, "scope_acog_ta31", AttachmentType.GRIP);
            case 86 -> pendingShot = "m120-fp-scope-early";
            case 90 -> logGunState("FP scope +6f");
            case 104 -> pendingShot = "m120-fp-scope-late";
            case 108 -> logGunState("FP scope +20f");
            case 112 -> m120Attachment(server, null, AttachmentType.SCOPE);
            case 118 -> pendingShot = "m120-fp-scope-removed";
            case 122 -> {
                logGunState("FP scope removed");
                GunMod.LOGGER.info("[M120] probe finished");
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
                // M121：装瞄具后持续小幅转头。模板缓冲没有每帧清零时，上一帧镜片区域的
                // 残留会把枪体裁成「闪烁的轮廓线」——静止时看不出来，一动就现形。
                if (stageTicks >= 92 && stageTicks <= 103) {
                    player.setYRot(player.getYRot() + 4.0F);
                }
            }
        }
    }

    /**
     * M122 dev：挂枪位姿候选拍摄。同一机位连拍 5 组 `hotbar_show` 位姿，
     * 用来给「从未被渲染过、因而从未被校对过」的枪包数值找一组合理的默认值。
     */
    private static void tickHotbarPoseProbe(Minecraft minecraft) {        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        IntegratedServer server = minecraft.getSingleplayerServer();
        switch (stageTicks) {
            case 1 -> {
                if (server != null) {
                    server.execute(() -> {
                        ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (sp == null) {
                            return;
                        }
                        HolderLookup.Provider provider = server.registryAccess();
                        sp.getInventory().setItem(0, buildGun(provider, "ak47"));
                        sp.getInventory().setItem(1, buildGun(provider, "m4a1"));
                        sp.getInventory().setSelectedSlot(1);
                        sp.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
                        sp.inventoryMenu.broadcastChanges();
                    });
                }
                player.setYRot(180.0F);
                player.setXRot(0.0F);
                com.tacz.guns.config.client.RenderConfig
                        .DISABLE_THIRD_PERSON_OFFHAND_AND_HOTBAR_GUN_RENDER.set(false);
                minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
                // 854x480 的截图里角色只占几十像素，肉眼判不了贴合度。
                // M124：FOV 30 在第三人称背后机位下会把角色下半身和挂枪一起裁到画面外，
                // 反而什么都看不到；这轮改用默认视野，判读时再裁剪放大。
                devPoseFovBackup = minecraft.options.fov().get();
                GunMod.LOGGER.info("[M122] pose probe armed, fov kept at {}", devPoseFovBackup);
            }
            // M125：把 FOV 压一点（55 而不是 30 —— 30 会把角色裁出画面），
            // 并在脚下正前方 3 格放一块红混凝土当地面前标记，用来在截图里锚定「哪边是正面」。
            case 2 -> {
                if (server != null) {
                    server.execute(() -> {
                        var src = server.createCommandSourceStack().withSuppressedOutput();
                        var cmds = server.getCommands();
                        cmds.performPrefixedCommand(src, "execute at @p run setblock ^ ^-1 ^3 red_concrete");
                        cmds.performPrefixedCommand(src, "execute at @p run setblock ^ ^-1 ^-3 blue_concrete");
                    });
                }
                minecraft.options.fov().set(55);
                GunMod.LOGGER.info("[M125] front/back ground markers placed, fov=55");
            }
            case 6 -> GunMod.LOGGER.info("[M125] pose sweep start");
            // 先拍「无旋转基线」的背面 + 正面，确认枪模型的原生朝向与 pz 的语义。
            case 10 -> HumanoidOffhandRender.devHotbarPosePreset = 0;
            case 13 -> pendingShot = "m125-pose-0-back";
            case 16 -> minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            case 20 -> pendingShot = "m125-pose-0-front";
            case 23 -> minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            case 26 -> HumanoidOffhandRender.devHotbarPosePreset = 1;
            case 29 -> pendingShot = "m125-pose-1-back";
            case 32 -> HumanoidOffhandRender.devHotbarPosePreset = 2;
            case 35 -> pendingShot = "m125-pose-2-back";
            case 38 -> HumanoidOffhandRender.devHotbarPosePreset = 3;
            case 41 -> pendingShot = "m125-pose-3-back";
            case 44 -> HumanoidOffhandRender.devHotbarPosePreset = 4;
            case 47 -> pendingShot = "m125-pose-4-back";
            case 50 -> HumanoidOffhandRender.devHotbarPosePreset = 5;
            case 53 -> pendingShot = "m125-pose-5-back";
            case 56 -> HumanoidOffhandRender.devHotbarPosePreset = 6;
            case 59 -> pendingShot = "m125-pose-6-back";
            case 62 -> HumanoidOffhandRender.devHotbarPosePreset = 7;
            case 65 -> pendingShot = "m125-pose-7-back";
            // 回到「不指定预设」的状态，拍一张真正会发布出去的默认位姿（背面 + 正面）。
            case 68 -> HumanoidOffhandRender.devHotbarPosePreset = -1;
            case 72 -> pendingShot = "m125-default-back";
            case 76 -> minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            case 82 -> pendingShot = "m125-default-front";
            case 86 -> minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            case 90 -> {
                // 后面的多枪型对照还要判倾角，继续保持 55 的视野。
                minecraft.options.fov().set(55);
                GunMod.LOGGER.info("[M125] fov kept at 55 for multi-gun pass");
            }
            // M125b：原生朝向每把枪都不一样，统一 +30°（preset 8）后逐枪验证是否都能斜挎。
            case 88 -> {
                HumanoidOffhandRender.devHotbarPosePreset = 8;
                swapHotbarGun(server, "ak47");
            }
            case 92 -> pendingShot = "m125-rz30-ak47-back";
            case 96 -> swapHotbarGun(server, "m4a1");
            case 100 -> pendingShot = "m125-rz30-m4a1-back";
            case 104 -> swapHotbarGun(server, "fn_evolys");
            case 108 -> pendingShot = "m125-rz30-evolys-back";
            case 112 -> swapHotbarGun(server, "kar98");
            case 116 -> pendingShot = "m125-rz30-kar98-back";
            // 斜挎定稿前必须从正面确认「胸前没有枪」，否则等于把穿模从背后搬到前面。
            case 118 -> {
                swapHotbarGun(server, "ak47");
                minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            }
            case 122 -> pendingShot = "m125-rz30-ak47-front";
            case 126 -> minecraft.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
            // M125：改装界面里「手里枪下方多一块」的回归验收 —— 挂枪层在 RefitTransform 激活期间应被门禁挡掉。
            // 必须切回第一人称：改装界面展示的是第一人称手持枪，第三人称下相机不会进改装机位。
            case 128 -> {
                minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                minecraft.gui.setScreen(new com.tacz.guns.client.gui.GunRefitScreen());
                GunMod.LOGGER.info("[M125] refit screen opened for slab regression check");
            }
            case 160 -> pendingShot = "m125-refit-no-slab";
            case 168 -> {
                if (minecraft.gui.screen() instanceof com.tacz.guns.client.gui.GunRefitScreen screen) {
                    screen.onClose();
                } else {
                    minecraft.gui.setScreen(null);
                }
                minecraft.options.fov().set(devPoseFovBackup);
                GunMod.LOGGER.info("[M125] fov restored to {}", devPoseFovBackup);
            }
            case 176 -> {
                GunMod.LOGGER.info("[M125] pose probe finished, presets={}", HumanoidOffhandRender.presetCount());
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /**
     * M126 dev：核实「按 Z 的改装界面左上角到底显示什么数值」。
     *
     * <p>左上角那一块是 {@code GunPropertyDiagrams}，面板默认被
     * {@code HIDE_GUN_PROPERTY_DIAGRAMS = true} 换成一颗「显示枪械属性图」按钮，
     * 点开后才画射击模式 / 弹匣容量 / 跑射延迟 / 各配件修正条的数值文字。
     * 这轮先拍「默认（只有按钮）」，再反射点开按钮拍「面板展开」，同时把每一行数值
     * 原样写进日志 —— 截图能看排版，日志能拿准确字面值。
     */
    private static void tickRefitPropsProbe(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        IntegratedServer server = minecraft.getSingleplayerServer();
        switch (stageTicks) {
            case 1 -> {
                if (server != null) {
                    server.execute(() -> {
                        ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (sp == null) {
                            return;
                        }
                        sp.getInventory().setItem(0, buildGun(server.registryAccess(), "ak47"));
                        sp.getInventory().setSelectedSlot(0);
                        sp.inventoryMenu.broadcastChanges();
                    });
                }
                minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                GunMod.LOGGER.info("[M126] refit props probe armed");
            }
            case 8 -> {
                minecraft.gui.setScreen(new com.tacz.guns.client.gui.GunRefitScreen());
                GunMod.LOGGER.info("[M126] refit screen opened (panel default state)");
            }
            case 16 -> pendingShot = "m126-refit-panel-hidden";
            case 24 -> {
                if (minecraft.gui.screen() instanceof com.tacz.guns.client.gui.GunRefitScreen screen) {
                    try {
                        var toggle = com.tacz.guns.client.gui.GunRefitScreen.class
                                .getDeclaredMethod("switchHideButton");
                        toggle.setAccessible(true);
                        toggle.invoke(screen);
                        GunMod.LOGGER.info("[M126] property panel toggled on, panelHeight={}",
                                com.tacz.guns.client.gui.components.refit.GunPropertyDiagrams
                                        .getHidePropertyButtonYOffset());
                    } catch (Throwable t) {
                        GunMod.LOGGER.error("[M126] toggle property panel failed", t);
                    }
                } else {
                    GunMod.LOGGER.warn("[M126] refit screen gone before toggle");
                }
                dumpRefitPropertyRows(player);
            }
            case 32 -> pendingShot = "m126-refit-panel-shown";
            case 42 -> {
                if (minecraft.gui.screen() instanceof com.tacz.guns.client.gui.GunRefitScreen screen) {
                    screen.onClose();
                } else {
                    minecraft.gui.setScreen(null);
                }
            }
            case 48 -> {
                GunMod.LOGGER.info("[M126] refit props probe finished");
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /** M126：把属性图面板每一行的字面值抄进日志，避免靠截图 OCR 猜数字。 */
    private static void dumpRefitPropertyRows(LocalPlayer player) {
        ItemStack gunItem = player.getMainHandItem();
        IGun iGun = IGun.getIGunOrNull(gunItem);
        if (iGun == null) {
            GunMod.LOGGER.warn("[M126] no gun in hand, property panel draws only the background");
            return;
        }
        var cacheProperty = com.tacz.guns.api.entity.IGunOperator
                .fromLivingEntity(player).getCacheProperty();
        Identifier gunId = iGun.getGunId(gunItem);
        TimelessAPI.getCommonGunIndex(gunId).ifPresent(index -> {
            var gunData = index.getGunData();
            GunMod.LOGGER.info("[M126] gun={} fireMode={} ammoAmount={} sprintTime={}s cacheProperty={}",
                    gunId, iGun.getFireMode(gunItem), gunData.getAmmoAmount(),
                    gunData.getSprintTime(), cacheProperty != null);
            if (cacheProperty == null) {
                return;
            }
            com.tacz.guns.resource.modifier.AttachmentPropertyManager.getModifiers()
                    .forEach((key, modifier) -> modifier
                            .getPropertyDiagramsData(gunItem, gunData, cacheProperty)
                            .forEach(data -> GunMod.LOGGER.info(
                                    "[M126] row key={} title={} default='{}' plus='{}' minus='{}' modifier={}",
                                    key, data.titleKey(), data.defaultString(),
                                    data.positivelyString(), data.negativeString(), data.modifier())));
        });
    }

    /**
     * M127 dev：两条用户报的现象各拍一组对照证据。
     *
     * <ol>
     *   <li>手持枪右键（ADS）没有准星 —— 先记录准星各分支的计数，再拿同一机位截图；</li>
     *   <li>快捷栏从子弹切到枪，手上看不到枪 —— 切过去再切回来，每步截图并打印
     *       渲染器 / 状态机 / 保持窗口 / draw 时间戳。</li>
     * </ol>
     */
    private static void tickGunInHandProbe(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        IntegratedServer server = minecraft.getSingleplayerServer();
        switch (stageTicks) {
            case 1 -> {
                if (server != null) {
                    server.execute(() -> {
                        ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                        if (sp == null) {
                            return;
                        }
                        sp.getInventory().setItem(0, buildGun(server.registryAccess(), "ak47"));
                        sp.getInventory().setItem(1, com.tacz.guns.api.item.builder.AmmoItemBuilder.create()
                                .setCount(64)
                                .setId(Identifier.fromNamespaceAndPath("tacz", "762x39"))
                                .build());
                        sp.getInventory().setSelectedSlot(0);
                        sp.inventoryMenu.broadcastChanges();
                    });
                }
                minecraft.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
                RenderCrosshairEvent.devResetCounters();
                GunMod.LOGGER.info("[M127] gun-in-hand probe armed");
            }
            case 6 -> logInHandState(player, "hip-settled");
            case 8 -> pendingShot = "m127-1-hip";
            case 14 -> {
                RenderCrosshairEvent.devResetCounters();
                logInHandState(player, "before-aim");
            }
            case 16 -> aim(minecraft, true);
            case 36 -> {
                logInHandState(player, "ads");
                pendingShot = "m127-2-ads";
            }
            case 44 -> {
                aim(minecraft, false);
                RenderCrosshairEvent.devResetCounters();
            }
            case 48 -> selectHotbarSlot(player, 1);
            case 56 -> {
                logInHandState(player, "on-ammo");
                pendingShot = "m127-3-ammo";
            }
            case 62 -> {
                selectHotbarSlot(player, 0);
                RenderCrosshairEvent.devResetCounters();
            }
            case 70 -> {
                logInHandState(player, "back-to-gun");
                pendingShot = "m127-4-gun-back";
            }
            case 76 -> aim(minecraft, true);
            case 96 -> {
                logInHandState(player, "ads-again");
                pendingShot = "m127-5-ads-back";
            }
            case 104 -> {
                aim(minecraft, false);
                logInHandState(player, "final");
            }
            // M128：再给 20 tick 让抬枪动画彻底落位，拍一张「稳定态」的腰射截图 ——
            // 上面那张 m127-4 是在 draw 动画播到一半时拍的，只能证明「枪回来了」，
            // 不能证明「站在正常位置」。
            case 124 -> pendingShot = "m127-6-gun-settled";
            case 128 -> {
                logInHandState(player, "settled");
                GunMod.LOGGER.info("[M127] gun-in-hand probe finished");
                if (Boolean.getBoolean("tacz.dev.autoExit")) {
                    minecraft.stop();
                }
            }
            default -> {
            }
        }
    }

    /** M127：一条把「手上到底有没有枪、准星走到哪个分支」全摊开的状态快照。 */
    private static void logInHandState(LocalPlayer player, String label) {
        ItemStack item = player.getMainHandItem();
        boolean displayPresent = TimelessAPI.getGunDisplay(item).isPresent();
        AnimateGeoItemRenderer<?, ?> renderer = ItemAnimationRendererRegistry.get(item);
        var machine = renderer == null ? null : renderer.getStateMachine(item);
        LocalPlayerDataHolder data = IClientPlayerGunOperator.fromLocalPlayer(player).getDataHolder();
        GunMod.LOGGER.info("[M127] {}: item={}x{}, display={}, renderer={}, machineInit={}, exitingTime={}, "
                        + "needReInit={}, keepActive={}, drawTs={}, now={}, stateLock={}, timedLock={}, "
                        + "isAim={}, aimProgress={}, fpCallsLast={}",
                label, item.getItem(), item.getCount(),
                displayPresent ? "present" : "null",
                renderer == null ? "null" : renderer.getClass().getSimpleName(),
                machine == null ? "n/a" : machine.isInitialized(),
                machine == null ? -1L : machine.getExitingTime(),
                renderer != null && renderer.needReInit(item),
                com.tacz.guns.client.renderer.item.KeptGunRender.isActive(),
                data.clientDrawTimestamp, GunTime.nowMillis(),
                data.clientStateLock, data.isTimedStateLocked(),
                data.clientIsAiming, data.clientAimingProgress,
                GunItemRendererWrapper.devFpCallsLastFrame);
        GunMod.LOGGER.info("[M127] {}: crosshair frames={}, drawn={}, skipAim={}, skipNoGun={}, skipReload={}, "
                        + "skipRefit={}, skipAnim={}, skipCamera={}, skipPlayer={}",
                label, RenderCrosshairEvent.devFrames, RenderCrosshairEvent.devDrawn,
                RenderCrosshairEvent.devSkipAim, RenderCrosshairEvent.devSkipNoGun,
                RenderCrosshairEvent.devSkipReload, RenderCrosshairEvent.devSkipRefit,
                RenderCrosshairEvent.devSkipAnim, RenderCrosshairEvent.devSkipCamera,
                RenderCrosshairEvent.devSkipPlayer);
    }

    /** M127：切快捷栏。必须<b>客户端</b>改选中格 —— 只改服务端不会同步回 LocalPlayer 的背包。 */
    private static void selectHotbarSlot(LocalPlayer player, int slot) {
        player.getInventory().setSelectedSlot(slot);
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.gameMode != null) {
            minecraft.gameMode.ensureHasSentCarriedItem();
        }
        GunMod.LOGGER.info("[M127] hotbar selected slot -> {}, client item now {}",
                slot, player.getMainHandItem().getItem());
    }

    /** M125：把快捷栏 0 格换成指定枪，用来验证同一组挂枪位姿对不同枪型是否都成立。 */
    private static void swapHotbarGun(IntegratedServer server, String gunId) {
        if (server == null) {
            return;
        }
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
            if (sp == null) {
                return;
            }
            sp.getInventory().setItem(0, buildGun(server.registryAccess(), gunId));
            sp.inventoryMenu.broadcastChanges();
            GunMod.LOGGER.info("[M125] hotbar slot 0 -> {}", gunId);
        });
    }

    private static void resetLayerCounters() {        HumanoidOffhandRender.devLayerCalls = 0;
        HumanoidOffhandRender.devOffhandDrawn = 0;
        HumanoidOffhandRender.devHotbarDrawn = 0;
    }

    private static void logLayerState(String label) {
        GunMod.LOGGER.info("[M120] {}: configDisabled={}, frames={}, layerCalls={}, offhandDrawn={}, hotbarDrawn={}",
                label,
                com.tacz.guns.config.client.RenderConfig
                        .DISABLE_THIRD_PERSON_OFFHAND_AND_HOTBAR_GUN_RENDER.get(),
                devProbeFrames, HumanoidOffhandRender.devLayerCalls,
                HumanoidOffhandRender.devOffhandDrawn, HumanoidOffhandRender.devHotbarDrawn);
    }

    /** M120：打印第一人称枪体当前走的是「模板序列」还是「普通提交」，以及镜片段实际执行数。 */
    private static void logGunState(String label) {
        Minecraft minecraft = Minecraft.getInstance();
        String attachments = "n/a";
        if (minecraft.player != null && minecraft.player.getMainHandItem().getItem() instanceof IGun iGun) {
            var provider = minecraft.level == null ? null : minecraft.level.registryAccess();
            attachments = String.format(java.util.Locale.ROOT, "scope=%s, grip=%s, muzzle=%s",
                    provider == null ? "?" : iGun.getAttachmentId(minecraft.player.getMainHandItem(), AttachmentType.SCOPE),
                    provider == null ? "?" : iGun.getAttachmentId(minecraft.player.getMainHandItem(), AttachmentType.GRIP),
                    provider == null ? "?" : iGun.getAttachmentId(minecraft.player.getMainHandItem(), AttachmentType.MUZZLE));
        }
        GunMod.LOGGER.info("[M120] {}: fpCalls(lastFrame)={}, scopeBranch={}, scopeSegments(lastFrame)={}, {}",
                label, GunItemRendererWrapper.devFpCallsLastFrame,
                com.tacz.guns.client.model.BedrockGunModel.devScopeBranch,
                ScopePass.lastExecutedSegments(), attachments);
    }

    /**
     * M120：在主手枪上装/卸附件（服务端线程执行，走正常的同步路径）。
     *
     * @param attachmentId 非 null 时安装该附件；null 时按 {@code remove} 卸载
     */
    private static void m120Attachment(IntegratedServer server, String attachmentId, AttachmentType remove) {
        if (server == null) {
            return;
        }
        server.execute(() -> {
            ServerPlayer sp = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
            if (sp == null) {
                return;
            }
            HolderLookup.Provider provider = server.registryAccess();
            ItemStack gun = sp.getMainHandItem();
            if (!(gun.getItem() instanceof IGun iGun)) {
                GunMod.LOGGER.warn("[M120] main hand is not a gun: {}", gun);
                return;
            }
            if (attachmentId != null) {
                ItemStack attachment = com.tacz.guns.api.item.builder.AttachmentItemBuilder.create()
                        .setId(Identifier.fromNamespaceAndPath("tacz", attachmentId))
                        .build();
                iGun.installAttachment(provider, gun, attachment);
                GunMod.LOGGER.info("[M120] installed {} -> scope={}, grip={}", attachmentId,
                        iGun.getAttachmentId(gun, AttachmentType.SCOPE),
                        iGun.getAttachmentId(gun, AttachmentType.GRIP));
                // M124：dev 探针的已知坑 —— 只在服务端改主手，客户端渲染期读到的仍是
                // 旧物品（日志里 scope=tacz:empty，截图里瞄具压根没出现）。这里同时改一次
                // 客户端主手，保证验证的是「渲染路径」而不是「同步时序」。
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> {
                    LocalPlayer clientPlayer = mc.player;
                    if (clientPlayer != null && clientPlayer.getMainHandItem().getItem() instanceof IGun clientGun) {
                        clientGun.installAttachment(clientPlayer.level().registryAccess(),
                                clientPlayer.getMainHandItem(), attachment);
                        GunMod.LOGGER.info("[M124] client-side attach {} -> scope={}", attachmentId,
                                clientGun.getAttachmentId(clientPlayer.getMainHandItem(), AttachmentType.SCOPE));
                    }
                });
            } else if (remove != null) {
                iGun.unloadAttachment(provider, gun, remove);
                GunMod.LOGGER.info("[M120] unloaded {} -> scope={}, grip={}", remove,
                        iGun.getAttachmentId(gun, AttachmentType.SCOPE),
                        iGun.getAttachmentId(gun, AttachmentType.GRIP));
                Minecraft mc = Minecraft.getInstance();
                mc.execute(() -> {
                    LocalPlayer clientPlayer = mc.player;
                    if (clientPlayer != null && clientPlayer.getMainHandItem().getItem() instanceof IGun clientGun) {
                        clientGun.unloadAttachment(clientPlayer.level().registryAccess(),
                                clientPlayer.getMainHandItem(), remove);
                    }
                });
            }
            sp.inventoryMenu.broadcastChanges();
        });
    }

    /** M119：走真实的「物品放置」路径（等价 BlockItem.place 的 state + setPlacedBy）。 */
    private static boolean probePlace(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos,
                                      net.minecraft.world.level.block.Block block, ServerPlayer sp) {
        ItemStack stack = block.asItem().getDefaultInstance();
        net.minecraft.world.phys.BlockHitResult hit = new net.minecraft.world.phys.BlockHitResult(
                net.minecraft.world.phys.Vec3.atCenterOf(pos.below()),
                net.minecraft.core.Direction.UP, pos.below(), false);
        net.minecraft.world.item.context.BlockPlaceContext ctx =
                new net.minecraft.world.item.context.BlockPlaceContext(sp, InteractionHand.MAIN_HAND, stack, hit);
        net.minecraft.world.level.block.state.BlockState state = block.getStateForPlacement(ctx);
        if (state == null) {
            return false;
        }
        level.setBlock(pos, state, net.minecraft.world.level.block.Block.UPDATE_ALL);
        block.setPlacedBy(level, pos, state, sp, stack);
        return true;
    }

    /** M119：用服务端真实破坏流程（含 playerWillDestroy / 掉落结算）砸掉一个方块并统计掉落。 */
    private static int probeBreakAndCount(net.minecraft.server.level.ServerLevel level,
                                          net.minecraft.core.BlockPos pos, ServerPlayer sp,
                                          net.minecraft.core.BlockPos center, String label) {
        net.minecraft.world.level.block.state.BlockState before = level.getBlockState(pos);
        // 先单独算一次战利品表产出：若这里就是 2，说明是 loot 表被解析/加载了两份，
        // 与「另一半被连带移除」无关。
        net.minecraft.world.level.block.entity.BlockEntity be =
                before.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        var preview = net.minecraft.world.level.block.Block.getDrops(
                before, level, pos, be, sp, ItemStack.EMPTY);
        GunMod.LOGGER.info("[M119] loot preview {} -> {}", label,
                preview.stream().map(s -> s.getItem() + "x" + s.getCount()).toList());
        boolean ok = sp.gameMode.destroyBlock(pos);
        GunMod.LOGGER.info("[M119] break {} at {} ok={} | target {} -> {}",
                label, pos, ok, before, level.getBlockState(pos));
        int n = countWorkbenchDrops(level, center);
        return n;
    }

    private static int countWorkbenchDrops(net.minecraft.world.level.Level level,
                                           net.minecraft.core.BlockPos center) {
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(center).inflate(28, 8, 28);
        int n = 0;
        for (net.minecraft.world.entity.item.ItemEntity e
                : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box)) {
            var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(e.getItem().getItem());
            if (key != null && key.getPath().startsWith("workbench_")) {
                GunMod.LOGGER.info("[M119]   drop entity at ({},{},{}) id={} count={} components={}",
                        String.format("%.2f", e.getX()), String.format("%.2f", e.getY()),
                        String.format("%.2f", e.getZ()), key, e.getItem().getCount(),
                        e.getItem().getComponents());
                n += e.getItem().getCount();
                e.discard();
            }
        }
        return n;
    }

    /** M117：清空枪械相机动画四元数，给每组对照一个干净起点。 */
    private static void resetCameraAnim(LocalPlayer player) {
        TimelessAPI.getGunDisplay(player.getMainHandItem()).ifPresent(display -> {
            if (display.getGunModel() != null) {
                display.getGunModel().cleanCameraAnimationTransform();
            }
        });
    }

    /** M117：把「会让画面变斜 / 让枪消失 / 让枪画两遍」的全部状态打成一行。 */
    private static void logRefitState(Minecraft minecraft, String label) {
        LocalPlayer player = minecraft.player;
        if (player == null) {
            return;
        }
        ItemStack stack = player.getMainHandItem();
        float[] quat = {0, 0, 0, 1};
        float[] euler = {0, 0, 0};
        boolean hasModel = false;
        var displayOpt = TimelessAPI.getGunDisplay(stack);
        if (displayOpt.isPresent() && displayOpt.get().getGunModel() != null) {
            hasModel = true;
            org.joml.Quaternionf q = displayOpt.get().getGunModel().getCameraAnimationObject().rotationQuaternion;
            quat[0] = q.x();
            quat[1] = q.y();
            quat[2] = q.z();
            quat[3] = q.w();
            var e = com.tacz.guns.util.math.MathUtil.getEulerAngles(new org.joml.Matrix4f().rotation(q));
            euler[0] = (float) Math.toDegrees(e.x());
            euler[1] = (float) Math.toDegrees(e.y());
            euler[2] = (float) Math.toDegrees(e.z());
        }
        GunMod.LOGGER.info("[M117] {} | quat=({},{},{},{}) euler=({},{},{})deg | fpCalls(lastFrame)={} | "
                        + "refit: open={} transform={} type={} | hand={} model={} | cam={} pitch={} yaw={} roll={}",
                label,
                String.format("%.4f", quat[0]), String.format("%.4f", quat[1]),
                String.format("%.4f", quat[2]), String.format("%.4f", quat[3]),
                String.format("%.2f", euler[0]), String.format("%.2f", euler[1]), String.format("%.2f", euler[2]),
                GunItemRendererWrapper.devFpCallsLastFrame,
                String.format("%.3f", com.tacz.guns.client.animation.screen.RefitTransform.getOpeningProgress()),
                String.format("%.3f", com.tacz.guns.client.animation.screen.RefitTransform.getTransformProgress()),
                com.tacz.guns.client.animation.screen.RefitTransform.getCurrentTransformType(),
                hasModel ? displayOpt.get().getGunModel().getRenderHand() : "n/a",
                hasModel,
                minecraft.options.getCameraType(),
                String.format("%.2f", player.getXRot()),
                String.format("%.2f", player.getYRot()),
                String.format("%.2f", minecraft.gameRenderer.mainCamera().getRoll()));
    }

    /** M117 dev：每帧把「上一帧的第一人称提交次数」翻到 lastFrame，再清零本帧计数。 */
    @SubscribeEvent
    public static void resetFpFrameCounters(RenderFrameEvent.Pre event) {
        GunItemRendererWrapper.devFpCallsLastFrame = GunItemRendererWrapper.devFpCallsThisFrame;
        GunItemRendererWrapper.devFpCallsThisFrame = 0;
        if (stage == 81 || stage == 84 || stage == 85) {
            devProbeFrames++;
        }
    }

    private static AnimateGeoItemRenderer<?, ?> currentGunRenderer() {        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return null;
        }
        for (int i = 0; i < 9; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (IGun.getIGunOrNull(stack) != null) {
                AnimateGeoItemRenderer<?, ?> renderer = ItemAnimationRendererRegistry.get(stack);
                if (renderer != null) {
                    return renderer;
                }
            }
        }
        return null;
    }

    private static ItemStack buildGun(HolderLookup.Provider provider, String id) {
        return GunItemBuilder.create()
                .setId(Identifier.fromNamespaceAndPath("tacz", id))
                .setAmmoCount(30)
                .build(provider);
    }

    private static void equip(Minecraft minecraft) {
        equip(minecraft, null);
    }

    /**
     * @param fireMode 为 null 时沿用枪包里的默认开火模式；非 null 时覆盖到物品栈上。
     *                 M75 用它把 ak47（SEMI）临时改成 AUTO，验证连发时「发射数 → 抛壳数」的线性关系。
     */
    private static void equip(Minecraft minecraft, FireMode fireMode) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) {
            GunMod.LOGGER.warn("[M63] auto-equip skipped: no integrated server (not a singleplayer world)");
            return;
        }
        server.execute(() -> {
            try {
                HolderLookup.Provider provider = server.registryAccess();
                int ammoCount = Integer.getInteger("tacz.dev.equipAmmo", 60);
                // M130 dev：允许同一套 ADS 探针换枪 / 换瞄具，用来分别复现 C79 与手枪红点镜。
                String forcedGun = System.getProperty("tacz.dev.gunId");
                Identifier gunId = forcedGun == null || forcedGun.isBlank()
                        ? GUN_ID : Identifier.fromNamespaceAndPath("tacz", forcedGun);
                GunItemBuilder builder = GunItemBuilder.create()
                        .setId(gunId)
                        .setAmmoCount(ammoCount);
                if (fireMode != null) {
                    builder.setFireMode(fireMode);
                }
                // M66 对照实验：-PtaczDevNoScope 时不装镜，BedrockGunModel 走普通提交分支，
                // ScopePass 完全不会被记录，用来分离「第一人称通道」与「镜片段回放」。
                boolean noScope = Boolean.getBoolean("tacz.dev.noScope");
                boolean thermalScope = Boolean.getBoolean("tacz.dev.thermalScope");
                String forcedScope = System.getProperty("tacz.dev.scopeId");
                Identifier scopeId = forcedScope == null || forcedScope.isBlank()
                        ? (thermalScope ? THERMAL_SCOPE_ID : SCOPE_ID)
                        : Identifier.fromNamespaceAndPath("tacz", forcedScope);
                if (!noScope) {
                    builder.putAttachment(AttachmentType.SCOPE, scopeId);
                }
                ItemStack gun = builder.build(provider);
                // M148 dev：确认 noScope 真的生效 —— 之前只打印 scopeId，不论是否装镜都会打出 ACOG，
                // 无法区分「装镜的枪」与「裸枪」，导致 A/B 截图的可比性无法自证。
                GunMod.LOGGER.info("[M148] built gun id={} noScope={} components={}",
                        gunId, noScope, gun.getComponents());
                if (gun.isEmpty()) {
                    GunMod.LOGGER.warn("[M63] auto-equip: GunItemBuilder returned EMPTY for {} "
                            + "(gun index or item type missing?)", GUN_ID);
                    return;
                }
                ServerPlayer player = server.getPlayerList().getPlayers().stream().findFirst().orElse(null);
                if (player == null) {
                    GunMod.LOGGER.warn("[M63] auto-equip: no server player yet");
                    return;
                }
                // 26.3: Inventory#selected 变成 private，改用 setSelectedItem / getSelectedSlot。
                int slot = player.getInventory().getSelectedSlot();
                player.getInventory().setSelectedItem(gun);
                player.inventoryMenu.broadcastChanges();
                GunMod.LOGGER.info("[M63] auto-equipped {} with scope {} into hotbar slot {}",
                        gunId, scopeId, slot);
            } catch (Throwable t) {
                GunMod.LOGGER.error("[M63] auto-equip failed", t);
            }
        });
    }
}
