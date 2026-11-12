package com.tacz.guns.util;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * 渲染层剩下的一点公共工具。
 *
 * <p>26.3 之后这里<b>只保留第一人称手臂</b>：原来的 {@code blit}（Tesselator +
 * {@code BufferUploader} + 立即 GL）、{@code getBufferSource}/{@code endBatch}
 * （{@code MultiBufferSource} 整类移除）、{@code enableItemEntityStencilTest}
 * （模板改由 {@code RenderPipeline} 声明，瞄准镜走 {@code ScopePass}）都没有对应物了，
 * 已随各自批次删除。
 */
@OnlyIn(Dist.CLIENT)
public final class RenderHelper {

    private RenderHelper() {
    }

    /**
     * 画第一人称的手臂。
     *
     * <p>26.3 的签名变化：{@code PlayerRenderer} 改名 {@code AvatarRenderer}，且不再自己
     * 从玩家身上取皮肤/袖口，必须由调用方给出 {@code skinTexture} 与 {@code hasSleeve}
     * （原版 {@code FirstPersonHandsAndItemsRenderer} 从 {@code AvatarRenderState} 里取）。
     */
    public static void renderFirstPersonArm(LocalPlayer player, HumanoidArm hand, PoseStack poseStack,
                                            int light, SubmitNodeCollector collector) {
        EntityRenderDispatcher dispatcher = Minecraft.getInstance().getEntityRenderDispatcher();
        if (!(dispatcher.getRenderer(player) instanceof AvatarRenderer<?> renderer)) {
            return;
        }
        Identifier skinTexture = player.getSkin().body().texturePath();
        PlayerModelPart sleevePart = hand == HumanoidArm.RIGHT ? PlayerModelPart.RIGHT_SLEEVE : PlayerModelPart.LEFT_SLEEVE;
        boolean hasSleeve = player.isModelPartShown(sleevePart);
        if (hand == HumanoidArm.RIGHT) {
            renderer.renderRightHand(poseStack, collector, light, skinTexture, hasSleeve);
        } else {
            renderer.renderLeftHand(poseStack, collector, light, skinTexture, hasSleeve);
        }
    }
}
