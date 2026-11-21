package com.tacz.guns.mixin.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/**
 * M104：26.3 的 {@code GuiGraphicsExtractor} 持有 {@code GuiRenderState} 但**没有 getter**，
 * 屏幕只能拿到 extractor。工作台 3D 预览需要往 render state 里提交自定义
 * {@code PictureInPictureRenderState}（{@code addPicturesInPictureState} 是 public 的，
 * 缺的只是入口），因此这里开一个只读访问器，不改变任何行为。
 */
@Mixin(GuiGraphicsExtractor.class)
public interface GuiGraphicsExtractorAccessor {
    @Accessor("guiRenderState")
    GuiRenderState tacz$getGuiRenderState();
}
