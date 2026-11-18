package com.tacz.guns.client.model.functional;

import com.mojang.blaze3d.vertex.PoseStack;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.IFunctionalRenderer;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.papi.PapiManager;
import com.tacz.guns.client.resource.pojo.display.gun.RangefinderManager;
import com.tacz.guns.client.resource.pojo.display.gun.TextShow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.apache.commons.lang3.StringUtils;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public class TextShowRender implements IFunctionalRenderer {
    /** M80 dev 门禁：进入 submit / 文本非空 / 真正 submitText 的次数。 */
    public static int devSubmits;
    public static int devTexts;
    public static int devSubmitted;
    public static String devLastText = "";

    private final BedrockModel bedrockModel;
    private final TextShow textShow;
    private final ItemStack gunStack;

    public TextShowRender(BedrockModel bedrockModel, TextShow textShow, ItemStack gunStack) {
        this.bedrockModel = bedrockModel;
        this.textShow = textShow;
        this.gunStack = gunStack;
    }

    @Override
    public void submit(PoseStack poseStack, BedrockRenderContext context) {
        devSubmits++;
        // M80 dev-only：同机位 A/B 时整体关闭文本显示。
        if (Boolean.getBoolean("tacz.dev.noTextShow")) {
            return;
        }
        if (!context.transformType().firstPerson()) {
            return;
        }
        String text;
        try {
            RangefinderManager.setCurrentConfig(textShow.getRangefinder());
            // M81 dev-only：ak47 文本不含 %rangefinder% 占位符，PapiManager 不会调用
            // RangefinderManager#getText，落点预测状态永远不更新；夹具模式下显式触发。
            if (Boolean.getBoolean("tacz.dev.rangefinderFixture") && textShow.getRangefinder() != null) {
                com.tacz.guns.client.resource.pojo.display.gun.RangefinderManager.getText(gunStack);
            }
            text = PapiManager.getTextShow(textShow.getTextKey(), gunStack);
        } finally {
            RangefinderManager.clearCurrentConfig();
        }
        if (StringUtils.isBlank(text)) {
            return;
        }
        devTexts++;
        devLastText = text;
        poseStack.rotate(Axis.ZP.rotationDegrees(180f));
        Matrix3f normal = new Matrix3f(poseStack.last().normal());
        Matrix4f pose = new Matrix4f(poseStack.last().pose());

        // M79：提交期直接提交本帧节点（绘制回调里 delegate 会晚一帧）。
        Font font = Minecraft.getInstance().font;
        boolean shadow = textShow.isShadow();
        int color = textShow.getColorInt();
        float scale = textShow.getScale();
        int packLight = LightCoordsUtil.pack(textShow.getTextLight(), textShow.getTextLight());
        int width = font.width(text);
        int xOffset;
        switch (textShow.getAlign()) {
            case CENTER -> xOffset = width / 2;
            case RIGHT -> xOffset = width;
            default -> xOffset = 0;
        }

        PoseStack poseStack2 = new PoseStack();
        poseStack2.last().normal().mul(normal);
        poseStack2.last().pose().mul(pose);
        // M80 dev-only：放大枪身文本做像素取证（默认路径不受影响）。
        float devScale = 1.0F;
        String prop = System.getProperty("tacz.dev.textShowScale");
        if (prop != null) {
            try {
                devScale = Float.parseFloat(prop);
            } catch (NumberFormatException ignored) {
            }
        }
        poseStack2.scale(2 / 300f * scale * devScale, -2 / 300f * scale * devScale, -2 / 300f * devScale);
        // 26.3 文本也是提交式的：submitText 取代 Font#drawInBatch
        FormattedCharSequence sequence = Component.literal(text).getVisualOrderText();
        devSubmitted++;
        // M80：`ColorHex#colorTextToRbgInt` 产出的是 RGB（alpha=0），而 26.3 的 submitText
        // 收 ARGB —— vanilla 自己传的是 `textOpacity << 24 | 0xFFFFFF`。
        // 直接用 RGB 会让文本全透明、链路计数一切正常但屏幕上什么都不显示。
        int argb = 0xFF000000 | (color & 0x00FFFFFF);
        context.collector().submitText(poseStack2, -xOffset, -font.lineHeight / 2f, sequence,
                shadow, Font.DisplayMode.NORMAL, packLight, argb, 0, 0);
    }
}
