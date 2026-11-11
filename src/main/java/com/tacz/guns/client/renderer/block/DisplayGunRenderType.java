package com.tacz.guns.client.renderer.block;

import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/**
 * 展示柜/挂板里枪械的自发光材质。
 *
 * <p>旧实现基于 {@code RenderStateShard} 拼 {@code RenderType.CompositeState}：借用原版
 * energy swirl 的着色器（EMISSIVE + 无方向光 + alpha 裁剪），但要求「不透明 + 剔除背面 +
 * 写颜色深度」。26.3 把这些状态塞进 {@code RenderPipeline}，所以这里从
 * {@link RenderPipelines#ENERGY_SWIRL} 派生一条：只把混合从叠加换成不透明。
 */
public final class DisplayGunRenderType {
    private static final Map<Identifier, RenderType> CACHE = new HashMap<>();

    public static final RenderPipeline EMISSIVE_PIPELINE = RenderPipelines.ENERGY_SWIRL.toBuilder()
            .withLocation("pipeline/tacz_display_gun_emissive")
            .withColorTargetState(ColorTargetState.DEFAULT)
            .build();

    private DisplayGunRenderType() {
    }

    public static RenderType emissive(Identifier texture) {
        return CACHE.computeIfAbsent(texture, key -> RenderType.create("tacz:display_gun_emissive",
                RenderSetup.builder(EMISSIVE_PIPELINE)
                        .withTexture("Sampler0", key)
                        .useLightmap()
                        .setOutline(RenderSetup.OutlineProperty.NONE)
                        .createRenderSetup()));
    }
}
