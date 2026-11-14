package com.tacz.guns.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.tacz.guns.api.client.event.RenderItemInHandBobEvent;
import com.tacz.guns.api.client.event.RenderLevelBobEvent;
import com.tacz.guns.api.item.gun.AbstractGunItem;
import com.tacz.guns.client.event.HandPassState;
import com.tacz.guns.client.renderer.other.GunHurtBobTweak;
import com.tacz.guns.client.renderer.scope.ScopeLensRenderer;
import com.tacz.guns.config.client.RenderConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.common.NeoForge;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * M61：按 26.3 渲染状态对象化重做。
 *
 * <p>与 1.21.1 版的差异（旧版在 M60 因注入点全部失效被从 {@code tacz.mixins.json} 禁用）：
 * <ul>
 *   <li>{@code getFov(Camera,float,boolean)} 与 {@code getMinecraft()} 已删除，
 *       {@code minecraft} 现在是字段。旧的「用 getFov 的 pUseFovSetting 判断当前是
 *       level 还是 hand pass」的 hack 无法照搬；改由 {@link HandPassState} +
 *       {@code renderItemInHand} 的 HEAD/RETURN 精确标记。</li>
 *   <li>{@code bobHurt/bobView} 的参数从 {@code (PoseStack,float)} 变成
 *       {@code (CameraRenderState,PoseStack)}；{@code partialTick} 从
 *       {@code CameraRenderState#cameraEntityPartialTicks} 取。</li>
 *   <li>受伤倾斜从 {@code Axis.rotationDegrees(F)} 变成
 *       {@code PoseStack.rotateDegrees(Axis,float)}，{@code ModifyArg} 目标与参数序号同步改。</li>
 *   <li>瞄准镜片的帧开始 / 帧结束钩子迁到 {@code ScopeFrameEvent}（NeoForge 事件）；
 *       <b>回放点</b>放在本类 {@code renderItemInHand} 的 RETURN 前 —— 26.3 里
 *       {@code renderItemInHand} 属于 {@code render3dHud}，晚于
 *       {@code RenderLevelStageEvent.AfterLevel}，而 {@code ScopePass.record} 只在
 *       第一人称手部渲染时发生，早于此处回放会永远拿到空队列。</li>
 * </ul>
 */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {

    @Inject(method = "renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;"
            + "Lnet/minecraft/client/renderer/state/level/PlayerRenderState;"
            + "Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V", at = @At("HEAD"))
    private void tacz$beginHandPass(CameraRenderState cameraState, PlayerRenderState playerState,
                                    GpuTextureView depthTextureView, CallbackInfo ci) {
        HandPassState.setInHandPass(true);
    }

    /**
     * 用 {@code RETURN} 而不是 {@code TAIL}：26.3 的 {@code renderItemInHand} 有多个
     * 提前返回分支（非第一人称、旁观者等），TAIL 只覆盖最后一个 RETURN，会让标志位泄漏。
     * 同时这里是本帧唯一能保证镜片段已全部记录完、手部 pass 已关闭的时点。
     */
    @Inject(method = "renderItemInHand(Lnet/minecraft/client/renderer/state/level/CameraRenderState;"
            + "Lnet/minecraft/client/renderer/state/level/PlayerRenderState;"
            + "Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V", at = @At("RETURN"))
    private void tacz$endHandPass(CameraRenderState cameraState, PlayerRenderState playerState,
                                  GpuTextureView depthTextureView, CallbackInfo ci) {
        HandPassState.setInHandPass(false);
        // 按记录顺序一段一个 RenderPass 回放；队列为空时是 no-op。
        ScopeLensRenderer.render();
    }

    @Inject(method = "bobHurt(Lnet/minecraft/client/renderer/state/level/CameraRenderState;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("HEAD"), cancellable = true)
    private void onBobHurt(CameraRenderState cameraState, PoseStack poseStack, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        // 取消受伤导致的视角摇晃
        if (minecraft.getCameraEntity() instanceof LocalPlayer player && !player.isDeadOrDying()) {
            if (GunHurtBobTweak.onHurtBobTweak(player, poseStack, cameraState.cameraEntityPartialTicks)) {
                ci.cancel();
                return;
            }
        }
        // 触发其他事件：26.3 已无 getFov，改由 HandPassState 精确标记 pass 类型
        boolean cancel;
        if (HandPassState.isInHandPass()) {
            cancel = NeoForge.EVENT_BUS.post(new RenderItemInHandBobEvent.BobHurt()).isCanceled();
        } else {
            cancel = NeoForge.EVENT_BUS.post(new RenderLevelBobEvent.BobHurt()).isCanceled();
        }
        if (cancel) {
            ci.cancel();
        }
    }

    /**
     * 26.3 的 {@code bobHurt} 依次做 4 次 {@code PoseStack.rotateDegrees(Axis,float)}：
     * 主摇晃(ZP)、受击方向(YP)、受伤倾斜(ZP)、收尾(YP)。第三个即旧版
     * {@code Axis.rotationDegrees} 的 ordinal 2，保持死亡旋转与受击方向前后旋转不变。
     */
    @ModifyArg(method = "bobHurt(Lnet/minecraft/client/renderer/state/level/CameraRenderState;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;)V",
            at = @At(value = "INVOKE",
                    target = "Lcom/mojang/blaze3d/vertex/PoseStack;rotateDegrees(Lcom/mojang/math/Axis;F)V",
                    ordinal = 2),
            index = 1)
    private float tacz$scaleHeldGunHurtTilt(float angle) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.options.getCameraType().isFirstPerson()
                && minecraft.getCameraEntity() instanceof LocalPlayer player
                && !player.isDeadOrDying()
                && player.getMainHandItem().getItem() instanceof AbstractGunItem) {
            // 正面和背面受击以俯仰为主，额外减半；侧面保持配置倍率，斜向平滑过渡。
            float frontBackWeight = Math.abs(Mth.sin(player.getHurtDir() * Mth.DEG_TO_RAD));
            float directionMultiplier = 1.0F - 0.5F * frontBackWeight;
            return angle * RenderConfig.GUN_HURT_BOB_MULTIPLIER.get().floatValue() * directionMultiplier;
        }
        return angle;
    }

    @Inject(method = "bobView(Lnet/minecraft/client/renderer/state/level/CameraRenderState;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;)V", at = @At("HEAD"), cancellable = true)
    private void onBobView(CameraRenderState cameraState, PoseStack poseStack, CallbackInfo ci) {
        boolean cancel;
        if (HandPassState.isInHandPass()) {
            cancel = NeoForge.EVENT_BUS.post(new RenderItemInHandBobEvent.BobView()).isCanceled();
        } else {
            cancel = NeoForge.EVENT_BUS.post(new RenderLevelBobEvent.BobView()).isCanceled();
        }
        if (cancel) {
            ci.cancel();
        }
    }
}
