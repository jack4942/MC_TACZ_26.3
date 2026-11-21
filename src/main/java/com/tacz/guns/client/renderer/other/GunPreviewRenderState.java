package com.tacz.guns.client.renderer.other;

import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jspecify.annotations.Nullable;

/**
 * M104：工作台 3D 旋转预览的 PiP 状态。
 *
 * <p>26.3 的 {@code GuiGraphicsExtractor} 只有 {@code item}/{@code fakeItem}，两者都写死
 * {@link net.minecraft.world.item.ItemDisplayContext#GUI} 且走 2D 图集，拿不到可自由旋转的
 * {@code PoseStack}（M85 的结论）。但 GUI 有一条通用通道：{@code PictureInPictureRenderState}
 * + {@code PictureInPictureRenderer}，{@code GuiEntityRenderer}/{@code OversizedItemRenderer}
 * 都走它。NeoForge 还提供了 mod 总线事件 {@code RegisterPictureInPictureRenderersEvent}，
 * 所以不用再改 {@code GuiRenderer} 的私有 map。
 *
 * <p>坐标系：基类 {@code PictureInPictureRenderer#prepare} 会把原点放到预览框中心
 * （{@code getTranslateY} 返回 {@code height / 2}），并按 {@code guiScale * scale()} 缩放。
 * {@code zoom} 的含义因此是「1 个 block（=16 个 bedrock 模型单位）对应多少 GUI 像素」。
 * 1.20.1 的工作台用 70（那套 {@code renderStatic} 吃的是 1/16 单位烘焙模型）；26.3 的 PiP
 * 喂的是 TaCZ 的 block 单位几何，实测 30 时一把 AK 正好铺满 128x99 预览框，故默认取 30。
 */
@OnlyIn(Dist.CLIENT)
public record GunPreviewRenderState(ItemStack stack, float yawDegrees, float pitchDegrees,
                                    int x0, int y0, int x1, int y1, float zoom,
                                    @Nullable ScreenRectangle scissorArea) implements PictureInPictureRenderState {

    @Override
    public float scale() {
        return this.zoom;
    }

    @Override
    public @Nullable ScreenRectangle bounds() {
        return PictureInPictureRenderState.getBounds(this.x0, this.y0, this.x1, this.y1, this.scissorArea);
    }
}
