package com.tacz.guns.client.renderer.other;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;

/**
 * M104：把枪械模型渲进 GUI 的离屏 PiP 纹理，供工作台预览使用。
 *
 * <p>渲染路径与 {@code OversizedItemRenderer} 对齐：基类已经建好 RGBA8 纹理 + 深度附件、
 * 正交投影、并把原点放在预览框中心；这里只需要摆姿势再 {@code ItemStackRenderState#submit}。
 * 用 {@link ItemDisplayContext#FIXED} 是因为 TaCZ 的 {@code renderByItem} 只在
 * {@code firstPerson()} 时让位，其余 context 走同一段 bedrock 模型提交；
 * 而 FIXED 又是 1.20.1 工作台原生用的 context。
 *
 * <p>坐标：基类的 {@code scale(s, s, -s)} 只把 Z 反了一次，这里补 {@code scale(1,-1,-1)}
 * 让 Y 也翻正（与 {@code OversizedItemRenderer} 同一写法），然后绕原点做 X 俯角与 Y 自转。
 * {@code translate(0,-MODEL_CENTER_Y,0)} 的实测取值见常量注释。
 */
@OnlyIn(Dist.CLIENT)
public class GunPreviewRenderer extends PictureInPictureRenderer<GunPreviewRenderState> {

    /**
     * 模型几何中心相对模型原点的偏移（单位：block）。
     *
     * <p>理论推导会以为需要补偿 1（{@code NO_TRANSFORM} 的 -0.5 与 TaCZ {@code renderByItem}
     * 的 +1.5 相抵后净 +1），但 M104 两轮实测给出的是另一回事：按 1.0 补偿时枪体落在
     * 预览框中心下方 1 个单位、按 2.0 补偿时直接沉到框外，说明可见几何本身就已经居中
     * （bedrock 模型的 y 轴原点在枪身中段）。所以这里保持 0，改由缩放/俯角决定构图。
     */
    private static final float MODEL_CENTER_Y = 0.0F;

    /** M104 dev：renderToTexture 命中计数，用于区分「渲染器没被调用」与「画了但看不见」。 */
    public static int devRenderCount;

    @Override
    public Class<GunPreviewRenderState> getRenderStateClass() {
        return GunPreviewRenderState.class;
    }

    @Override
    protected void renderToTexture(GunPreviewRenderState state, PoseStack poseStack, SubmitNodeCollector collector) {
        Minecraft minecraft = Minecraft.getInstance();
        if (Boolean.getBoolean("tacz.dev.workbenchPreview")) {
            devRenderCount++;
            if (devRenderCount <= 3) {
                com.tacz.guns.GunMod.LOGGER.info("[M104] renderToTexture #{}: stack={}, yaw={}, zoom={}",
                        devRenderCount, state.stack(), state.yawDegrees(), state.zoom());
            }
        }
        minecraft.gameRenderer.lighting().setupFor(Lighting.Entry.ITEMS_3D);

        poseStack.pushPose();
        poseStack.scale(1.0F, -1.0F, -1.0F);
        poseStack.translate(0.0F, -MODEL_CENTER_Y, 0.0F);
        poseStack.rotate(Axis.XP.rotationDegrees(state.pitchDegrees()));
        poseStack.rotate(Axis.YP.rotationDegrees(state.yawDegrees()));

        TrackingItemStackRenderState renderState = new TrackingItemStackRenderState();
        minecraft.getItemModelResolver()
                .updateForTopItem(renderState, state.stack(), ItemDisplayContext.FIXED,
                        minecraft.level, minecraft.player, 0);
        renderState.submit(poseStack, collector, 0xF000F0, OverlayTexture.NO_OVERLAY, 0);
        poseStack.popPose();
    }

    @Override
    protected float getTranslateY(int height, int guiScale) {
        // 原点落到预览框垂直中心（默认实现是 height，即底边）。
        return height / 2.0F;
    }

    @Override
    protected String getTextureLabel() {
        return "tacz_gun_preview";
    }
}
