package com.tacz.guns.client.renderer.entity;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.tacz.guns.client.model.bedrock.BedrockModel;
import com.tacz.guns.client.model.bedrock.BedrockPart;
import com.tacz.guns.client.model.bedrock.BedrockRenderContext;
import com.tacz.guns.client.resource.InternalAssetLoader;
import com.tacz.guns.entity.TargetMinecart;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.PlayerSkinRenderCache;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.AbstractMinecartRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.state.MinecartRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.component.ResolvableProfile;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.api.distmarker.OnlyIn;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;

@OnlyIn(Dist.CLIENT)
public class TargetMinecartRenderer extends AbstractMinecartRenderer<TargetMinecart, TargetMinecartRenderer.State> {
    private static final String HEAD_NAME = "head";
    private static final String HEAD_2_NAME = "head2";

    private final PlayerSkinRenderCache skinRenderCache;

    public TargetMinecartRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, ModelLayers.TNT_MINECART);
        this.skinRenderCache = ctx.getPlayerSkinRenderCache();
        this.shadowRadius = 0.25F;
    }

    public static Optional<BedrockModel> getModel() {
        return InternalAssetLoader.getBedrockModel(InternalAssetLoader.TARGET_MINECART_MODEL_LOCATION);
    }

    /** 头颅皮肤在提取阶段定下来：{@code submit} 拿不到实体，也拿不到 profile。 */
    public static class State extends MinecartRenderState {
        public @Nullable Identifier skin;
    }

    @Override
    public State createRenderState() {
        return new State();
    }

    @Override
    public void extractRenderState(TargetMinecart minecart, State state, float partialTicks) {
        super.extractRenderState(minecart, state, partialTicks);
        ResolvableProfile profile = minecart.getGameProfile();
        state.skin = profile == null ? null : this.skinRenderCache.getOrDefault(profile).playerSkin().body().texturePath();
    }

    @Override
    public void submit(State state, PoseStack stack, SubmitNodeCollector collector, CameraRenderState camera) {
        // 先画原版矿车底盘（26.3 的基类把车厢本体放在 submit 里）
        super.submit(state, stack, collector, camera);

        Optional<BedrockModel> optional = getModel();
        if (optional.isEmpty()) {
            return;
        }
        BedrockModel model = optional.get();
        BedrockPart headModel = model.getNode(HEAD_NAME);
        BedrockPart head2Model = model.getNode(HEAD_2_NAME);
        if (headModel != null) {
            headModel.visible = false;
        }
        if (head2Model != null) {
            head2Model.visible = false;
        }

        stack.pushPose();
        stack.translate(0.5, 1.875, 0.5);
        stack.scale(1.5f, 1.5f, 1.5f);
        stack.rotate(Axis.ZN.rotationDegrees(180));
        stack.rotate(Axis.YN.rotationDegrees(90));
        RenderType renderType = RenderTypes.entityTranslucent(InternalAssetLoader.TARGET_MINECART_TEXTURE_LOCATION);
        model.submit(stack, ItemDisplayContext.NONE, renderType, state.lightCoords, OverlayTexture.NO_OVERLAY, collector);

        if (state.skin != null && headModel != null) {
            stack.translate(0, 1, -4.5 / 16d);
            RenderType skullRenderType = RenderTypes.entityTranslucentCull(state.skin);
            collectPart(collector, stack, headModel, skullRenderType, state.lightCoords);
            if (head2Model != null) {
                stack.translate(0, 0, 0.01);
                collectPart(collector, stack, head2Model, skullRenderType, state.lightCoords);
            }
        }
        stack.popPose();
    }

    private static void collectPart(SubmitNodeCollector collector, PoseStack stack, BedrockPart part,
                                    RenderType renderType, int light) {
        collector.submitCustomGeometry(stack, renderType, (pose, buffer) -> {
            boolean previous = part.visible;
            part.visible = true;
            part.compileTree(BedrockRenderContext.newStack(pose), buffer, light, OverlayTexture.NO_OVERLAY, 1.0F, 1.0F, 1.0F, 1.0F);
            part.visible = previous;
        });
    }
}
